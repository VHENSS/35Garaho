package zes.grh.core.theme

import android.app.Activity
import android.content.ComponentName
import android.content.SharedPreferences
import android.view.View
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zes.grh.R
import zes.grh.core.icon.IconPack
import zes.grh.core.icon.IconStore
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.garaho.ContextMenuDialog
import zes.grh.garaho.OptionPickerPopup
import zes.grh.garaho.SettingsModel
import zes.grh.garaho.SettingsText
import zes.grh.ui.launcher.Home
import zes.grh.ui.launcher.RectTileSpec
import zes.grh.ui.settings.IconSizePreview
import zes.grh.ui.settings.Reset

/**
 * Full-screen, 100% physical-keypad Icons & labels editor.
 *
 * Replaces the touch [VisualEditor] icons sheet.  The live [IconSizePreview] stays pinned
 * above the list; the list keeps every original `visual.*` icon key: label visibility,
 * icon/label size, the four rectangular tile-layout editors (keypad numeric replacement
 * for the old touch drag editor), app-icon shadow (intensity/offset/softness/angle), icon
 * pack, uniform shape + custom corners + foreground zoom + legacy tint, icon & label
 * reset, and the icon cache clear/rebuild actions.
 *
 * The same class also hosts the keypad-first app-icon editor reached from the app context
 * menu ([editIcon]) and the settings/drawer glyph editor ([editGlyph]):
 *  - "Choose from an icon pack" → pack list → full-screen 3×4 thumbnail grid → replace icon;
 *  - "Import PNG, JPG or ICO" → the existing SAF picker (request 612) and [VisualEditor.result];
 *  - "Restore default icon" → keypad confirmation, then the existing custom icon is removed.
 */
