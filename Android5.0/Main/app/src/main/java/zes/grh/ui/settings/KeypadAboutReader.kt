package zes.grh.ui.settings

import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import zes.grh.BuildConfig
import zes.grh.R
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.garaho.PanelMotion
import zes.grh.garaho.UiTypography
import zes.grh.ui.launcher.Home
import kotlin.math.max

/**
 * Full-screen, physical-keypad-first About reader. Replaces the old touch `Panel` for
 * `showAbout(home)` while keeping every piece of About information reachable:
 *
 *  - Hero identity (launcher mark, 35Garaho, version + version code, tagline, intro, free note)
 *  - Privacy & permissions explanation page (all `about_*` permission texts) with direct
 *    re-entry into the keypad-operated [GarahoPermissionsScreen]
 *  - Weather data page: Open-Meteo / CC BY 4.0 / JMA / JMA terms links, attribution,
 *    disclaimer and the BYOK privacy note
 *  - Project & licences page: licensing, font, icon, independent-project notes and repository
 *  - Third-party licences page: the five bundled licence documents, all loaded from the same
 *    `assets` files as before, plus the complete grouped dependency list from `modules.txt`
 *
 * Navigation is a page stack in one [KeypadDialog]: D-pad Up/Down walks every focus stop
 * (hero, paragraphs, notes and action rows) with top-aligned auto-scroll; OK runs the focused
 * action or turns to the next reading stop; Back pops one page (and closes at the root);
 * the right softkey mirrors Back, the left softkey closes, and the centre softkey is Select.
 * There is no Android focus system, no touch-only control and no old `Panel` on this path.
 */
internal class KeypadAboutReader(private val home: Home) {
    private enum class StopKind { HERO, HEADING, BODY, NOTE, ACTION }

    private sealed interface Action {
        data object None : Action
        data class OpenPage(val page: String) : Action
        data class OpenUrl(val url: String) : Action
        data object Permissions : Action
        data object Unpublished : Action
    }

    private data class Stop(
        val kind: StopKind,
        val title: String = "",
        val body: String = "",
        val summary: String = "",
        val action: Action = Action.None
    )

    private class Frame(val page: String, var stops: List<Stop>, var selected: Int = 0)

    private class StopBinding(val root: View, val texts: List<Pair<TextView, Int>>)

    private val style = KeypadReaderStyle(home)
    private val dialog = KeypadDialog(home, KeyConfig(home.p), home.p)
    private val stack = ArrayList<Frame>()
    private val assets = HashMap<String, String>()

    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var softBar: SoftkeyBarView
    private val stopViews = ArrayList<View>()
    private val bindings = ArrayList<StopBinding>()

