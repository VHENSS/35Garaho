package zes.grh.widget.weather

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zes.grh.R
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.garaho.UiTypography
import zes.grh.core.theme.Material
import zes.grh.ui.settings.DialogCorners
import zes.grh.widget.WidgetElements
import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetSize
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.min

/**
 * Keypad-first, full-screen Weather editor (the ガラホ family style shared with the Clock and
 * Sub-Grid editors).
 *
 * Everything the old touch form could do is a row in this single-column list: six providers,
 * JMA area picker, city search / lat-lon input, one-shot current location, QWeather host,
 * custom-JSON URL/headers/JSONPath fields, API keys per provider, per-size layout presets,
 * element visibility, refresh interval, test/parse preview, clear-local-data and save/cancel.
 *
 * Physical keys are routed through [KeypadDialog]:
 *  - D-pad Up/Down wraps through every row; Left/Right changes the selected value in place
 *    and OK opens the matching picker, quick menu or text subpage;
 *  - the top-left softkey saves, bottom-left collapses/expands the live preview, right-top
 *    opens the quick menu and right-bottom (or Back) cancels;
 *  - long-OK opens the quick menu as well; * toggles the preview; # opens the menu;
 *  - every row is also tappable and every sub-dialog is touch-operable.
 *
 * Draft isolation is preserved: nothing except the shared element-visibility prefs is written
 * before Save; Cancel/Back/global hang-up simply dismiss and discard. A draft belongs to this
 * dialog, so Cancel never changes the active provider or its credentials. Text entry uses a
 * dedicated keypad character subpage while keeping an EditText for touch/IME use.
 */