internal class KeypadIconEditor(
    activity: Activity,
    prefs: SharedPreferences,
    private val visuals: Visuals,
    private val icons: IconStore,
    private val editor: VisualEditor,
    private val scope: CoroutineScope,
    surfaceColor: Int,
    inkColor: Int,
    accentColor: Int
) : KeypadVisualEditorScreen(activity, KeyConfig(prefs), prefs, surfaceColor, inkColor, accentColor) {

    private var preview: IconSizePreview? = null
    private var packLoading = false

    // ---- preference helpers -----------------------------------------------------------

    private fun numValue(spec: VisualKeypadModel.Num): Int =
        prefs.getInt(spec.prefKey, spec.default).coerceIn(spec.min, spec.max)

    private fun writeNum(spec: VisualKeypadModel.Num, value: Int) {
        editor.applyVisual(spec.key, value)
    }

    private fun onOff(value: Boolean): String =
        activity.getString(if (value) R.string.ce_on else R.string.ce_off)

    private fun toggle(key: String, default: Boolean) {
        editor.applyVisual(key, !prefs.getBoolean("visual.$key", default))
        refresh()
    }

    // ---- shared row factories ---------------------------------------------------------

    private fun row(
        id: String,
        title: String,
        value: String = "",
        detail: String = "",
        swatch: Int? = null,
        chevron: Boolean = false,
        sliderFraction: Float? = null,
        onStep: ((Int, Int) -> Unit)? = null,
        onOk: (() -> Unit)? = null
    ) = KeypadVisualRowList.Row(
        id, title, value, detail, swatch = swatch, chevron = chevron,
        sliderFraction = sliderFraction, onStep = onStep, onOk = onOk
    )

    private fun section(title: String) = KeypadVisualRowList.Row("section:$title", title, section = true)

    private fun numRow(titleRes: Int, spec: VisualKeypadModel.Num): KeypadVisualRowList.Row {
        val current = numValue(spec)
        val fraction = ((current - spec.min).toFloat() / (spec.max - spec.min).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        return row(
            id = "num:${spec.key}",
            title = activity.getString(titleRes),
            value = spec.format(current),
            sliderFraction = fraction,
            onStep = { direction, repeatCount ->
                val before = numValue(spec)
                val next = spec.repeatStep(before, direction, repeatCount)
                if (next != before) {
                    writeNum(spec, next)
                    refresh()
                }
            },
            onOk = {
                KeypadVisualNumberDialog(
                    activity = activity,
                    keyConfig = keyConfig,
                    prefs = prefs,
                    style = style,
                    title = activity.getString(titleRes),
                    initial = numValue(spec),
                    min = spec.min,
                    max = spec.max,
                    unit = spec.unit,
                    step = spec.step
                ) { value ->
                    writeNum(spec, value)
                    refresh()
                }.show()
            }
        )
    }

    private fun choiceRow(
        id: String,
        title: String,
        labels: List<String>,
        initial: Int,
        detail: String = "",
        onPick: (Int) -> Unit
    ): KeypadVisualRowList.Row {
        val count = labels.size
        val safeInitial = initial.coerceIn(0, (count - 1).coerceAtLeast(0))
        return row(
            id = id,
            title = title,
            value = labels.getOrElse(safeInitial) { "" },
            detail = detail,
            chevron = true,
            onStep = { direction, _ ->
                if (count > 1) onPick(VisualKeypadModel.moveSelection(safeInitial, direction, count))
            },
            onOk = { openChoice(title, labels, safeInitial, onPick) }
        )
    }

    private fun openChoice(title: String, labels: List<String>, initial: Int, onPick: (Int) -> Unit) {
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = title,
            options = labels,
            initialIndex = initial,
            surfaceColor = surface,
            inkColor = ink,
            accentColor = accent,
            onDismiss = {
                dialog.keyController.barrier()
                refresh()
            }
        ) { index ->
            onPick(index)
            refresh()
        }.show()
    }

    private fun confirmReset(onConfirm: () -> Unit) {
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = activity.getString(R.string.reset_question),
            options = listOf(
                activity.getString(R.string.z_cancel),
                activity.getString(R.string.reset_default)
            ),
            initialIndex = 0,
            surfaceColor = surface,
            inkColor = ink,
            accentColor = accent,
            onDismiss = {
                dialog.keyController.barrier()
                refresh()
            }
        ) { index ->
            if (index == 1) onConfirm()
            refresh()
        }.show()
    }

    private fun resetGroup(group: Reset.Group) {
        val edit = prefs.edit()
        for (key in prefs.all.keys) if (Reset.matches(group, key)) edit.remove(key)
        edit.apply()
        val host = activity as? Home
        visuals.reload()
        host?.prepare()
        host?.changed()
        dialog.refreshWindowCorners()
        refresh()
    }

    private fun clearIconCache(rebuild: Boolean) {
        val host = activity as? Home
        visuals.clearIcons()
        if (rebuild) {
            host?.let { visuals.prewarmIcons(it.model.installed.values.map { app -> app.component }) }
        }
        host?.refresh()
        host?.board?.invalidate()
        refresh()
    }

    private fun tileLayoutTitle(key: String): Int = when (key) {
        "2x1" -> R.string.tile_layout_2x1
        "4x2" -> R.string.tile_layout_4x2
        "1x2" -> R.string.tile_layout_1x2
        else -> R.string.tile_layout_2x4
    }

    private fun iconShapeLabels(): List<String> =
        SettingsModel.ICON_SHAPE_LABEL_KEYS.map { SettingsText.get(activity, it) }

    // ---- main page --------------------------------------------------------------------

    override fun pageTitle(): String = activity.getString(R.string.v_icons)

    override fun pageSoftkeys(): SoftkeyLabels = SoftkeyLabels(
        leftTop = activity.getString(R.string.gui_s_030),
        center = activity.getString(R.string.garaho_font_editor_key_select),
        rightBottom = activity.getString(R.string.garaho_font_editor_key_back)
    )

    override fun buildAboveList(): View? {
        val view = IconSizePreview(activity, prefs, visuals)
        view.applyBackdropTokens(style.ink, style.dark, style.followHome)
        preview = view
        return view
    }

    override fun onAfterRefresh() {
        preview?.refresh()
    }

    override fun pageRows(): List<KeypadVisualRowList.Row> {
        val out = ArrayList<KeypadVisualRowList.Row>()
        val labelsVisible = prefs.getBoolean("visual.labels", true)

        // Labels and sizes -----------------------------------------------------
        out += row(
            id = "labels",
            title = activity.getString(R.string.v_hide),
            value = onOff(!labelsVisible),
            onStep = { _, _ -> toggle("labels", true) },
            onOk = { toggle("labels", true) }
        )
        out += numRow(R.string.v_size, VisualKeypadModel.Num.ICON_SCALE)
        if (VisualKeypadModel.labelSizeVisible(labelsVisible)) {
            out += numRow(R.string.v_label, VisualKeypadModel.Num.ICON_LABEL_SP)
        }

        // Rectangular tile layouts (keypad replacement for the drag editor) ----
        out += section(activity.getString(R.string.tile_layout_editor))
        for (key in VisualKeypadModel.tileLayoutKeys) {
            out += row(
                id = "layout:$key",
                title = activity.getString(tileLayoutTitle(key)),
                chevron = true,
                onOk = { KeypadTileLayoutEditor(activity, prefs, key, surface, ink, accent).show() }
            )
        }

        // App icon shadow ------------------------------------------------------
        out += section(activity.getString(R.string.v_icon_shadow))
        val iconShadow = prefs.getBoolean("visual.iconShadow", false)
        out += row(
            id = "iconShadow",
            title = activity.getString(R.string.v_icon_shadow),
            value = onOff(iconShadow),
            onStep = { _, _ -> toggle("iconShadow", false) },
            onOk = { toggle("iconShadow", false) }
        )
        if (iconShadow) {
            out += numRow(R.string.neo_shadow, VisualKeypadModel.Num.ICON_SHADOW_INTENSITY)
            out += numRow(R.string.v_depth, VisualKeypadModel.Num.ICON_SHADOW_OFFSET)
            out += numRow(R.string.v_soft, VisualKeypadModel.Num.ICON_SHADOW_SOFT)
            out += numRow(R.string.v_angle, VisualKeypadModel.Num.ICON_SHADOW_ANGLE)
        }

        // Icon pack ------------------------------------------------------------
        out += section(activity.getString(R.string.v_pack))
        val pack = prefs.getString("visual.pack", "").orEmpty()
        out += row(
            id = "pack",
            title = activity.getString(R.string.v_pack),
            value = if (pack.isEmpty()) activity.getString(R.string.v_system) else pack.substringAfterLast('.'),
            chevron = true,
            onOk = { pickPackForSettings() }
        )

        // Uniform icon shape ---------------------------------------------------
        val uniform = prefs.getBoolean("visual.uniform", false)
        out += row(
            id = "uniform",
            title = activity.getString(R.string.v_uniform),
            value = onOff(uniform),
            onStep = { _, _ -> toggle("uniform", false) },
            onOk = { toggle("uniform", false) }
        )
        if (uniform) {
            val shape = SettingsModel.iconShape(prefs)
            out += choiceRow(
                id = "shape",
                title = activity.getString(R.string.v_shape),
                labels = iconShapeLabels(),
                initial = shape
            ) { index ->
                editor.applyVisual("shape", index)
                refresh()
            }
            if (VisualKeypadModel.iconCornerVisible(uniform, shape)) {
                out += numRow(R.string.v_radius, VisualKeypadModel.Num.ICON_CORNER)
            }
            out += numRow(R.string.v_zoom, VisualKeypadModel.Num.ICON_ZOOM)
            out += row(
                id = "tint",
                title = activity.getString(R.string.v_tint),
                value = onOff(prefs.getBoolean("visual.tint", false)),
                onStep = { _, _ -> toggle("tint", false) },
                onOk = { toggle("tint", false) }
            )
        }

        // Reset + icon cache ---------------------------------------------------
        out += row(
            id = "resetIcons",
            title = activity.getString(R.string.reset_default),
            chevron = true,
            onOk = { confirmReset { resetGroup(Reset.Group.ICONS) } }
        )
        out += row(
            id = "cacheClear",
            title = activity.getString(R.string.settings_v2_icon_cache_clear),
            chevron = true,
            onOk = { clearIconCache(false) }
        )
        out += row(
            id = "cacheRebuild",
            title = activity.getString(R.string.settings_v2_icon_cache_rebuild),
            chevron = true,
            onOk = { clearIconCache(true) }
        )
        return out
    }

    override fun handleSoftkey(key: GarahoKey): Boolean = when (key) {
        GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_RIGHT_BOTTOM -> {
            dismiss()
            true
        }
        GarahoKey.SOFT_LEFT_TOP -> {
            confirmReset { resetGroup(Reset.Group.ICONS) }
            true
        }
        GarahoKey.SOFT_RIGHT_TOP -> true
        else -> false
    }

    // ---- icon pack picker (settings) --------------------------------------------------

    private fun pickPackForSettings() {
        if (packLoading) return
        packLoading = true
        Toast.makeText(activity, R.string.v_loading, Toast.LENGTH_SHORT).show()
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching { IconPack.discover(activity) }.getOrDefault(emptyList())
            }
            packLoading = false
            if (!isShowing()) return@launch
            val labels = listOf(activity.getString(R.string.v_system)) + found.map { it.second }
            val current = prefs.getString("visual.pack", "").orEmpty()
            val initial = (found.indexOfFirst { it.first == current } + 1).coerceAtLeast(0)
            OptionPickerPopup(
                activity = activity,
                keyConfig = keyConfig,
                prefs = prefs,
                title = activity.getString(R.string.v_pack),
                options = labels,
                initialIndex = initial,
                surfaceColor = surface,
                inkColor = ink,
                accentColor = accent,
                onDismiss = {
                    dialog.keyController.barrier()
                    refresh()
                }
            ) { index ->
                val pkg = if (index == 0) "" else found.getOrNull(index - 1)?.first.orEmpty()
                editor.applyVisual("pack", pkg)
                refresh()
            }.show()
        }
    }

    // ---- app icon / glyph icon edit ---------------------------------------------------

    /** Keypad replacement for the old app-menu → `VisualEditor.editIcon(component)` sheet. */
    fun editIcon(component: ComponentName) {
        showIconMenu(component, glyphId = null)
    }

    /** Keypad replacement for the settings/drawer glyph editor. */
    fun editGlyph(id: String) {
        showIconMenu(icons.glyphComponent(id), glyphId = id)
    }

    private fun showIconMenu(component: ComponentName, glyphId: String?) {
        ContextMenuDialog(
            activity = activity,
            keyConfig = keyConfig,
            title = activity.getString(R.string.v_choose),
            icon = null,
            surfaceColor = surface,
            inkColor = ink,
            accentColor = accent
        )
            .add(activity.getString(R.string.v_from_pack)) { pickPackForIcon(component) }
            .add(activity.getString(R.string.v_import)) {
                if (glyphId != null) editor.beginGlyphImport(glyphId) else editor.beginIconImport(component)
            }
            .add(
                activity.getString(R.string.v_reset),
                destructive = true,
                confirmPrompt = activity.getString(R.string.reset_question)
            ) {
                editor.writeAsset { icons.reset(component) }
            }
            .show()
    }

    private fun pickPackForIcon(component: ComponentName) {
        if (packLoading) return
        packLoading = true
        Toast.makeText(activity, R.string.v_loading, Toast.LENGTH_SHORT).show()
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching { IconPack.discover(activity) }.getOrDefault(emptyList())
            }
            packLoading = false
            if (found.isEmpty()) {
                Toast.makeText(activity, R.string.v_no_pack, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val labels = found.map { it.second }
            val current = prefs.getString("visual.pack", "").orEmpty()
            val initial = found.indexOfFirst { it.first == current }.let { if (it < 0) 0 else it }
            OptionPickerPopup(
                activity = activity,
                keyConfig = keyConfig,
                prefs = prefs,
                title = activity.getString(R.string.v_pack),
                options = labels,
                initialIndex = initial,
                surfaceColor = surface,
                inkColor = ink,
                accentColor = accent
            ) { index ->
                val chosen = found.getOrElse(index) { found.first() }
                KeypadIconGridPicker(
                    activity = activity,
                    keyConfig = keyConfig,
                    prefs = prefs,
                    scope = scope,
                    packPackage = chosen.first,
                    packLabel = chosen.second,
                    surfaceColor = surface,
                    inkColor = ink,
                    accentColor = accent,
                    onPick = { pack, name ->
                        editor.writeAsset { icons.set(component, requireNotNull(pack.drawable(name))) }
                    }
                ).show()
            }.show()
        }
    }
}

