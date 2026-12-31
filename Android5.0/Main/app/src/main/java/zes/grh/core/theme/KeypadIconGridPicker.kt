package zes.grh.core.theme

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zes.grh.R
import zes.grh.core.icon.IconPack
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.OemSoftkeyBridge
import zes.grh.core.keypad.SoftkeyBarEngine
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.garaho.PanelMotion
import zes.grh.garaho.UiTypography
import zes.grh.ui.launcher.Home

/**
 * Full-screen, 100% physical-keypad icon-pack picker drawn as a 3-column × 4-row
 * thumbnail grid with real-time keyword search.
 *
 * Ergonomics:
 *  - Unobtrusive top MD2 search bar aligned to the 16dp optical keyline (no chunky box chrome).
 *  - Search index is built off the UI thread (`Dispatchers.IO`) across drawable resource names,
 *    humanized split tokens (`_`, `-`, camelCase), `appfilter.xml` package/component mappings,
 *    and installed app labels; live filtering is debounced (`120ms`) on `Dispatchers.Default`.
 *  - D-pad UP from row 0 (or `SOFT_LEFT_BOTTOM` "Search", or direct QWERTY typing) focuses the
 *    search input; D-pad DOWN / OK returns focus to grid cell 0; Back exits search / clears query
 *    before dismissing.
 */