internal class WeatherEditor(
    private val activity: Activity,
    private val prefs: SharedPreferences,
    private val credentials: SharedPreferences,
    private val client: WeatherClient,
    private val initial: Query,
    private var interval: Int,
    private val last: String,
    currentSize: WidgetSize,
    initialLayouts: Map<WidgetSize, WidgetLayoutMode>,
    private val previewReport: Report?,
    private val onDismiss: () -> Unit,
    private val onClear: () -> Unit,
    private val onSave: (Query, Int, Report?, Map<WidgetSize, WidgetLayoutMode>) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var action: Job? = null
    private val sources = activity.resources.getStringArray(R.array.wx_sources)
    private val conditions = activity.resources.getStringArray(R.array.wx_skies)
    private val frequencies = activity.resources.getStringArray(R.array.wx_intervals)
    private val mappings = activity.resources.getStringArray(R.array.wx_fields)
    private val density = activity.resources.displayMetrics.density
    private val sysNight = (activity.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val uiTokens = zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val ink = uiTokens.ink
    private val background = uiTokens.surface
    private val accent = uiTokens.accent
    private val dark = uiTokens.dark
    private val style = WeatherKeypadStyle(activity, prefs, background, ink, accent)
    private val focusPalette = style.palette
    private val keyConfig = KeyConfig(prefs)
    private val dialog = KeypadDialog(activity, keyConfig, prefs)
    private val layoutPreview = WeatherPreviewView(activity, ink, accent, previewReport)

    private val layoutPresets: MutableMap<WidgetSize, WidgetLayoutMode> = initialLayouts.toMutableMap()
    private var activeSize = currentSize

    private var source = initial.source
    private var chosen: Place? = initial.place.takeIf { it.name.isNotBlank() }
    private var cityText: String = chosen?.name.orEmpty()
    private var region = initial.jmaCode
    private var regionName = if (region.isBlank()) "" else (JmaAreas.label(region, initial.language) ?: region)
    private val keys: MutableMap<Source, String> = Source.values().associateWith {
        Weather.privateString(credentials, "key." + it.name)
    }.toMutableMap().apply { put(initial.source, initial.key) }
    private var keyText = initial.key
    private var hostText = initial.host
    private var urlText = initial.url
    private var headersText = initial.headers
    private val paths: MutableList<String> = MutableList(mappings.size) { initial.paths.getOrElse(it) { "" } }
    private var result = ""
    private var errorRow: WeatherEditorRow? = null
    private var errorText = ""
    private var selected = 0
    private var preview: Pair<Query, Report>? = null
    private var previewExpanded = true
    private var child: WeatherKeypadChild? = null

    private var locationListener: LocationListener? = null
    private var locationTimeout: Job? = null
    private var awaitingPermission = false
    private var dismissed = false

    private lateinit var listScroll: ScrollView
    private lateinit var listBox: LinearLayout
    private lateinit var previewHolder: LinearLayout
    private lateinit var hintView: TextView
    private lateinit var statusView: TextView
    private lateinit var countView: TextView
    private lateinit var badgeView: TextView
    private lateinit var pillView: TextView
    private lateinit var softBar: SoftkeyBarView
    private var resultView: TextView? = null
    private val rowViews = ArrayList<LinearLayout>()
    private val rowLabels = ArrayList<TextView>()
    private val rowValues = ArrayList<TextView>()
    private val rowHints = ArrayList<TextView>()

    init {
        WidgetSize.values().forEach { if (!layoutPresets.containsKey(it)) layoutPresets[it] = WidgetLayoutMode.GRID }
        layoutPreview.show(activeSize, currentLayout())
    }

    private fun dp(n: Int): Int = (n * density).roundToInt()
    private fun str(id: Int): String = activity.getString(id)
    private fun currentLayout(): WidgetLayoutMode = layoutPresets[activeSize] ?: WidgetLayoutMode.GRID
    private fun focusCorner(halfHeightDp: Int): Float =
        min(DialogCorners.radiusPx(prefs, density), halfHeightDp * density)

    // ---------------------------------------------------------------- lifecycle

    fun show() {
        if (dismissed || dialog.isShowing) return
        configureKeyListener()
        buildLayout()
        rebuildList()
        refreshAll()
        dialog.returnHomeAction = { cancelAndClose() }
        dialog.setOnDismissListener { handleDismiss() }
        zes.grh.garaho.PanelMotion.applyInstant(dialog)
        (activity as? zes.grh.ui.launcher.Home)?.showDialogKeepingBars(dialog) ?: dialog.show()
    }

    fun close() {
        if (dialog.isShowing) dialog.dismiss() else handleDismiss()
    }

    private fun handleDismiss() {
        if (dismissed) return
        dismissed = true
        child?.dismiss()
        child = null
        stopLocation()
        action?.cancel()
        scope.cancel()
        onDismiss()
    }

    private fun cancelAndClose() {
        dialog.dismiss()
    }

    private fun configureKeyListener() {
        dialog.keyController.longPressableKeys = setOf(GarahoKey.OK)
        dialog.keyController.doublePressKeys = emptySet()
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> {
                    moveSelection(-1)
                    true
                }
                GarahoKey.DPAD_DOWN -> {
                    moveSelection(1)
                    true
                }
                GarahoKey.DPAD_LEFT -> {
                    adjustSelection(-1)
                    true
                }
                GarahoKey.DPAD_RIGHT -> {
                    adjustSelection(1)
                    true
                }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> {
                    activateSelected()
                    true
                }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                    cancelAndClose()
                    true
                }
                GarahoKey.SOFT_LEFT_TOP -> {
                    save()
                    true
                }
                GarahoKey.SOFT_LEFT_BOTTOM -> {
                    togglePreview()
                    true
                }
                GarahoKey.SOFT_RIGHT_TOP, GarahoKey.POUND -> {
                    openMenu()
                    true
                }
                GarahoKey.STAR -> {
                    togglePreview()
                    true
                }
                else -> key.isDigit
            }

            override fun onLongPress(key: GarahoKey): Boolean {
                if (key == GarahoKey.OK) {
                    openMenu()
                    return true
                }
                return false
            }
        }
    }

    // ---------------------------------------------------------------- layout

    private fun buildLayout() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (uiTokens.followHome) Color.TRANSPARENT else this@WeatherEditor.background)
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(6))
            setOnClickListener { openMenu() }
        }
        header.addView(TextView(activity).apply {
            text = str(R.string.wx_title)
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(ink)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2))

        // Quiet muted tabular metadata line (zero white-bordered pill badges).
        val metaRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, 0)
        }
        badgeView = TextView(activity).apply {
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(uiTokens.secondaryInk)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        pillView = TextView(activity).apply { visibility = View.GONE }
        countView = TextView(activity).apply {
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(uiTokens.secondaryInk)
            gravity = Gravity.END
            setPadding(dp(8), 0, 0, 0)
            maxLines = 1
        }
        metaRow.addView(badgeView, LinearLayout.LayoutParams(0, -2, 1f))
        metaRow.addView(countView, LinearLayout.LayoutParams(-2, -2))
        header.addView(metaRow, LinearLayout.LayoutParams(-1, -2))

        statusView = TextView(activity).apply {
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(uiTokens.mutedInk)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        header.addView(statusView, LinearLayout.LayoutParams(-1, -2))
        DialogFocus.stripNativeFocus(header)
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        // Weighted live preview; the left-bottom softkey collapses it to reclaim list height.
        previewHolder = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(2), dp(12), dp(4))
        }
        previewHolder.addView(layoutPreview, LinearLayout.LayoutParams(-1, -1))
        root.addView(previewHolder, LinearLayout.LayoutParams(-1, 0, PREVIEW_WEIGHT))

        listScroll = ScrollView(activity).apply {
            setPadding(0, 0, 0, 0)
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isFillViewport = true
        }
        listBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        listScroll.addView(listBox)
        root.addView(listScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Keep hintView out of the viewport: zero redundant bottom tutorial line above the softkey bar.
        hintView = TextView(activity).apply {
            text = str(R.string.garaho_font_editor_hint)
            visibility = View.GONE
        }

        softBar = SoftkeyBarView(activity, prefs).apply {
            applyTheme(this@WeatherEditor.background, ink, accent)
        }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))

        DialogFocus.blockDescendantFocus(root)
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(background)
        dialog.bindSoftkeyBar(softBar)
        zes.grh.garaho.FullscreenDialogChrome.bindSoftkeyTaps(dialog, softBar)
    }

    private fun rebuildList() {
        listBox.removeAllViews()
        rowViews.clear()
        rowLabels.clear()
        rowValues.clear()
        rowHints.clear()
        resultView = null
        var previousSection: WeatherEditorSection? = null
        val current = WeatherKeypadModel.rowsFor(source)
        for (i in current.indices) {
            val row = current[i]
            val section = WeatherKeypadModel.sectionFor(row)
            if (section != previousSection) {
                previousSection = section
                if (section != WeatherEditorSection.ACTIONS) addSectionHeader(section)
            }
            val container = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(6), dp(16), dp(6))
                setOnClickListener { onRowTapped(i) }
            }
            val line = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val label = TextView(activity).apply {
                textSize = UiTypography.ROW_SP
                typeface = FontManager.current
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            val value = TextView(activity).apply {
                textSize = UiTypography.VALUE_SP
                typeface = FontManager.current
                gravity = Gravity.END
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), 0, 0, 0)
            }
            line.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(value, LinearLayout.LayoutParams(-2, -2))
            container.addView(line, LinearLayout.LayoutParams(-1, -2))
            val hint = TextView(activity).apply {
                textSize = UiTypography.HINT_SP
                typeface = FontManager.current
                maxLines = 8
                visibility = View.GONE
                setPadding(0, dp(2), 0, 0)
                setLineSpacing(0f, 1.12f)
            }
            container.addView(hint, LinearLayout.LayoutParams(-1, -2))
            DialogFocus.stripNativeFocus(container)
            listBox.addView(container, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) })
            rowViews.add(container)
            rowLabels.add(label)
            rowValues.add(value)
            rowHints.add(hint)
            if (row == WeatherEditorRow.TEST && result.isNotBlank()) addResultView()
        }
    }

    private fun addSectionHeader(section: WeatherEditorSection) {
        val title = when (section) {
            WeatherEditorSection.CUSTOM_JSON -> sources[Source.CUSTOM.ordinal]
            WeatherEditorSection.LAYOUT -> str(R.string.wx_layout_appearance)
            WeatherEditorSection.ELEMENTS -> str(R.string.we_elements_title)
            else -> str(R.string.wx_location_source_title)
        }
        val description = when (section) {
            WeatherEditorSection.CUSTOM_JSON -> str(R.string.wx_mapping)
            WeatherEditorSection.ELEMENTS -> str(R.string.we_elements_hint)
            else -> null
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), if (listBox.childCount == 0) dp(6) else dp(22), dp(16), dp(3))
        }
        box.addView(TextView(activity).apply {
            text = title
            textSize = UiTypography.SECTION_SP
            typeface = UiTypography.headingFace()
            letterSpacing = UiTypography.SECTION_TRACKING
            setTextColor(style.valueColor)
            maxLines = 2
        }, LinearLayout.LayoutParams(-1, -2))
        if (!description.isNullOrBlank()) {
            box.addView(TextView(activity).apply {
                text = description
                textSize = UiTypography.HINT_SP
                typeface = FontManager.current
                setTextColor(style.secondaryColor)
                setLineSpacing(0f, 1.12f)
                setPadding(0, dp(2), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }
        DialogFocus.stripNativeFocus(box)
        listBox.addView(box, LinearLayout.LayoutParams(-1, -2))
    }

    private fun addResultView() {
        val blockBg = DialogFocus.blend(background, ink, if (dark) 0.12f else 0.05f)
        val view = TextView(activity).apply {
            text = result
            textSize = UiTypography.VALUE_SP
            typeface = FontManager.current
            setTextColor(DialogFocus.contentOn(blockBg, ink))
            setLineSpacing(0f, 1.15f)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            // Flat report block (no rounded promo card); the fill only groups parsed JSON lines.
            background = GradientDrawable().apply { setColor(blockBg) }
            maxLines = 32
            setTextIsSelectable(false)
        }
        DialogFocus.stripNativeFocus(view)
        listBox.addView(view, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(2)
            bottomMargin = dp(4)
        })
        resultView = view
    }

    private fun refreshAll() {
        refreshHeader()
        refreshList()
        refreshSoftkeys()
    }

    private fun refreshHeader() {
        badgeView.text = "${activeSize.cols}×${activeSize.rows} · ${sources[source.ordinal]}"
        pillView.text = sources[source.ordinal]
        val cachedLine = if (last.isNotBlank()) str(R.string.wx_cached) + " · " + last else ""
        statusView.text = cachedLine
        statusView.visibility = if (cachedLine.isEmpty()) View.GONE else View.VISIBLE
        countView.text = if (rows().isEmpty()) "" else "${selected + 1}/${rows().size}"
    }

    private fun refreshSoftkeys() {
        dialog.syncSoftkeys(
            SoftkeyScene.EDITOR,
            SoftkeyLabels(
                leftTop = str(R.string.wx_save),
                leftBottom = str(if (previewExpanded) R.string.ce_soft_collapse else R.string.ce_soft_expand),
                center = centerLabel(),
                rightTop = str(R.string.ce_soft_menu),
                rightBottom = str(R.string.ce_soft_cancel)
            )
        )
    }

    private fun centerLabel(): String {
        val row = rows().getOrNull(selected) ?: return str(R.string.ce_soft_edit)
        return when {
            row.isTextField -> str(R.string.ce_soft_edit)
            row == WeatherEditorRow.SOURCE || row == WeatherEditorRow.AREA ||
                row == WeatherEditorRow.SIZE || row == WeatherEditorRow.LAYOUT ||
                row == WeatherEditorRow.REFRESH -> str(R.string.gui_s_034)
            else -> str(R.string.ce_soft_ok)
        }
    }

    private fun rows(): List<WeatherEditorRow> = WeatherKeypadModel.rowsFor(source)

    // ---------------------------------------------------------------- list text

    private fun rowLabel(row: WeatherEditorRow): String = when (row) {
        WeatherEditorRow.SOURCE -> str(R.string.wx_source)
        WeatherEditorRow.AREA -> str(R.string.wx_area)
        WeatherEditorRow.CITY -> str(R.string.wx_location)
        WeatherEditorRow.SEARCH -> str(R.string.wx_find)
        WeatherEditorRow.GPS -> str(R.string.wx_gps)
        WeatherEditorRow.HOST -> str(R.string.wx_host)
        WeatherEditorRow.URL -> str(R.string.wx_url)
        WeatherEditorRow.HEADERS -> str(R.string.wx_headers)
        WeatherEditorRow.KEY -> str(R.string.wx_key)
        WeatherEditorRow.FIELD_TEMP, WeatherEditorRow.FIELD_DESC, WeatherEditorRow.FIELD_HIGH,
        WeatherEditorRow.FIELD_LOW, WeatherEditorRow.FIELD_HUMID, WeatherEditorRow.FIELD_PRECIP,
        WeatherEditorRow.FIELD_WIND ->
            mappings.getOrElse(row.mappingIndex) { "" }
        WeatherEditorRow.SIZE -> str(R.string.widget_studio_size)
        WeatherEditorRow.LAYOUT -> str(R.string.widget_layout)
        WeatherEditorRow.HIDE_ELEMENT -> str(R.string.we_hide_element)
        WeatherEditorRow.ADD_ELEMENT -> str(R.string.we_add_element)
        WeatherEditorRow.RESTORE_ELEMENTS -> str(R.string.we_restore_defaults)
        WeatherEditorRow.REFRESH -> str(R.string.wx_refresh)
        WeatherEditorRow.TEST -> str(R.string.wx_preview)
        WeatherEditorRow.CLEAR -> str(R.string.wx_clear)
        WeatherEditorRow.SAVE -> str(R.string.wx_save)
        WeatherEditorRow.CANCEL -> str(R.string.z_cancel)
    }

    private fun layoutLabel(mode: WidgetLayoutMode): String = str(when (mode) {
        WidgetLayoutMode.GRID -> R.string.widget_layout_grid
        WidgetLayoutMode.STACK -> R.string.widget_layout_stack
        WidgetLayoutMode.MINIMAL -> R.string.widget_layout_minimal
    })

    private fun headersSummary(): String =
        headersText.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("  ⏎  ")

    private fun rowValue(row: WeatherEditorRow): String = when (row) {
        WeatherEditorRow.SOURCE -> sources[source.ordinal] + "  ▾"
        WeatherEditorRow.AREA -> regionName.ifBlank { str(R.string.wx_choose_area) } + "  ▾"
        WeatherEditorRow.CITY -> cityText.ifBlank { "—" }
        WeatherEditorRow.SEARCH -> "›"
        WeatherEditorRow.GPS -> "›"
        WeatherEditorRow.HOST -> hostText.ifBlank { "—" }
        WeatherEditorRow.URL -> urlText.ifBlank { "https://…" }
        WeatherEditorRow.HEADERS -> headersSummary().ifBlank { "—" }
        WeatherEditorRow.KEY -> if (keyText.isEmpty()) "—" else "•".repeat(keyText.length.coerceIn(4, 16))
        WeatherEditorRow.FIELD_TEMP, WeatherEditorRow.FIELD_DESC, WeatherEditorRow.FIELD_HIGH,
        WeatherEditorRow.FIELD_LOW, WeatherEditorRow.FIELD_HUMID, WeatherEditorRow.FIELD_PRECIP,
        WeatherEditorRow.FIELD_WIND ->
            paths.getOrElse(row.mappingIndex) { "" }.ifBlank { "—" }
        WeatherEditorRow.SIZE -> "${activeSize.cols} × ${activeSize.rows}  ▾"
        WeatherEditorRow.LAYOUT -> layoutLabel(currentLayout()) + "  ▾"
        WeatherEditorRow.HIDE_ELEMENT, WeatherEditorRow.ADD_ELEMENT, WeatherEditorRow.RESTORE_ELEMENTS,
        WeatherEditorRow.TEST, WeatherEditorRow.CLEAR, WeatherEditorRow.SAVE, WeatherEditorRow.CANCEL -> "›"
        WeatherEditorRow.REFRESH -> frequencies.getOrElse(
            WeatherKeypadModel.intervalIndex(interval, Weather.intervals)
        ) { interval.toString() } + "  ▾"
    }

    private fun rowHint(row: WeatherEditorRow): String? = when (row) {
        WeatherEditorRow.SOURCE -> if (source == Source.OPEN) str(R.string.wx_open) else null
        WeatherEditorRow.CITY -> listOfNotNull(
            chosen?.let {
                String.format(Locale.US, "%s  ·  %.4f, %.4f", it.name, it.lat, it.lon)
            },
            str(R.string.wx_location_hint)
        ).joinToString("\n")
        WeatherEditorRow.SEARCH -> str(R.string.wx_info)
        WeatherEditorRow.GPS -> if (source == Source.JMA) {
            str(R.string.wx_jma_auto) + "\n" + str(R.string.garaho_wx_jma_attribution) + "\n" +
                str(R.string.garaho_wx_jma_verbatim)
        } else str(R.string.wx_gps_note)
        WeatherEditorRow.URL -> "{lat}  {lon}  {city}  {key}"
        WeatherEditorRow.KEY -> str(R.string.wx_secret)
        WeatherEditorRow.LAYOUT -> str(R.string.widget_layout_hint)
        else -> null
    }

    private fun hintFor(row: WeatherEditorRow): String {
        val parts = ArrayList<String>(2)
        if (errorRow == row && errorText.isNotEmpty()) parts.add(errorText)
        rowHint(row)?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        return parts.joinToString("\n")
    }

    private fun refreshList(scrollToSelected: Boolean = true) {
        val current = rows()
        if (rowViews.size != current.size) {
            rebuildList()
        }
        for (i in current.indices) {
            val row = current[i]
            val focused = i == selected
            DialogFocus.applyRow(
                rowViews[i], focused, focusPalette, focusCorner(16), density
            )
            rowLabels[i].text = rowLabel(row)
            rowValues[i].text = rowValue(row)
            val hint = hintFor(row)
            if (hint.isEmpty()) {
                rowHints[i].visibility = View.GONE
            } else {
                rowHints[i].visibility = View.VISIBLE
                rowHints[i].text = hint
            }
            val error = errorRow == row && errorText.isNotEmpty()
            rowLabels[i].setTextColor(ink)
            rowValues[i].setTextColor(if (focused) accent else uiTokens.secondaryInk)
            rowHints[i].setTextColor(
                when {
                    error -> accent
                    focused -> uiTokens.secondaryInk
                    else -> uiTokens.mutedInk
                }
            )
            rowLabels[i].typeface = if (focused) Typeface.create(FontManager.current, Typeface.BOLD) else FontManager.current
            rowValues[i].typeface = if (focused) Typeface.create(FontManager.current, Typeface.BOLD) else FontManager.current
            rowHints[i].typeface = if (error) Typeface.create(FontManager.current, Typeface.BOLD) else FontManager.current
        }
        if (scrollToSelected) scrollToSelectedRow()
    }

    private fun scrollToSelectedRow() {
        if (!::listScroll.isInitialized) return
        val current = rowViews.getOrNull(selected) ?: return
        listScroll.post { scrollIntoView(current) }
    }

    private fun scrollIntoView(view: View) {
        if (view.top < listScroll.scrollY) listScroll.smoothScrollTo(0, view.top)
        else if (view.bottom > listScroll.scrollY + listScroll.height) {
            listScroll.smoothScrollTo(0, view.bottom - listScroll.height)
        }
    }

    private fun scrollToResult() {
        val view = resultView ?: return
        listScroll.post { scrollIntoView(view) }
    }

    private fun onRowTapped(index: Int) {
        if (index !in rows().indices) return
        selected = index
        refreshHeader()
        refreshList()
        refreshSoftkeys()
        activateSelected()
    }

    // ---------------------------------------------------------------- navigation / activation

    private fun moveSelection(delta: Int) {
        val count = rows().size
        if (count == 0) return
        selected = WeatherKeypadModel.wrap(selected, delta, count)
        refreshHeader()
        refreshList()
        refreshSoftkeys()
    }

    private fun adjustSelection(delta: Int) {
        when (rows().getOrNull(selected) ?: return) {
            WeatherEditorRow.SOURCE -> chooseSource(WeatherKeypadModel.nextSource(source, delta))
            WeatherEditorRow.SIZE -> chooseSize(WeatherKeypadModel.nextSize(activeSize, delta))
            WeatherEditorRow.LAYOUT -> chooseLayout(WeatherKeypadModel.nextLayout(currentLayout(), delta))
            WeatherEditorRow.REFRESH -> chooseInterval(
                WeatherKeypadModel.nextInterval(interval, delta, Weather.intervals)
            )
            else -> Unit
        }
    }

    private fun activateSelected() {
        when (rows().getOrNull(selected) ?: return) {
            WeatherEditorRow.SOURCE -> openSourcePicker()
            WeatherEditorRow.AREA -> areas()
            WeatherEditorRow.CITY, WeatherEditorRow.HOST, WeatherEditorRow.URL,
            WeatherEditorRow.HEADERS, WeatherEditorRow.KEY -> editText(rows()[selected])
            WeatherEditorRow.SEARCH -> search()
            WeatherEditorRow.GPS -> locate()
            WeatherEditorRow.FIELD_TEMP, WeatherEditorRow.FIELD_DESC, WeatherEditorRow.FIELD_HIGH,
            WeatherEditorRow.FIELD_LOW, WeatherEditorRow.FIELD_HUMID, WeatherEditorRow.FIELD_PRECIP,
            WeatherEditorRow.FIELD_WIND -> editText(rows()[selected])
            WeatherEditorRow.SIZE -> openSizePicker()
            WeatherEditorRow.LAYOUT -> openLayoutPicker()
            WeatherEditorRow.HIDE_ELEMENT -> hideWeatherElement()
            WeatherEditorRow.ADD_ELEMENT -> addWeatherElement()
            WeatherEditorRow.RESTORE_ELEMENTS -> restoreWeatherElements()
            WeatherEditorRow.REFRESH -> openIntervalPicker()
            WeatherEditorRow.TEST -> test()
            WeatherEditorRow.CLEAR -> confirmClear()
            WeatherEditorRow.SAVE -> save()
            WeatherEditorRow.CANCEL -> cancelAndClose()
        }
    }

    private fun focusRow(row: WeatherEditorRow) {
        val index = rows().indexOf(row)
        if (index < 0) return
        selected = index
        refreshHeader()
        refreshList()
        refreshSoftkeys()
    }

    // ---------------------------------------------------------------- value changes

    private fun chooseSource(next: Source) {
        if (next == source) return
        // Japan may only use JMA. Do not switch providers: show a calm MD2 choice that
        // offers the one-step JMA switch (or an explicit "choose another location" exit).
        if (next != Source.JMA && JmaPolicy.isJapan(chosen ?: initial.place, region)) {
            promptJapanSource(next)
            return
        }
        action?.cancel()
        stopLocation()
        keys[source] = keyText
        source = next
        keyText = keys[next] ?: ""
        if (next != Source.JMA) {
            region = ""
            regionName = ""
        }
        result = ""
        errorRow = null
        errorText = ""
        selected = 0
        // One step: a Japan place already has coordinates, so resolve its official JMA area.
        if (next == Source.JMA && region.isBlank()) {
            JmaPolicy.areaFor(chosen ?: initial.place)?.let { area ->
                region = area.code
                regionName = area.label(initial.language)
            }
        }
        rebuildList()
        refreshAll()
        if (next == Source.JMA) {
            if (region.isBlank()) message(str(R.string.garaho_wx_jma_japan_only))
            else message(activity.getString(R.string.wx_located, regionName))
        }
    }

    /**
     * Calm, flat notice used when a non-JMA provider is selected for a Japan location.
     * No query is issued. "Switch to JMA" is the one-step action; "Choose another location"
     * is the explicit way to use another provider for a non-Japan place.
     */
    private fun promptJapanSource(next: Source) {
        if (next == Source.JMA) return
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        if (source != Source.JMA) {
            labels.add(str(R.string.garaho_wx_jma_switch))
            actions.add { switchToJma() }
        }
        labels.add(str(R.string.garaho_wx_jma_change_location))
        actions.add { switchToNonJmaLocation(next) }
        labels.add(str(R.string.z_cancel))
        showChoice(
            title = str(R.string.garaho_wx_jma_title),
            options = labels,
            initial = 0,
            message = str(R.string.garaho_wx_jma_blocked)
        ) { index -> actions.getOrNull(index)?.invoke() }
    }

    /** One-step switch to the official JMA forecast for the current Japan place. */
    private fun switchToJma() {
        val place = chosen ?: initial.place
        action?.cancel()
        stopLocation()
        keys[source] = keyText
        source = Source.JMA
        keyText = keys[Source.JMA] ?: ""
        if (region.isBlank()) {
            JmaPolicy.areaFor(place)?.let { area ->
                region = area.code
                regionName = area.label(initial.language)
            }
        }
        result = ""
        errorRow = null
        errorText = ""
        selected = 0
        rebuildList()
        refreshAll()
        if (region.isBlank()) message(str(R.string.garaho_wx_jma_japan_only))
        else message(activity.getString(R.string.wx_located, regionName))
    }

    /** Explicit exit from a Japan draft to another provider: area and place are cleared. */
    private fun switchToNonJmaLocation(next: Source) {
        action?.cancel()
        stopLocation()
        keys[source] = keyText
        source = next
        keyText = keys[next] ?: ""
        region = ""
        regionName = ""
        chosen = null
        cityText = ""
        result = ""
        errorRow = null
        errorText = ""
        selected = rows().indexOf(WeatherEditorRow.CITY).coerceAtLeast(0)
        rebuildList()
        refreshAll()
        message(str(R.string.wx_choose))
    }

    private fun chooseSize(size: WidgetSize) {
        if (activeSize == size) return
        activeSize = size
        layoutPreview.show(activeSize, currentLayout())
        refreshHeader()
        refreshList()
    }

    private fun chooseLayout(mode: WidgetLayoutMode) {
        if (currentLayout() == mode) return
        layoutPresets[activeSize] = mode
        layoutPreview.show(activeSize, mode)
        refreshList()
    }

    private fun chooseInterval(value: Int) {
        if (interval == value) return
        interval = value
        refreshList()
    }

    private fun togglePreview() {
        previewExpanded = !previewExpanded
        val params = previewHolder.layoutParams as? LinearLayout.LayoutParams ?: return
        params.weight = if (previewExpanded) PREVIEW_WEIGHT else 0f
        params.height = 0
        previewHolder.layoutParams = params
        previewHolder.visibility = if (previewExpanded) View.VISIBLE else View.GONE
        refreshList()
        refreshSoftkeys()
    }

    // ---------------------------------------------------------------- pickers

    private fun showChoice(
        title: String,
        options: List<String>,
        initial: Int = 0,
        message: String? = null,
        onPick: (Int) -> Unit
    ) {
        if (options.isEmpty()) return
        child?.dismiss()
        val chooser = WeatherChoiceDialog(
            style, keyConfig, title, options, initial, message, onPick
        )
        child = chooser
        chooser.show()
    }

    private fun openSourcePicker() {
        val all = Source.values()
        showChoice(str(R.string.wx_source), sources.toList(), source.ordinal) { index ->
            all.getOrNull(index)?.let { chooseSource(it) }
        }
    }

    private fun openSizePicker() {
        val all = WidgetSize.values()
        showChoice(
            str(R.string.widget_studio_size),
            all.map { "${it.cols} × ${it.rows}" },
            activeSize.ordinal
        ) { index -> all.getOrNull(index)?.let { chooseSize(it) } }
    }

    private fun openLayoutPicker() {
        val all = WidgetLayoutMode.values()
        showChoice(
            str(R.string.widget_layout),
            all.map { layoutLabel(it) },
            all.indexOf(currentLayout()).coerceAtLeast(0)
        ) { index -> all.getOrNull(index)?.let { chooseLayout(it) } }
    }

    private fun openIntervalPicker() {
        val all = Weather.intervals
        showChoice(
            str(R.string.wx_refresh),
            frequencies.toList(),
            WeatherKeypadModel.intervalIndex(interval, all)
        ) { index -> all.getOrNull(index)?.let { chooseInterval(it) } }
    }

    private fun openMenu() {
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        labels.add(str(R.string.wx_save))
        actions.add { save() }
        labels.add(str(R.string.wx_preview))
        actions.add { test() }
        labels.add(str(if (previewExpanded) R.string.ce_soft_collapse else R.string.ce_soft_expand))
        actions.add { togglePreview() }
        if (source == Source.JMA) {
            labels.add(str(R.string.wx_choose_area))
            actions.add { areas() }
        } else {
            labels.add(str(R.string.wx_find))
            actions.add {
                focusRow(WeatherEditorRow.SEARCH)
                search()
            }
            labels.add(str(R.string.wx_location))
            actions.add {
                focusRow(WeatherEditorRow.CITY)
                editText(WeatherEditorRow.CITY)
            }
        }
        labels.add(str(R.string.wx_gps))
        actions.add { locate() }
        labels.add(str(R.string.we_restore_defaults))
        actions.add { restoreWeatherElements() }
        labels.add(str(R.string.wx_clear))
        actions.add { confirmClear() }
        labels.add(str(R.string.z_cancel))
        actions.add { cancelAndClose() }
        showChoice(str(R.string.ce_soft_menu), labels, 0) { index ->
            actions.getOrNull(index)?.invoke()
        }
    }

    private fun confirmClear() {
        showChoice(
            title = str(R.string.wx_clear),
            options = listOf(str(R.string.z_cancel), str(R.string.gui_s_023)),
            initial = 0,
            message = str(R.string.wx_clear_confirm)
        ) { index ->
            if (index == 1) {
                onClear()
                close()
            }
        }
    }

    // ---------------------------------------------------------------- text subpage

    private fun editText(row: WeatherEditorRow) {
        val title: String
        val hint: String?
        val value: String
        when (row) {
            WeatherEditorRow.CITY -> {
                title = str(R.string.wx_location)
                hint = str(R.string.wx_location_hint)
                value = cityText
            }
            WeatherEditorRow.HOST -> {
                title = str(R.string.wx_host)
                hint = null
                value = hostText
            }
            WeatherEditorRow.URL -> {
                title = str(R.string.wx_url)
                hint = "{lat}  {lon}  {city}  {key}"
                value = urlText
            }
            WeatherEditorRow.HEADERS -> {
                title = str(R.string.wx_headers)
                hint = null
                value = headersText
            }
            WeatherEditorRow.KEY -> {
                title = str(R.string.wx_key)
                hint = str(R.string.wx_secret)
                value = keyText
            }
            else -> {
                if (!row.isMappingField) return
                title = mappings.getOrElse(row.mappingIndex) { "" }
                hint = if (row == WeatherEditorRow.FIELD_TEMP) str(R.string.wx_mapping) else null
                value = paths.getOrElse(row.mappingIndex) { "" }
            }
        }
        child?.dismiss()
        val textDialog = WeatherTextDialog(
            style = style,
            keyConfig = keyConfig,
            title = title,
            hint = hint,
            initial = value,
            multiLine = row == WeatherEditorRow.HEADERS,
            password = row == WeatherEditorRow.KEY,
            maxLength = if (row == WeatherEditorRow.HEADERS) 4096 else 2048,
            onApply = { applied -> applyText(row, applied) }
        )
        child = textDialog
        textDialog.show()
    }

    private fun applyText(row: WeatherEditorRow, value: String) {
        when (row) {
            WeatherEditorRow.CITY -> cityText = value
            WeatherEditorRow.HOST -> hostText = value
            WeatherEditorRow.URL -> urlText = value
            WeatherEditorRow.HEADERS -> headersText = value
            WeatherEditorRow.KEY -> {
                keyText = value
                keys[source] = value
            }
            else -> if (row.isMappingField) {
                val index = row.mappingIndex
                if (index in paths.indices) paths[index] = value
            }
        }
        if (errorRow == row) {
            errorRow = null
            errorText = ""
        }
        refreshList()
    }

    // ---------------------------------------------------------------- elements

    private fun weatherPartName(part: String): String = str(when (part) {
        "icon" -> R.string.widget_parts_icon
        "value" -> R.string.widget_fonts_wx_value
        "city" -> R.string.widget_fonts_wx_city
        "status" -> R.string.widget_fonts_wx_status
        "details" -> R.string.widget_fonts_wx_details
        "forecast" -> R.string.widget_parts_forecast
        else -> R.string.widget_parts_title
    })

    /**
     * Element visibility applies immediately (it is shared with the tile and the layout editor);
     * provider fields and layout presets remain a Save/Cancel draft.
     */
    private fun afterWeatherElementsChanged() {
        layoutPreview.invalidate()
        (activity as? zes.grh.ui.launcher.Home)?.changed()
    }

    private fun hideWeatherElement() {
        val oneByOne = WidgetElements.weatherOneByOne(prefs)
        val visible = WidgetElements.visibleParts(prefs, "weather", oneByOne)
        if (visible.size <= 1) {
            toast(R.string.we_toast_last_visible)
            return
        }
        showChoice(str(R.string.we_hide_element), visible.map { weatherPartName(it) }) { which ->
            val part = visible.getOrNull(which) ?: return@showChoice
            if (WidgetElements.setVisible(prefs, "weather", part, false, oneByOne)) {
                afterWeatherElementsChanged()
                toast(R.string.we_toast_element_hidden)
            } else {
                toast(R.string.we_toast_last_visible)
            }
        }
    }

    private fun addWeatherElement() {
        val oneByOne = WidgetElements.weatherOneByOne(prefs)
        val hidden = WidgetElements.hiddenParts(prefs, "weather", oneByOne)
        if (hidden.isEmpty()) {
            toast(R.string.we_elements_all_present)
            return
        }
        showChoice(str(R.string.we_add_element), hidden.map { weatherPartName(it) }) { which ->
            val part = hidden.getOrNull(which) ?: return@showChoice
            if (WidgetElements.setVisible(prefs, "weather", part, true, oneByOne)) {
                afterWeatherElementsChanged()
                toast(R.string.we_toast_element_restored)
            }
        }
    }

    private fun restoreWeatherElements() {
        val oneByOne = WidgetElements.weatherOneByOne(prefs)
        val changed = WidgetElements.restoreDefaults(prefs, "weather", oneByOne)
        afterWeatherElementsChanged()
        toast(if (changed) R.string.we_toast_defaults_restored else R.string.we_toast_defaults_unchanged)
    }

    // ---------------------------------------------------------------- result / errors

    private fun toast(msg: Int) = Toast.makeText(activity, str(msg), Toast.LENGTH_SHORT).show()

    private fun message(value: String) {
        val changed = result != value
        result = value
        if (changed) {
            rebuildList()
            refreshList(scrollToSelected = false)
        }
        scrollToResult()
    }

    private fun fail(row: WeatherEditorRow, messageRes: Int) {
        errorRow = row
        errorText = str(messageRes)
        focusRow(row)
    }

    private fun <T> runTask(fetch: () -> T, previewing: Boolean = false, show: (T) -> Unit) {
        action?.cancel()
        stopLocation()
        if (previewing) message(str(R.string.wx_now)) else toast(R.string.wx_now)
        action = scope.launch {
            try {
                val data = withContext(Dispatchers.IO) { fetch() }
                show(data)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (exception: Exception) {
                val why = if (exception is IOException) R.string.wx_fail else R.string.wx_bad
                if (previewing) {
                    message(str(why) + if (exception is HttpStatus) "  HTTP " + exception.code else "")
                } else toast(why)
            }
        }
    }

    // ---------------------------------------------------------------- source actions

    private fun areas() {
        runTask({ client.regions(initial.language) }) { places ->
            if (places.isEmpty()) return@runTask
            val current = places.indexOfFirst { it.first == region }
            showChoice(
                str(R.string.wx_choose_area),
                places.map { it.second + "  ·  " + it.first },
                current.coerceAtLeast(0),
                message = str(R.string.garaho_wx_jma_attribution)
            ) { index ->
                val picked = places.getOrNull(index) ?: return@showChoice
                region = picked.first
                regionName = picked.second + "  ·  " + region
                result = ""
                errorRow = null
                errorText = ""
                rebuildList()
                refreshHeader()
                refreshList()
                refreshSoftkeys()
                layoutPreview.invalidate()
            }
        }
    }

    private fun pickPlace(place: Place) {
        chosen = place
        cityText = place.name
        result = ""
        errorRow = null
        errorText = ""
        rebuildList()
        refreshHeader()
        refreshList()
        refreshSoftkeys()
        // A Japan city or coordinate is JMA-only: surface the calm switch notice now.
        if (source != Source.JMA && JmaPolicy.isJapanPlace(place)) promptJapanSource(source)
    }

    private fun search() {
        WeatherKeypadModel.manualPlace(cityText)?.let { place ->
            pickPlace(place)
            return
        }
        val text = cityText.trim()
        if (text.isEmpty()) {
            fail(WeatherEditorRow.CITY, R.string.wx_choose)
            return
        }
        runTask({ client.cities(text, initial.language) }) { places ->
            if (places.isEmpty()) toast(R.string.wx_missing)
            else showChoice(str(R.string.wx_choose), places.map { it.label }) { index ->
                places.getOrNull(index)?.let { pickPlace(it) }
            }
        }
    }

    private fun draftInput(): WeatherDraftInput = WeatherDraftInput(
        source = source,
        name = cityText.trim(),
        chosen = chosen,
        region = region,
        language = initial.language,
        key = keyText.trim(),
        host = hostText.trim(),
        url = urlText.trim(),
        headers = headersText.trim(),
        paths = paths.map { it.trim() },
        fallbackPlace = initial.place,
        fallbackTitle = str(R.string.wx_title)
    )

    private fun draft(): Query? = when (val outcome = WeatherKeypadModel.validate(draftInput())) {
        is WeatherDraftResult.Ready -> outcome.query.takeIf { jmaAllowed(it) }
        is WeatherDraftResult.Invalid -> {
            fail(outcome.row, R.string.wx_bad)
            null
        }
        WeatherDraftResult.NeedAreas -> {
            focusRow(WeatherEditorRow.AREA)
            areas()
            null
        }
        WeatherDraftResult.NeedSearch -> {
            focusRow(WeatherEditorRow.CITY)
            search()
            null
        }
    }

    /** Last line of defence in the editor: never proceed with a non-JMA Japan query. */
    private fun jmaAllowed(query: Query): Boolean {
        return when (JmaPolicy.route(query)) {
            JmaPolicy.Route.ALLOWED -> true
            JmaPolicy.Route.NON_JMA_IN_JAPAN -> {
                promptJapanSource(query.source)
                false
            }
            JmaPolicy.Route.JMA_JAPAN_ONLY -> {
                message(str(R.string.garaho_wx_jma_japan_only))
                false
            }
            JmaPolicy.Route.JMA_AREA_REQUIRED -> {
                focusRow(WeatherEditorRow.AREA)
                areas()
                false
            }
        }
    }

    private fun test() {
        val query = draft() ?: return
        // Test/retry is an explicit user action: it bypasses the polite cooldown gate once.
        runTask({ client.fetch(query, manual = true) }, previewing = true) { report ->
            preview = query to report
            layoutPreview.showReport(report)
            val summary = WeatherKeypadModel.reportSummary(
                report,
                conditions.toList(),
                str(R.string.wx_forecast_only),
                str(R.string.wx_feels),
                str(R.string.wx_humid)
            )
            message(
                if (query.source == Source.JMA) {
                    summary + "\n" + str(R.string.garaho_wx_jma_attribution) + "\n" +
                        str(R.string.garaho_wx_jma_verbatim)
                } else summary
            )
        }
    }

    private fun save() {
        val request = draft() ?: return
        (activity as? zes.grh.ui.launcher.Home)?.let {
            zes.grh.ui.settings.SettingsHistory.recordCurrent(it)
        }
        onSave(request, interval, preview?.takeIf { it.first == request }?.second, layoutPresets.toMap())
        dialog.dismiss()
    }

    // ---------------------------------------------------------------- location

    private val manager get() = activity.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private fun allowed(permission: String) =
        ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED

    fun stopLocation() {
        awaitingPermission = false
        locationTimeout?.cancel()
        locationTimeout = null
        locationListener?.let { listener -> runCatching { manager?.removeUpdates(listener) } }
        locationListener = null
    }

    fun onPermissionResult() {
        if (!awaitingPermission) return
        awaitingPermission = false
        if (allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) locate()
        else toast(R.string.wx_gps_fail)
    }

    /** Locality + admin area as a readable place name; empty when the address has none. */
    private fun placeName(address: Address): String {
        val locality = address.locality?.trim().orEmpty()
        val admin = address.adminArea?.trim().orEmpty()
        val sub = address.subAdminArea?.trim().orEmpty()
        return when {
            locality.isNotEmpty() && admin.isNotEmpty() && !locality.equals(admin, ignoreCase = true) ->
                "$locality, $admin"
            locality.isNotEmpty() -> locality
            sub.isNotEmpty() -> sub
            admin.isNotEmpty() -> admin
            else -> ""
        }
    }

    /** Platform Geocoder lazily, on IO. Any missing service or failure falls back to coordinates. */
    @Suppress("DEPRECATION")
    private fun reverse(lat: Double, lon: Double): Address? {
        if (!Geocoder.isPresent()) return null
        val tag = when (initial.language) {
            "zh" -> "zh-CN"
            "ja" -> "ja"
            "ko" -> "ko"
            else -> "en"
        }
        return runCatching {
            Geocoder(activity, Locale.forLanguageTag(tag)).getFromLocation(lat, lon, 1)?.firstOrNull()
        }.getOrNull()
    }

    /**
     * Turns a fresh location fix into the draft selection: a resolved locality for the weather
     * providers, or the nearest JMA forecast office (code + name). Nothing is persisted until
     * Save; Cancel keeps the previous draft untouched.
     */
    private fun resolveLocation(lat: Double, lon: Double) {
        action?.cancel()
        val target = source
        message(str(R.string.wx_resolving))
        action = scope.launch {
            val address = withContext(Dispatchers.IO) { reverse(lat, lon) }
            if (target == Source.JMA) {
                val office = JmaAreas.resolve(lat, lon, address?.let {
                    JmaAreas.Reverse(it.adminArea, it.subAdminArea, it.locality, it.countryCode)
                })
                if (office == null) {
                    message(str(R.string.garaho_wx_jma_japan_only))
                } else {
                    // Keep the draft's place too, so switching provider later starts from
                    // the resolved area name and the device coordinates.
                    val areaPlace = Place(if (initial.language == "en") office.enName else office.name,
                        lat, lon, "", country = "JP")
                    region = office.code
                    regionName = office.label(initial.language)
                    pickPlace(areaPlace)
                    message(activity.getString(R.string.wx_located, regionName))
                }
            } else {
                val name = address?.let { placeName(it) }.orEmpty()
                if (name.isNotBlank()) {
                    pickPlace(Place(name, lat, lon, "", country = address?.countryCode.orEmpty()))
                    message(activity.getString(R.string.wx_located, name))
                } else {
                    pickPlace(Place(str(R.string.wx_here), lat, lon, "",
                        country = address?.countryCode.orEmpty()))
                    message(str(R.string.wx_reverse_fallback))
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun locate() {
        action?.cancel()
        stopLocation()
        if (!allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            awaitingPermission = true
            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 503)
            return
        }
        val service = manager ?: return toast(R.string.wx_gps_fail)
        val candidates = linkedSetOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        val providers = candidates.filter { provider ->
            try {
                service.isProviderEnabled(provider)
            } catch (_: SecurityException) {
                false
            } catch (_: Throwable) {
                false
            }
        }
        if (providers.isEmpty()) return toast(R.string.wx_gps_fail)
        val recent = providers.mapNotNull { provider ->
            try {
                service.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: Throwable) {
                null
            }
        }.maxByOrNull { it.time }
        fun use(loc: Location) {
            stopLocation()
            resolveLocation(loc.latitude, loc.longitude)
        }
        if (recent != null && System.currentTimeMillis() - recent.time in 0..300_000L) return use(recent)
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (this == locationListener) use(location)
            }
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
            @Deprecated("Legacy location provider callback")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        locationListener = listener
        val requested = providers.any { provider ->
            try {
                service.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                true
            } catch (_: SecurityException) {
                false
            } catch (_: Throwable) {
                false
            }
        }
        if (!requested) {
            stopLocation()
            return toast(R.string.wx_gps_fail)
        }
        toast(R.string.wx_now)
        locationTimeout = scope.launch {
            delay(20_000)
            stopLocation()
            toast(R.string.wx_gps_fail)
        }
    }

    private companion object {
        const val PREVIEW_WEIGHT = 0.55f
    }
}