/**
 * Keypad numeric editor for one rectangular tile layout (`tile.layout.<2x1|4x2|1x2|2x4>`).
 *
 * The old [zes.grh.ui.settings.AppTileEditor] was a touch drag canvas (Spinner +
 * SeekBar + drag).  This replacement edits the same `RectTileSpec` JSON live with a
 * keypad list: show/hide icon & label, icon size/opacity, label size/opacity, maximum
 * lines, direction, alignment, weight, plus "restore defaults" for this layout.  The top
 * softkeys switch to the previous/next layout without closing.  Fine positions, label
 * width/leading remain stored untouched in the same JSON.
 */
internal class KeypadTileLayoutEditor(
    activity: Activity,
    prefs: SharedPreferences,
    private var sizeKey: String,
    surfaceColor: Int,
    inkColor: Int,
    accentColor: Int
) : KeypadVisualEditorScreen(activity, KeyConfig(prefs), prefs, surfaceColor, inkColor, accentColor) {

    private var tile: RectTileSpec = RectTileSpec.load(prefs, sizeKey)

    private fun onOff(value: Boolean): String =
        activity.getString(if (value) R.string.ce_on else R.string.ce_off)

    private fun labelFor(key: String): Int = when (key) {
        "2x1" -> R.string.tile_layout_2x1
        "4x2" -> R.string.tile_layout_4x2
        "1x2" -> R.string.tile_layout_1x2
        else -> R.string.tile_layout_2x4
    }

    override fun pageTitle(): String =
        activity.getString(R.string.tile_layout_editor) + " · " + activity.getString(labelFor(sizeKey))

    override fun pageSoftkeys(): SoftkeyLabels = SoftkeyLabels(
        leftTop = activity.getString(R.string.garaho_font_editor_key_prev),
        center = activity.getString(R.string.garaho_font_editor_key_select),
        rightTop = activity.getString(R.string.garaho_font_editor_key_next),
        rightBottom = activity.getString(R.string.garaho_font_editor_key_back)
    )

    private fun intOf(field: VisualKeypadModel.TileNum): Int = when (field) {
        VisualKeypadModel.TileNum.ICON_SIZE -> tile.iconSize
        VisualKeypadModel.TileNum.ICON_OPACITY -> tile.iconOpacity
        VisualKeypadModel.TileNum.LABEL_SIZE -> tile.labelSize
        VisualKeypadModel.TileNum.LABEL_OPACITY -> tile.labelOpacity
        VisualKeypadModel.TileNum.MAX_LINES -> tile.labelMaxLines
    }

    private fun setInt(field: VisualKeypadModel.TileNum, value: Int) {
        val v = field.clamp(value)
        when (field) {
            VisualKeypadModel.TileNum.ICON_SIZE -> tile.iconSize = v
            VisualKeypadModel.TileNum.ICON_OPACITY -> tile.iconOpacity = v
            VisualKeypadModel.TileNum.LABEL_SIZE -> tile.labelSize = v
            VisualKeypadModel.TileNum.LABEL_OPACITY -> tile.labelOpacity = v
            VisualKeypadModel.TileNum.MAX_LINES -> tile.labelMaxLines = v
        }
        tile.save(prefs)
        refresh()
    }

    private fun choiceValue(field: VisualKeypadModel.TileChoice): Int = when (field) {
        VisualKeypadModel.TileChoice.SHOW_ICON -> if (tile.iconVisible) 1 else 0
        VisualKeypadModel.TileChoice.SHOW_LABEL -> if (tile.labelVisible) 1 else 0
        VisualKeypadModel.TileChoice.LABEL_DIRECTION -> tile.labelDir
        VisualKeypadModel.TileChoice.LABEL_ALIGN -> tile.labelAlign
        VisualKeypadModel.TileChoice.LABEL_WEIGHT -> tile.labelWeight
    }

    private fun setChoice(field: VisualKeypadModel.TileChoice, value: Int) {
        val v = value.coerceIn(0, field.count - 1)
        when (field) {
            VisualKeypadModel.TileChoice.SHOW_ICON -> tile.iconVisible = v == 1
            VisualKeypadModel.TileChoice.SHOW_LABEL -> tile.labelVisible = v == 1
            VisualKeypadModel.TileChoice.LABEL_DIRECTION -> tile.labelDir = v
            VisualKeypadModel.TileChoice.LABEL_ALIGN -> tile.labelAlign = v
            VisualKeypadModel.TileChoice.LABEL_WEIGHT -> tile.labelWeight = v
        }
        tile.save(prefs)
        refresh()
    }

    /** The clock-editor label resources are comma-separated strings (not arrays). */
    private fun choiceList(resId: Int, count: Int): List<String> =
        activity.getString(resId).split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(count)

    private fun choiceLabels(field: VisualKeypadModel.TileChoice): List<String> = when (field) {
        VisualKeypadModel.TileChoice.SHOW_ICON,
        VisualKeypadModel.TileChoice.SHOW_LABEL -> listOf(
            activity.getString(R.string.ce_off), activity.getString(R.string.ce_on)
        )
        VisualKeypadModel.TileChoice.LABEL_DIRECTION ->
            choiceList(R.string.widget_clock_directions, 2)
        VisualKeypadModel.TileChoice.LABEL_ALIGN ->
            choiceList(R.string.widget_clock_alignments, 3)
        VisualKeypadModel.TileChoice.LABEL_WEIGHT ->
            choiceList(R.string.widget_clock_weights, 5)
    }

    private fun choiceTitle(field: VisualKeypadModel.TileChoice): String = activity.getString(
        when (field) {
            VisualKeypadModel.TileChoice.SHOW_ICON -> R.string.tile_layout_show_icon
            VisualKeypadModel.TileChoice.SHOW_LABEL -> R.string.tile_layout_show_label
            VisualKeypadModel.TileChoice.LABEL_DIRECTION -> R.string.widget_clock_direction
            VisualKeypadModel.TileChoice.LABEL_ALIGN -> R.string.widget_clock_align
            VisualKeypadModel.TileChoice.LABEL_WEIGHT -> R.string.widget_clock_weight
        }
    )

    private fun numRow(titleRes: Int, field: VisualKeypadModel.TileNum): KeypadVisualRowList.Row {
        val current = intOf(field)
        val fraction = ((current - field.min).toFloat() / (field.max - field.min).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        return KeypadVisualRowList.Row(
            id = "tile:${field.field}",
            title = activity.getString(titleRes),
            value = field.format(current),
            sliderFraction = fraction,
            onStep = { direction, repeatCount ->
                val before = intOf(field)
                val next = VisualKeypadModel.repeatStep(before, direction, field.min, field.max, repeatCount)
                if (next != before) setInt(field, next)
            },
            onOk = {
                KeypadVisualNumberDialog(
                    activity = activity,
                    keyConfig = keyConfig,
                    prefs = prefs,
                    style = style,
                    title = activity.getString(titleRes),
                    initial = intOf(field),
                    min = field.min,
                    max = field.max,
                    unit = field.unit
                ) { value -> setInt(field, value) }.show()
            }
        )
    }

    private fun choiceRow(field: VisualKeypadModel.TileChoice): KeypadVisualRowList.Row {
        val labels = choiceLabels(field)
        val current = choiceValue(field).coerceIn(0, labels.lastIndex.coerceAtLeast(0))
        val title = choiceTitle(field)
        return KeypadVisualRowList.Row(
            id = "tile:${field.field}",
            title = title,
            value = labels.getOrElse(current) { "" },
            chevron = true,
            onStep = { direction, _ ->
                if (labels.size > 1) setChoice(field, VisualKeypadModel.moveSelection(current, direction, labels.size))
            },
            onOk = {
                OptionPickerPopup(
                    activity = activity,
                    keyConfig = keyConfig,
                    prefs = prefs,
                    title = title,
                    options = labels,
                    initialIndex = current,
                    surfaceColor = surface,
                    inkColor = ink,
                    accentColor = accent,
                    onDismiss = {
                        dialog.keyController.barrier()
                        refresh()
                    }
                ) { index ->
                    setChoice(field, index)
                    refresh()
                }.show()
            }
        )
    }

    private fun confirmReset() {
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = activity.getString(R.string.reset_question),
            options = listOf(
                activity.getString(R.string.z_cancel),
                activity.getString(R.string.reset_default)
            ),
            initialIndex = 0,
            surfaceColor = surface,
            inkColor = ink,
            accentColor = accent,
            onDismiss = {
                dialog.keyController.barrier()
                refresh()
            }
        ) { index ->
            if (index == 1) {
                RectTileSpec.defaultFor(sizeKey).save(prefs)
                tile = RectTileSpec.load(prefs, sizeKey)
            }
            refresh()
        }.show()
    }

    override fun pageRows(): List<KeypadVisualRowList.Row> {
        val out = ArrayList<KeypadVisualRowList.Row>()
        out += KeypadVisualRowList.Row("section:elements", activity.getString(R.string.tile_layout_elements), section = true)
        out += choiceRow(VisualKeypadModel.TileChoice.SHOW_ICON)
        out += numRow(R.string.v_size, VisualKeypadModel.TileNum.ICON_SIZE)
        out += numRow(R.string.widget_clock_opacity, VisualKeypadModel.TileNum.ICON_OPACITY)
        out += choiceRow(VisualKeypadModel.TileChoice.SHOW_LABEL)
        out += numRow(R.string.v_label, VisualKeypadModel.TileNum.LABEL_SIZE)
        out += numRow(R.string.widget_clock_opacity, VisualKeypadModel.TileNum.LABEL_OPACITY)
        out += numRow(R.string.tile_layout_max_lines, VisualKeypadModel.TileNum.MAX_LINES)
        out += choiceRow(VisualKeypadModel.TileChoice.LABEL_DIRECTION)
        out += choiceRow(VisualKeypadModel.TileChoice.LABEL_ALIGN)
        out += choiceRow(VisualKeypadModel.TileChoice.LABEL_WEIGHT)
        out += KeypadVisualRowList.Row(
            id = "tileReset",
            title = activity.getString(R.string.reset_default),
            chevron = true,
            onOk = { confirmReset() }
        )
        return out
    }

    private fun switchLayout(delta: Int) {
        val keys = VisualKeypadModel.tileLayoutKeys
        val index = keys.indexOf(sizeKey).let { if (it < 0) 0 else it }
        sizeKey = keys[VisualKeypadModel.moveSelection(index, delta, keys.size)]
        tile = RectTileSpec.load(prefs, sizeKey)
        refresh()
    }

    override fun handleSoftkey(key: GarahoKey): Boolean = when (key) {
        GarahoKey.SOFT_LEFT_TOP -> {
            switchLayout(-1)
            true
        }
        GarahoKey.SOFT_RIGHT_TOP -> {
            switchLayout(1)
            true
        }
        GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_RIGHT_BOTTOM -> {
            dismiss()
            true
        }
        else -> false
    }
}