internal class KeypadIconGridPicker(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val packPackage: String,
    private val packLabel: String,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    private val onPick: (IconPack, String) -> Unit
) {
    private val tokens: InternalBackdropPolicy.Tokens = InternalBackdropPolicy.resolveTokens(
        prefs,
        (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    )
    private val resolvedSurface: Int = tokens.surface
    private val resolvedInk: Int = tokens.ink
    private val resolvedAccent: Int = tokens.accent
    private val secondaryInk: Int = tokens.secondaryInk
    private val followHome: Boolean = tokens.followHome
    private val style = KeypadVisualStyle(activity, prefs, resolvedSurface, resolvedInk, resolvedAccent)
    private fun dp(n: Int): Int = style.dp(n)
    private val home: Home? get() = activity as? Home

    private val dialog = object : KeypadDialog(activity, keyConfig, prefs) {
        override fun onBackPressed() {
            handleBackAction()
        }
    }

    private lateinit var root: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var searchBarContainer: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var searchClearBtn: TextView
    private lateinit var focusedNameView: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var gridBox: LinearLayout
    private lateinit var softBar: SoftkeyBarView

    private var pack: IconPack? = null
    private var allEntries: List<IconSearchEntry> = emptyList()
    private var names: List<String> = emptyList()
    private var currentQuery: String = ""
    private var searchFocused: Boolean = false
    private var packLoaded = false
    private var loadingPack = false
    private var page = 0
    private var focus = 0
    private var pageLoading = false
    private var pageBitmaps: Map<Int, Bitmap?> = emptyMap()
    private var pendingSelect = -1
    private var loadToken = 0
    private var filterToken = 0
    private var filterJob: Job? = null
    private var oemGuardPx = 0
    private var windowFeatureRequested = false

    private class CellHolder(
        val index: Int,
        val iconName: String,
        val root: LinearLayout,
        val image: ImageView,
        val fallback: TextView,
        val label: TextView
    )

    private val pageCells = ArrayList<CellHolder>()

    init {
        dialog.setCanceledOnTouchOutside(false)
        dialog.onFocusGained = {
            if (dialog.isShowing) {
                dialog.keyController.barrier()
                dialog.refreshWindowCorners()
            }
        }
        dialog.setOnDismissListener {
            loadToken++
            filterJob?.cancel()
            hideIme()
            dialog.keyController.barrier()
        }
    }

    // ---- lifecycle ---------------------------------------------------------------------

    fun show() {
        if (dialog.isShowing) return
        if (!windowFeatureRequested) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            windowFeatureRequested = true
        }
        buildUi()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(resolvedSurface)
        dialog.bindSoftkeyBar(softBar)
        oemGuardPx = computeOemGuardPx()
        gridBox.setPadding(dp(12), dp(4), dp(12), dp(16) + oemGuardPx)
        installKeyListener()
        syncSoftkeys()
        buildPage()
        refreshHeader()
        dialog.keyController.barrier()
        PanelMotion.applyInstant(dialog)
        home?.showDialogKeepingBars(dialog) ?: dialog.show()
        dialog.keyController.barrier()
        loadPack()
    }

    fun dismiss() {
        if (dialog.isShowing) dialog.dismiss()
    }

    private fun computeOemGuardPx(): Int = runCatching {
        if (OemSoftkeyBridge.effectiveEngine(activity, SoftkeyConfig(prefs), dialog.window) == SoftkeyBarEngine.OEM_NATIVE) {
            OemSoftkeyBridge.systemNavBarHeightPx(activity).takeIf { it > 0 } ?: dp(56)
        } else {
            0
        }
    }.getOrDefault(0)

    // ---- UI scaffolding ----------------------------------------------------------------

    private fun buildUi() {
        val innerBg = if (followHome) Color.TRANSPARENT else resolvedSurface
        root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(innerBg)
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            DialogFocus.stripNativeFocus(this)
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(4))
        }
        titleView = TextView(activity).apply {
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(resolvedInk)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(titleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Borderless top MD2 search row (16dp optical keyline, live filter, no underline chrome).
        searchBarContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        val searchRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(38)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { setSearchFocus(true, showKeyboard = true) }
        }
        searchInput = EditText(activity).apply {
            hint = activity.getString(R.string.icon_pack_search_hint)
            textSize = 14f
            typeface = FontManager.current
            setTextColor(resolvedInk)
            setHintTextColor(secondaryInk)
            background = null
            setBackgroundColor(Color.TRANSPARENT)
            setSingleLine(true)
            maxLines = 1
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(0, dp(6), dp(8), dp(6))
            isFocusable = false
            isFocusableInTouchMode = false
            setOnClickListener { setSearchFocus(true, showKeyboard = true) }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    setSearchFocus(false, showKeyboard = false)
                    true
                } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    onQueryChanged(s?.toString().orEmpty())
                }
            })
        }
        searchClearBtn = TextView(activity).apply {
            text = activity.getString(R.string.icon_pack_search_clear)
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current
            setTextColor(resolvedAccent)
            setPadding(dp(8), dp(6), dp(2), dp(6))
            visibility = View.GONE
            isClickable = true
            setOnClickListener { clearSearchQuery(keepFocus = searchFocused) }
            DialogFocus.stripNativeFocus(this)
        }
        searchRow.addView(searchInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchRow.addView(searchClearBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        searchBarContainer.addView(searchRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(searchBarContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val selectionBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(2))
        }
        focusedNameView = TextView(activity).apply {
            textSize = 12.5f
            typeface = FontManager.current
            setTextColor(resolvedAccent)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        selectionBar.addView(focusedNameView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(selectionBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        scrollView = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setBackgroundColor(Color.TRANSPARENT)
            DialogFocus.blockDescendantFocus(this)
        }
        gridBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(16))
            setBackgroundColor(Color.TRANSPARENT)
            DialogFocus.blockDescendantFocus(this)
        }
        scrollView.addView(gridBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scrollView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        softBar = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(resolvedSurface, resolvedInk, resolvedAccent)
        }
        root.addView(softBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        updateSearchBarVisuals()
    }

    private fun installKeyListener() {
        dialog.rawKeyInterceptor = interceptor@{ event ->
            val mapped = keyConfig.resolveKey(event.keyCode, event.scanCode)
            if (searchFocused) {
                if (mapped == GarahoKey.DPAD_DOWN || mapped == GarahoKey.OK) {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        setSearchFocus(false, showKeyboard = false)
                    }
                    return@interceptor true
                }
                if (mapped == GarahoKey.BACK) {
                    if (event.action == KeyEvent.ACTION_UP) {
                        handleBackAction()
                    }
                    return@interceptor true
                }
                if (mapped == GarahoKey.SOFT_LEFT_BOTTOM) {
                    if (event.action == KeyEvent.ACTION_UP) {
                        if (currentQuery.isNotEmpty()) clearSearchQuery(keepFocus = true)
                        else setSearchFocus(false, showKeyboard = false)
                    }
                    return@interceptor true
                }
                if (mapped == GarahoKey.SOFT_RIGHT_BOTTOM) {
                    if (event.action == KeyEvent.ACTION_UP) handleBackAction()
                    return@interceptor true
                }
                if (mapped == GarahoKey.SOFT_LEFT_TOP || mapped == GarahoKey.SOFT_RIGHT_TOP) {
                    if (event.action == KeyEvent.ACTION_UP) {
                        setSearchFocus(false, showKeyboard = false)
                        jumpPage(if (mapped == GarahoKey.SOFT_LEFT_TOP) -1 else 1)
                    }
                    return@interceptor true
                }
                // Let EditText consume typing, backspace, cursor Left/Right, and T9/IME events.
                if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                    if (event.action == KeyEvent.ACTION_UP) handleBackAction()
                    return@interceptor true
                }
                searchInput.dispatchKeyEvent(event)
                return@interceptor true
            }

            // Grid focused: direct printable QWERTY key jumps smoothly into search input.
            if (event.action == KeyEvent.ACTION_DOWN && mapped == GarahoKey.UNKNOWN && !event.isCtrlPressed && !event.isAltPressed) {
                val uni = event.unicodeChar
                if (uni > 32 && Character.isLetterOrDigit(uni)) {
                    setSearchFocus(true, showKeyboard = false)
                    val ch = uni.toChar().toString()
                    val existing = searchInput.text?.toString().orEmpty()
                    searchInput.setText(existing + ch)
                    searchInput.setSelection(searchInput.text?.length ?: 0)
                    return@interceptor true
                }
            }
            false
        }

        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> {
                    if (!packLoaded || names.isEmpty() || focus < IconGridModel.COLUMNS) {
                        setSearchFocus(true, showKeyboard = true)
                    } else {
                        moveFocus(0, -1)
                    }
                    true
                }
                GarahoKey.DPAD_DOWN -> { moveFocus(0, 1); true }
                GarahoKey.DPAD_LEFT -> { moveFocus(-1, 0); true }
                GarahoKey.DPAD_RIGHT -> { moveFocus(1, 0); true }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> { selectCurrent(); true }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { handleBackAction(); true }
                GarahoKey.SOFT_LEFT_BOTTOM -> {
                    if (searchFocused) {
                        if (currentQuery.isNotEmpty()) clearSearchQuery(keepFocus = true)
                        else setSearchFocus(false, showKeyboard = false)
                    } else {
                        setSearchFocus(true, showKeyboard = true)
                    }
                    true
                }
                GarahoKey.SOFT_LEFT_TOP -> { jumpPage(-1); true }
                GarahoKey.SOFT_RIGHT_TOP -> { jumpPage(1); true }
                else -> false
            }
        }
    }

    private fun handleBackAction() {
        when {
            searchFocused && currentQuery.isNotEmpty() -> clearSearchQuery(keepFocus = true)
            searchFocused -> setSearchFocus(false, showKeyboard = false)
            currentQuery.isNotEmpty() -> clearSearchQuery(keepFocus = false)
            else -> dismiss()
        }
    }

    private fun setSearchFocus(active: Boolean, showKeyboard: Boolean) {
        if (searchFocused == active && !showKeyboard) return
        searchFocused = active
        searchInput.isFocusable = active
        searchInput.isFocusableInTouchMode = active
        if (active) {
            searchInput.requestFocus()
            searchInput.setSelection(searchInput.text?.length ?: 0)
            if (showKeyboard) {
                searchInput.post {
                    runCatching {
                        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            }
        } else {
            searchInput.clearFocus()
            hideIme()
        }
        updateSearchBarVisuals()
        updateHighlight()
        syncSoftkeys()
    }

    private fun hideIme() {
        if (!::searchInput.isInitialized) return
        runCatching {
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
        }
    }

    private fun clearSearchQuery(keepFocus: Boolean) {
        if (::searchInput.isInitialized && searchInput.text?.isNotEmpty() == true) {
            searchInput.setText("")
        } else {
            onQueryChanged("")
        }
        if (!keepFocus) setSearchFocus(false, showKeyboard = false)
    }

    private fun updateSearchBarVisuals() {
        if (!::searchClearBtn.isInitialized) return
        searchClearBtn.visibility = if (currentQuery.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun syncSoftkeys() {
        val searchLabel = if (searchFocused && currentQuery.isNotEmpty()) {
            activity.getString(R.string.icon_pack_search_clear)
        } else {
            activity.getString(R.string.gui_s_033)
        }
        dialog.syncSoftkeys(
            SoftkeyScene.EDITOR,
            SoftkeyLabels(
                leftTop = activity.getString(R.string.garaho_font_editor_key_prev),
                leftBottom = searchLabel,
                center = activity.getString(R.string.garaho_font_editor_key_select),
                rightTop = activity.getString(R.string.garaho_font_editor_key_next),
                rightBottom = activity.getString(R.string.garaho_font_editor_key_back)
            )
        )
    }

    // ---- pack loading & async search index --------------------------------------------

    private fun loadPack() {
        if (loadingPack || packLoaded) return
        loadingPack = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val opened = runCatching { IconPack.open(activity, packPackage, true) }.getOrNull()
                val installedLabels = collectInstalledAppLabels()
                val indexed = opened?.names.orEmpty().map { drawableName ->
                    val aliases = opened?.aliasesFor(drawableName).orEmpty()
                    val labels = opened?.packagesFor(drawableName).orEmpty()
                        .mapNotNull { installedLabels[it] }
                    IconSearchIndex.buildEntry(drawableName, aliases, labels)
                }
                opened to indexed
            }
            loadingPack = false
            if (!dialog.isShowing) return@launch
            pack = loaded.first
            allEntries = loaded.second
            packLoaded = true
            applyFilteredResults(
                if (currentQuery.isBlank()) allEntries
                else IconSearchIndex.filter(allEntries, currentQuery)
            )
        }
    }

    private fun collectInstalledAppLabels(): Map<String, String> = runCatching {
        val pm = activity.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val out = HashMap<String, String>(128)
        for (ri in pm.queryIntentActivities(intent, 0)) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg in out) continue
            val label = runCatching { ri.loadLabel(pm)?.toString()?.trim() }.getOrNull().orEmpty()
            if (label.isNotEmpty()) out[pkg] = label
        }
        out
    }.getOrDefault(emptyMap())

    private fun onQueryChanged(raw: String) {
        currentQuery = raw
        updateSearchBarVisuals()
        syncSoftkeys()
        if (!packLoaded) return
        filterJob?.cancel()
        val request = ++filterToken
        val snapshot = allEntries
        if (raw.isBlank()) {
            applyFilteredResults(snapshot)
            return
        }
        filterJob = scope.launch {
            delay(120L)
            val filtered = withContext(Dispatchers.Default) {
                IconSearchIndex.filter(snapshot, raw)
            }
            if (request != filterToken || !dialog.isShowing) return@launch
            applyFilteredResults(filtered)
        }
    }

    private fun applyFilteredResults(filtered: List<IconSearchEntry>) {
        names = filtered.map { it.drawableName }
        page = 0
        focus = 0
        pendingSelect = -1
        pageBitmaps = emptyMap()
        pageLoading = false
        loadToken++
        buildPage()
        scrollView.scrollTo(0, 0)
        refreshHeader()
        if (names.isNotEmpty()) loadPage(0)
    }

    private fun loadPage(targetPage: Int) {
        val activePack = pack ?: return
        val total = names.size
        if (total <= 0) return
        val range = IconGridModel.pageRange(targetPage, total)
        if (range.isEmpty()) return
        val request = ++loadToken
        pageLoading = true
        if (pendingSelect !in range) pendingSelect = -1
        refreshHeader()
        val entries = range.map { it to names[it] }
        val thumbPx = dp(56).coerceAtLeast(72)
        scope.launch {
            val rendered = withContext(Dispatchers.IO) {
                entries.associate { (index, iconName) ->
                    index to runCatching { renderThumb(activePack, iconName, thumbPx) }.getOrNull()
                }
            }
            if (request != loadToken || !dialog.isShowing || targetPage != page) return@launch
            pageBitmaps = rendered
            pageLoading = false
            bindPageImages()
            refreshHeader()
            val wanted = pendingSelect
            pendingSelect = -1
            if (wanted >= 0 && wanted == focus) selectCurrent()
        }
    }

    private fun renderThumb(pack: IconPack, iconName: String, sizePx: Int): Bitmap? {
        val drawable = pack.drawable(iconName) ?: return null
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }

    // ---- grid rendering ----------------------------------------------------------------

    private fun buildPage() {
        gridBox.removeAllViews()
        pageCells.clear()
        if (!packLoaded) {
            addMessage(activity.getString(R.string.v_loading))
            return
        }
        if (names.isEmpty()) {
            val emptyText = if (currentQuery.isNotBlank()) {
                activity.getString(R.string.icon_pack_search_empty)
            } else {
                activity.getString(R.string.v_no_items)
            }
            addMessage(emptyText)
            return
        }
        val range = IconGridModel.pageRange(page, names.size)
        if (range.isEmpty()) {
            addMessage(activity.getString(R.string.v_no_items))
            return
        }
        for (rowIndex in 0 until IconGridModel.ROWS) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            for (column in 0 until IconGridModel.COLUMNS) {
                val index = range.first + rowIndex * IconGridModel.COLUMNS + column
                val cellParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
                if (index <= range.last) {
                    val holder = buildCell(index, names[index])
                    pageCells.add(holder)
                    row.addView(holder.root, cellParams)
                } else {
                    row.addView(View(activity), LinearLayout.LayoutParams(0, dp(88), 1f).apply {
                        marginStart = dp(3)
                        marginEnd = dp(3)
                    })
                }
            }
            gridBox.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
            })
        }
        bindPageImages()
        updateHighlight()
    }

    private fun addMessage(text: String) {
        val message = TextView(activity).apply {
            this.text = text
            textSize = 14f
            typeface = FontManager.current
            setTextColor(secondaryInk)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(40), dp(16), dp(16))
            DialogFocus.stripNativeFocus(this)
        }
        gridBox.addView(message, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun buildCell(index: Int, iconName: String): CellHolder {
        val cellRoot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = dp(86)
            setPadding(dp(4), dp(6), dp(4), dp(6))
            isClickable = true
            contentDescription = iconName
            setOnClickListener { onCellClicked(index) }
            DialogFocus.stripNativeFocus(this)
        }
        val iconBox = FrameLayout(activity).apply { DialogFocus.stripNativeFocus(this) }
        val image = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(2), dp(2), dp(2), dp(2))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.GONE
            DialogFocus.stripNativeFocus(this)
        }
        val fallback = TextView(activity).apply {
            text = IconGridModel.fallbackInitial(iconName)
            textSize = 20f
            typeface = Typeface.create(FontManager.current, Typeface.BOLD)
            gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ColorUtils.setAlphaComponent(resolvedInk, if (tokens.dark) 44 else 22))
            }
            DialogFocus.stripNativeFocus(this)
        }
        iconBox.addView(image, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
        iconBox.addView(fallback, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
        cellRoot.addView(iconBox, LinearLayout.LayoutParams(dp(46), dp(46)))

        val label = TextView(activity).apply {
            text = iconName
            textSize = 10.5f
            typeface = FontManager.current
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1f)
            setPadding(dp(2), dp(3), dp(2), 0)
            DialogFocus.stripNativeFocus(this)
        }
        cellRoot.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return CellHolder(index, iconName, cellRoot, image, fallback, label)
    }

    private fun bindPageImages() {
        for (holder in pageCells) {
            val bitmap = pageBitmaps[holder.index]
            if (bitmap != null) {
                holder.image.setImageBitmap(bitmap)
                holder.image.visibility = View.VISIBLE
                holder.fallback.visibility = View.GONE
            } else {
                holder.image.setImageDrawable(null)
                holder.image.visibility = View.GONE
                holder.fallback.text = IconGridModel.fallbackInitial(holder.iconName)
                holder.fallback.visibility = View.VISIBLE
            }
        }
    }

    private fun updateHighlight() {
        val selectedFill = ColorUtils.setAlphaComponent(resolvedAccent, if (tokens.dark) 44 else 24)
        val strokeColor = ColorUtils.setAlphaComponent(resolvedAccent, if (tokens.dark) 168 else 128)
        val strokePx = (1f * style.density).toInt().coerceAtLeast(1)
        val cornerPx = (6f * style.density)
        for (holder in pageCells) {
            val selected = !searchFocused && holder.index == focus
            holder.root.background = if (selected) {
                GradientDrawable().apply {
                    setColor(selectedFill)
                    setStroke(strokePx, strokeColor)
                    cornerRadius = cornerPx
                }
            } else {
                null
            }
            holder.label.setTextColor(if (selected) resolvedInk else secondaryInk)
            holder.fallback.setTextColor(if (selected) resolvedAccent else resolvedInk)
        }
    }

    private fun refreshHeader() {
        if (!::titleView.isInitialized) return
        titleView.text = packLabel.ifBlank { activity.getString(R.string.v_from_pack) }
        val total = names.size
        val focusedName = names.getOrNull(focus).orEmpty()
        focusedNameView.text = focusedName
        if (pageLoading && pageBitmaps.isEmpty() && total > 0) {
            focusedNameView.text = activity.getString(R.string.v_loading)
        }
        focusedNameView.visibility = if (total > 0) View.VISIBLE else View.GONE
    }

    // ---- focus / navigation ------------------------------------------------------------

    private fun moveFocus(dx: Int, dy: Int) {
        if (!packLoaded || names.isEmpty()) return
        val next = IconGridModel.move(focus, dx, dy, names.size)
        if (next != focus) focusTo(next)
    }

    private fun jumpPage(delta: Int) {
        if (!packLoaded || names.isEmpty()) return
        val next = IconGridModel.pageStep(focus, delta, names.size)
        if (next != focus) focusTo(next)
    }

    private fun focusTo(next: Int) {
        if (next !in names.indices) return
        val targetPage = IconGridModel.pageOf(next, names.size)
        val pageChanged = targetPage != page
        focus = next
        pendingSelect = -1
        if (pageChanged) {
            page = targetPage
            pageBitmaps = emptyMap()
            pageLoading = false
            buildPage()
            scrollView.scrollTo(0, 0)
            refreshHeader()
            loadPage(targetPage)
        } else {
            updateHighlight()
            refreshHeader()
        }
        scrollToFocus(true)
    }

    private fun onCellClicked(index: Int) {
        if (index !in names.indices) return
        if (searchFocused) setSearchFocus(false, showKeyboard = false)
        if (index != focus) {
            focus = index
            pendingSelect = -1
            updateHighlight()
            refreshHeader()
        }
        selectCurrent()
    }

    private fun selectCurrent() {
        val activePack = pack ?: return
        val total = names.size
        if (total <= 0 || focus !in 0 until total) return
        if (pageLoading) {
            pendingSelect = focus
            return
        }
        if (pageBitmaps[focus] == null) {
            Toast.makeText(activity, R.string.v_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val iconName = names[focus]
        pendingSelect = -1
        dialog.dismiss()
        onPick(activePack, iconName)
    }

    private fun topInGrid(view: View): Int {
        var total = 0
        var current: View? = view
        while (current != null && current !== gridBox) {
            total += current.top
            current = current.parent as? View
        }
        return total
    }

    private fun scrollToFocus(smooth: Boolean) {
        val holder = pageCells.firstOrNull { it.index == focus } ?: return
        scrollView.post {
            val viewport = scrollView.height - oemGuardPx
            if (viewport <= 0 || holder.root.parent == null) return@post
            val top = topInGrid(holder.root)
            val bottom = top + holder.root.height
            val current = scrollView.scrollY
            val destination = when {
                top < current + dp(2) -> (top - dp(4)).coerceAtLeast(0)
                bottom > current + viewport - dp(2) -> (bottom - viewport + dp(6)).coerceAtLeast(0)
                else -> -1
            }
            if (destination >= 0) {
                if (smooth) scrollView.smoothScrollTo(0, destination) else scrollView.scrollTo(0, destination)
            }
        }
    }
}