    init {
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> { moveSelection(-1); true }
                GarahoKey.DPAD_DOWN -> { moveSelection(1); true }
                else -> false
            }
            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> { activateSelected(); true }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> { back(); true }
                GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_LEFT_TOP -> { dialog.dismiss(); true }
                else -> false
            }
        }
        dialog.setOnDismissListener { dialog.keyController.barrier() }
        dialog.onFocusGained = { refreshCurrentPage() }
    }

    // ----------------------------------------------------------------------------------------
    //  Show / page stack
    // ----------------------------------------------------------------------------------------

    fun show() {
        if (dialog.isShowing) return
        dialog.setCanceledOnTouchOutside(false)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        root = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.pageBackground)
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        titleView = TextView(home).apply {
            UiTypography.stylePageTitle(this, style.ink)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val header = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(16), style.dp(14), style.dp(16), style.dp(8))
            setBackgroundColor(style.pageBackground)
            addView(titleView, LinearLayout.LayoutParams(-1, -2))
        }
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        content = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, style.dp(4), 0, style.dp(24))
            DialogFocus.blockDescendantFocus(this)
        }
        scroll = ScrollView(home).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setBackgroundColor(style.pageBackground)
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(home, home.p).apply {
            translucentBackdrop = style.followHome
            applyTheme(style.surface, style.ink, style.accent)
        }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.bindSoftkeyBar(softBar)
        dialog.syncSoftkeys(
            SoftkeyScene.SETTINGS,
            SoftkeyLabels(
                leftBottom = home.getString(R.string.garaho_font_editor_key_close),
                center = home.getString(R.string.garaho_font_editor_key_select),
                rightBottom = home.getString(R.string.garaho_font_editor_key_back)
            )
        )

        stack.clear()
        stack += Frame(AboutPages.ROOT, buildPage(AboutPages.ROOT), 0)
        renderPage(initial = true)

        PanelMotion.applyInstant(dialog)
        home.showDialogKeepingBars(dialog)
        dialog.keyController.barrier()
        scroll.post { scrollToSelected(alignTop = false) }
    }

    private fun currentPage(): Frame = stack[stack.lastIndex]

    private fun openPage(page: String) {
        stack += Frame(page, buildPage(page), 0)
        renderPage(initial = true)
    }

    private fun back() {
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            renderPage(initial = false)
        } else {
            dialog.dismiss()
        }
    }

    /**
     * Rebuilds the current page without leaving it. Called on window focus gain so the
     * permission summary row updates after returning from Permissions & Diagnostics while
     * the cursor position is preserved.
     */
    private fun refreshCurrentPage() {
        if (stack.isEmpty() || !::titleView.isInitialized) return
        val frame = currentPage()
        frame.stops = buildPage(frame.page)
        frame.selected = frame.selected.coerceIn(0, (frame.stops.size - 1).coerceAtLeast(0))
        renderPage(initial = false)
    }

    private fun moveSelection(delta: Int) {
        val frame = currentPage()
        if (frame.stops.isEmpty()) return
        val size = frame.stops.size
        frame.selected = ((frame.selected + delta) % size + size) % size
        paintFocus()
        scrollToSelected(alignTop = true)
    }

    private fun activateSelected() {
        val frame = currentPage()
        val stop = frame.stops.getOrNull(frame.selected) ?: return
        when (val action = stop.action) {
            Action.None -> advanceReading()
            is Action.OpenPage -> openPage(action.page)
            is Action.OpenUrl -> home.launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse(action.url)))
            Action.Permissions -> showKeypadPermissions(home)
            Action.Unpublished -> home.toast(R.string.about_unpublished)
        }
    }

    /** OK on a text stop: page down inside an over-tall block, otherwise move to the next stop. */
    private fun advanceReading() {
        val view = stopViews.getOrNull(currentPage().selected) ?: return
        val viewport = scroll.height
        if (viewport > 0 && view.bottom > scroll.scrollY + viewport + style.dp(2)) {
            scroll.smoothScrollBy(0, max(style.dp(40), (viewport * 0.8f).toInt()))
            return
        }
        moveSelection(1)
    }

    /** Mirrors a touch tap on a stop (KYF42 has no touch screen; keypad is the primary path). */
    private fun onStopClicked(index: Int) {
        val frame = currentPage()
        if (index !in frame.stops.indices) return
        frame.selected = index
        val stop = frame.stops[index]
        if (stop.action != Action.None) {
            activateSelected()
        } else {
            paintFocus()
            scrollToSelected(alignTop = true)
        }
    }

    // ----------------------------------------------------------------------------------------
    //  Page content
    // ----------------------------------------------------------------------------------------

    private fun readAsset(path: String): String = assets.getOrPut(path) {
        runCatching { home.assets.open(path).bufferedReader().use { it.readText() } }.getOrDefault("")
    }

    private fun bodyStops(text: String, maxChars: Int = ReaderTextChunks.ABOUT_MAX_CHARS): List<Stop> =
        ReaderTextChunks.split(text, maxChars).map { Stop(StopKind.BODY, body = it) }

    private fun noteStops(text: String, maxChars: Int = ReaderTextChunks.ABOUT_MAX_CHARS): List<Stop> =
        ReaderTextChunks.split(text, maxChars).map { Stop(StopKind.NOTE, body = it) }

    private fun headingStops(text: String): List<Stop> = listOf(Stop(StopKind.HEADING, title = text))

    private fun action(title: String, summary: String = "", action: Action): Stop =
        Stop(StopKind.ACTION, title = title, summary = summary, action = action)

    private fun pageTitle(page: String): String = when (page) {
        AboutPages.ROOT -> home.getString(R.string.z_about)
        AboutPages.PRIVACY -> home.getString(R.string.about_permission)
        AboutPages.WEATHER, AboutPages.LIC_WEATHER -> home.getString(R.string.about_weather)
        AboutPages.PROJECT -> home.getString(R.string.about_project)
        AboutPages.COMPONENTS -> home.getString(R.string.about_third)
        AboutPages.LIC_APACHE -> home.getString(R.string.about_licence_apache_title)
        AboutPages.LIC_UNICODE -> home.getString(R.string.about_licence_unicode_title)
        AboutPages.LIC_NOTICE -> home.getString(R.string.about_licence_notice_title)
        AboutPages.LIC_SUMMARY -> home.getString(R.string.about_licence_summary_title)
        else -> home.getString(R.string.z_about)
    }

    private fun buildPage(page: String): List<Stop> = when (page) {
        AboutPages.PRIVACY -> buildPrivacy()
        AboutPages.WEATHER -> buildWeather()
        AboutPages.PROJECT -> buildProject()
        AboutPages.COMPONENTS -> buildComponents()
        AboutPages.LIC_APACHE -> licenceStops(
            AboutAssets.APACHE_LICENSE,
            listOf(home.getString(R.string.about_licence_apache_title) to AboutLinks.APACHE_2_0)
        )
        AboutPages.LIC_UNICODE -> licenceStops(
            AboutAssets.UNICODE_LICENSE,
            listOf("Unicode" to AboutLinks.UNICODE_LICENSE)
        )
        AboutPages.LIC_NOTICE -> licenceStops(
            AboutAssets.UNICODE_NOTICE,
            listOf("Unicode" to AboutLinks.UNICODE_LICENSE)
        )
        AboutPages.LIC_WEATHER -> licenceStops(
            AboutAssets.WEATHER_SOURCES,
            listOf("Open-Meteo" to AboutLinks.OPEN_METEO, "JMA" to AboutLinks.JMA)
        )
        AboutPages.LIC_SUMMARY -> licenceStops(AboutAssets.LICENSE_SUMMARY, emptyList())
        else -> buildRoot()
    }

    private fun buildRoot(): List<Stop> {
        val out = ArrayList<Stop>()
        out += Stop(
            StopKind.HERO,
            title = "35Garaho\n${BuildConfig.VERSION_NAME}  ·  ${BuildConfig.VERSION_CODE}",
            body = home.getString(R.string.about_tag)
        )
        out += bodyStops(home.getString(R.string.about_intro))
        out += noteStops(home.getString(R.string.about_free))

        out += action(
            home.getString(R.string.perm_title),
            PermissionsPanel.summary(home),
            Action.Permissions
        )
        out += action(
            home.getString(R.string.about_permission),
            action = Action.OpenPage(AboutPages.PRIVACY)
        )
        out += action(
            home.getString(R.string.about_weather),
            "Open-Meteo · JMA",
            Action.OpenPage(AboutPages.WEATHER)
        )
        out += action(
            home.getString(R.string.about_project),
            home.getString(R.string.about_license),
            Action.OpenPage(AboutPages.PROJECT)
        )
        out += action(
            home.getString(R.string.about_third),
            "Apache 2.0 · Unicode · Open-Meteo · JMA",
            Action.OpenPage(AboutPages.COMPONENTS)
        )
        val repo = BuildConfig.REPOSITORY_URL
        out += action(
            home.getString(R.string.about_repo),
            if (repo.isBlank()) home.getString(R.string.about_unpublished) else repo,
            if (repo.isBlank()) Action.Unpublished else Action.OpenUrl(repo)
        )
        out += noteStops(home.getString(R.string.about_independent))
        return out
    }

    private fun buildPrivacy(): List<Stop> {
        val out = ArrayList<Stop>()
        for (res in listOf(
            R.string.about_calendar,
            R.string.about_location,
            R.string.about_music,
            R.string.about_controls,
            R.string.about_files,
            R.string.about_private
        )) {
            out += bodyStops(home.getString(res))
        }
        out += action(
            home.getString(R.string.perm_title),
            PermissionsPanel.summary(home),
            Action.Permissions
        )
        return out
    }

    private fun buildWeather(): List<Stop> {
        val out = ArrayList<Stop>()
        // JMA weather attribution and verbatim-relay notice: the official Japanese credit
        // wording is preserved while the surrounding statement is localized.
        out += bodyStops(home.getString(R.string.garaho_wx_jma_about))
        out += bodyStops(
            home.getString(R.string.garaho_wx_jma_attribution) + "\n" +
                home.getString(R.string.garaho_wx_jma_verbatim)
        )
        out += action("Open-Meteo", AboutLinks.OPEN_METEO, Action.OpenUrl(AboutLinks.OPEN_METEO))
        out += action("CC BY 4.0", AboutLinks.CC_BY_4_0, Action.OpenUrl(AboutLinks.CC_BY_4_0))
        out += action(home.getString(R.string.garaho_wx_jma_source_title), AboutLinks.JMA, Action.OpenUrl(AboutLinks.JMA))
        out += action(home.getString(R.string.about_terms), AboutLinks.JMA_TERMS, Action.OpenUrl(AboutLinks.JMA_TERMS))
        out += bodyStops(home.getString(R.string.about_weather_disclaimer))
        out += bodyStops(home.getString(R.string.garaho_wx_jma_japan_only))
        out += bodyStops(home.getString(R.string.about_private))
        return out
    }

    private fun buildProject(): List<Stop> {
        val out = ArrayList<Stop>()
        out += headingStops(home.getString(R.string.about_license))
        out += bodyStops(home.getString(R.string.about_status))
        out += bodyStops(home.getString(R.string.about_font))
        out += bodyStops(home.getString(R.string.about_icons))
        out += bodyStops(home.getString(R.string.about_independent))
        val repo = BuildConfig.REPOSITORY_URL
        if (repo.isBlank()) {
            out += action(
                home.getString(R.string.about_repo),
                home.getString(R.string.about_unpublished),
                Action.Unpublished
            )
            out += noteStops(home.getString(R.string.about_unpublished))
        } else {
            out += action(home.getString(R.string.about_repo), repo, Action.OpenUrl(repo))
        }
        out += action(
            home.getString(R.string.about_third),
            action = Action.OpenPage(AboutPages.COMPONENTS)
        )
        return out
    }

    private fun buildComponents(): List<Stop> {
        val out = ArrayList<Stop>()
        out += bodyStops(home.getString(R.string.about_dependencies))
        out += action(home.getString(R.string.about_licence_apache_title), action = Action.OpenPage(AboutPages.LIC_APACHE))
        out += action(home.getString(R.string.about_licence_unihan_title), action = Action.OpenPage(AboutPages.LIC_UNICODE))
        out += action(home.getString(R.string.about_licence_notice_title), action = Action.OpenPage(AboutPages.LIC_NOTICE))
        out += action(home.getString(R.string.about_weather), "Open-Meteo · JMA", Action.OpenPage(AboutPages.LIC_WEATHER))
        out += action(home.getString(R.string.about_licence_summary_title), action = Action.OpenPage(AboutPages.LIC_SUMMARY))

        val groups = AboutModules.groups(readAsset(AboutAssets.MODULES))
        for ((family, coordinates) in groups) {
            out += headingStops(family)
            for (part in ReaderTextChunks.split(
                AboutModules.lines(coordinates),
                ReaderTextChunks.MODULE_MAX_CHARS
            )) {
                out += Stop(StopKind.BODY, body = part)
            }
        }
        return out
    }

    private fun licenceStops(assetPath: String, links: List<Pair<String, String>>): List<Stop> {
        val out = ArrayList<Stop>()
        val text = readAsset(assetPath)
        if (text.isBlank()) {
            out += noteStops(home.getString(R.string.z_unavailable))
        } else {
            out += ReaderTextChunks.split(text, ReaderTextChunks.LICENCE_MAX_CHARS)
                .map { Stop(StopKind.BODY, body = it) }
        }
        for ((title, url) in links) out += action(title, url, Action.OpenUrl(url))
        return out
    }

    // ----------------------------------------------------------------------------------------
    //  Rendering
    // ----------------------------------------------------------------------------------------

    private fun renderPage(initial: Boolean) {
        val frame = currentPage()
        titleView.text = pageTitle(frame.page)
        content.removeAllViews()
        stopViews.clear()
        bindings.clear()
        for (index in frame.stops.indices) {
            val binding = createStopView(index)
            bindings += binding
            stopViews += binding.root
            content.addView(binding.root)
        }
        paintFocus()
        if (initial) {
            scroll.scrollTo(0, 0)
            scroll.post { scrollToSelected(alignTop = false) }
        } else {
            scrollToSelected(alignTop = true)
        }
    }

    private fun createStopView(index: Int): StopBinding {
        val stop = currentPage().stops[index]
        val container = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(16), style.dp(8), style.dp(16), style.dp(8))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = style.dp(4) }
        }
        val texts = ArrayList<Pair<TextView, Int>>()
        fun add(tv: TextView, color: Int, lp: LinearLayout.LayoutParams) {
            tv.setTextColor(color)
            texts += tv to color
            container.addView(tv, lp)
        }

        when (stop.kind) {
            StopKind.HERO -> {
                val title = TextView(home).apply {
                    text = stop.title
                    textSize = 19f
                    typeface = style.typeface(bold = true)
                    setLineSpacing(style.dp(2).toFloat(), 1f)
                    val mark = home.getDrawable(R.mipmap.ic_launcher)?.mutate()
                    mark?.setBounds(0, 0, style.dp(48), style.dp(48))
                    setCompoundDrawablesRelative(mark, null, null, null)
                    compoundDrawablePadding = style.dp(12)
                    setPadding(0, 0, 0, style.dp(8))
                }
                add(title, style.ink, LinearLayout.LayoutParams(-1, -2))
                val tagline = TextView(home).apply {
                    text = stop.body
                    textSize = 16.5f
                    typeface = style.typeface(bold = true)
                    setLineSpacing(style.dp(2).toFloat(), 1f)
                }
                add(tagline, style.ink, LinearLayout.LayoutParams(-1, -2))
            }

            StopKind.HEADING -> {
                val tv = TextView(home).apply {
                    text = stop.title
                    UiTypography.styleSection(this, style.accentText)
                    setPadding(0, style.dp(12), 0, style.dp(2))
                }
                add(tv, style.accentText, LinearLayout.LayoutParams(-1, -2))
            }

            StopKind.BODY -> {
                val tv = TextView(home).apply {
                    text = stop.body
                    textSize = 16f
                    typeface = style.typeface()
                    setLineSpacing(style.dp(3).toFloat(), 1f)
                    setPadding(style.dp(2), style.dp(2), style.dp(2), style.dp(2))
                }
                add(tv, style.ink, LinearLayout.LayoutParams(-1, -2))
            }

            StopKind.NOTE -> {
                val tv = TextView(home).apply {
                    text = stop.body
                    textSize = 14.5f
                    typeface = style.typeface(italic = true)
                    setLineSpacing(style.dp(3).toFloat(), 1f)
                    setPadding(style.dp(2), style.dp(2), style.dp(2), style.dp(2))
                }
                add(tv, style.secondary, LinearLayout.LayoutParams(-1, -2))
            }

            StopKind.ACTION -> {
                val row = LinearLayout(home).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = style.dp(54)
                }
                val column = LinearLayout(home).apply { orientation = LinearLayout.VERTICAL }
                val title = TextView(home).apply {
                    text = stop.title
                    textSize = 16.5f
                    typeface = style.typeface(bold = true)
                    setLineSpacing(style.dp(2).toFloat(), 1f)
                    setPadding(0, style.dp(6), style.dp(8), if (stop.summary.isEmpty()) style.dp(6) else 0)
                }
                title.setTextColor(style.ink)
                texts += title to style.ink
                column.addView(title, LinearLayout.LayoutParams(-1, -2))
                if (stop.summary.isNotEmpty()) {
                    val summary = TextView(home).apply {
                        text = stop.summary
                        textSize = 12.5f
                        typeface = style.typeface()
                        setLineSpacing(style.dp(2).toFloat(), 1.08f)
                        setPadding(0, style.dp(2), style.dp(8), style.dp(6))
                    }
                    summary.setTextColor(style.secondary)
                    texts += summary to style.secondary
                    column.addView(summary, LinearLayout.LayoutParams(-1, -2))
                }
                val chevron = TextView(home).apply {
                    text = "›"
                    textSize = 20f
                    typeface = style.typeface(bold = true)
                }
                chevron.setTextColor(style.accentText)
                texts += chevron to style.accentText
                row.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(chevron, LinearLayout.LayoutParams(-2, -2))
                container.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
        }

        container.setOnClickListener { onStopClicked(index) }
        DialogFocus.stripNativeFocus(container)
        return StopBinding(container, texts)
    }

    // ----------------------------------------------------------------------------------------
    //  Focus and scrolling
    // ----------------------------------------------------------------------------------------

    private fun paintFocus() {
        val frame = currentPage()
        for (index in bindings.indices) {
            val binding = bindings[index]
            val focused = index == frame.selected
            style.applyRowFocus(binding.root, focused)
            for ((tv, original) in binding.texts) {
                tv.setTextColor(if (focused) style.palette.content else original)
            }
        }
    }

    private fun scrollToSelected(alignTop: Boolean) {
        if (!::scroll.isInitialized) return
        val view = stopViews.getOrNull(currentPage().selected) ?: return
        scroll.post { applyScroll(view, alignTop, 0) }
    }

    private fun applyScroll(view: View, alignTop: Boolean, attempt: Int) {
        if (!::scroll.isInitialized || view.parent == null) return
        val viewport = scroll.height
        val contentView = scroll.getChildAt(0)
        if (viewport <= 0 || view.height <= 0 || contentView == null) {
            if (attempt < 3) scroll.post { applyScroll(view, alignTop, attempt + 1) }
            return
        }
        val maxScroll = max(0, contentView.height - viewport)
        val target = if (alignTop) {
            view.top - style.dp(4)
        } else {
            when {
                view.top < scroll.scrollY -> view.top - style.dp(6)
                view.bottom > scroll.scrollY + viewport -> view.bottom - viewport + style.dp(6)
                else -> scroll.scrollY
            }
        }
        scroll.scrollTo(0, target.coerceIn(0, maxScroll))
    }
}
