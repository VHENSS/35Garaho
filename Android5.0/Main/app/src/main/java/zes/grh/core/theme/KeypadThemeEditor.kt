package zes.grh.core.theme

import android.app.Activity
import android.content.SharedPreferences
import zes.grh.R
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.garaho.OptionPickerPopup
import zes.grh.garaho.SettingsModel
import zes.grh.garaho.SettingsText
import zes.grh.ui.launcher.Home
import zes.grh.ui.settings.DialogCorners
import zes.grh.ui.settings.Reset
import java.util.Locale

/**
 * Full-screen, 100% physical-keypad Theme & materials editor.
 *
 * This is the keypad-first replacement for the touch `VisualEditor` theme sheet.  It keeps
 * every original persisted `visual.*` / `dialog.*` key and range, all four materials
 * (Flat, Neumorphism, Glass, Modern), the four home polarities, wallpaper source/dimming/
 * image picking, the Neumorphism relief light parameters (with "restore lights"), the Glass
 * blur parameters, accent / desktop / tile colours and the theme / lights reset groups.
 *
 * Interaction: D-pad Up/Down moves the focus (wrap-around, long-press repeat, auto-scroll),
 * Left/Right steps the value, OK opens the exact-number editor, choice picker, colour
 * picker or action, Back / right-bottom softkey closes.  All controls come from the shared
 * keypad family: [KeypadDialog] (hardware hang-up + window corners + OEM softkeys),
 * [OptionPickerPopup], `KeypadColorEditor`, [KeypadVisualNumberDialog], [DialogFocus]
 * focus palette and [zes.grh.garaho.PanelMotion] window animation.
 */
internal class KeypadThemeEditor(
    activity: Activity,
    prefs: SharedPreferences,
    private val visuals: Visuals,
    private val editor: VisualEditor,
    surfaceColor: Int,
    inkColor: Int,
    accentColor: Int
) : KeypadVisualEditorScreen(activity, KeyConfig(prefs), prefs, surfaceColor, inkColor, accentColor) {

    // ---- preferences helpers ----------------------------------------------------------

    private fun themeNow(): Int = SettingsModel.theme(prefs)

    private fun hex(color: Int): String =
        String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)

    private fun numValue(spec: VisualKeypadModel.Num): Int = when (spec) {
        VisualKeypadModel.Num.DIALOG_CORNER -> DialogCorners.radiusDp(prefs)
        VisualKeypadModel.Num.TILE_ALPHA -> prefs.getInt(
            spec.prefKey, VisualKeypadModel.defaultTileAlpha(themeNow())
        ).coerceIn(spec.min, spec.max)
        else -> prefs.getInt(spec.prefKey, spec.default).coerceIn(spec.min, spec.max)
    }

    private fun writeNum(spec: VisualKeypadModel.Num, value: Int) {
        if (spec == VisualKeypadModel.Num.DIALOG_CORNER) {
            DialogCorners.setRadiusDp(prefs, value)
        } else {
            editor.applyVisual(spec.key, value)
        }
    }

    /** Reads the wallpaper source with the same default [Material] uses for the theme. */
    private fun storedWall(): Int {
        val theme = themeNow()
        val def = if (theme == ThemePolicy.MODERN) VisualKeypadModel.WALL_SYSTEM else VisualKeypadModel.WALL_SOLID
        return prefs.getInt("visual.wall", def).coerceIn(VisualKeypadModel.WALL_SOLID, VisualKeypadModel.WALL_IMAGE)
    }

    private fun applyWallChoice(next: Int) {
        val wall = next.coerceIn(VisualKeypadModel.WALL_SOLID, VisualKeypadModel.WALL_IMAGE)
        if (wall == VisualKeypadModel.WALL_IMAGE) {
            val exists = runCatching { Backdrop.image(activity, false).isFile }.getOrDefault(false)
            if (VisualKeypadModel.needsWallpaperPicker(wall, exists)) {
                dismiss()
                editor.openWallpaperPicker()
                return
            }
        }
        SettingsModel.setWallSource(prefs, wall)
        visuals.update(false, true)
        refresh()
    }

    private fun cyclePalette(current: Int, palette: List<Int>, direction: Int): Int {
        val index = palette.indexOfFirst { (it and 0xFFFFFF) == (current and 0xFFFFFF) }
        return if (index < 0) {
            palette[if (direction >= 0) 0 else palette.lastIndex]
        } else {
            palette[VisualKeypadModel.moveSelection(index, direction, palette.size)]
        }
    }

    private fun applyAccentStep(direction: Int) {
        // This editor edits the Home / App Drawer tile accent (visual.accent), not the
        // independent MD2 App-UI accent (ui.accent, SettingsModel.accent).
        val current = SettingsModel.visualAccent(prefs)
        editor.applyVisual("accent", cyclePalette(current, accents.toList(), direction))
        refresh()
    }

    private fun setTheme(next: Int) {
        val old = themeNow()
        if (next == old) return
        SettingsModel.setTheme(prefs, next)
        ThemeStateGuard.switchTheme(prefs, FocusAndLayerConfig(prefs), old, next)
        visuals.update(false, true)
        refresh()
    }

    private fun toggleBlur() {
        editor.applyVisual("blur", !prefs.getBoolean("visual.blur", true))
        refresh()
    }

    // ---- row factories -----------------------------------------------------------------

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
            onOk = { openNumber(titleRes, spec) }
        )
    }

    private fun openNumber(titleRes: Int, spec: VisualKeypadModel.Num) {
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

    /** Clears exactly the keys the legacy [Reset] group owns, then re-applies the look. */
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

    private fun colorRow(
        id: String,
        titleRes: Int,
        key: String,
        default: Int,
        palette: List<Int>
    ): KeypadVisualRowList.Row {
        val current = prefs.getInt("visual.$key", default)
        return row(
            id = id,
            title = activity.getString(titleRes),
            value = hex(current),
            swatch = current,
            chevron = true,
            onStep = { direction, _ ->
                editor.applyVisual(key, cyclePalette(current, palette, direction))
                refresh()
            },
            onOk = {
                editor.pickColor(activity.getString(titleRes), current) { chosen ->
                    editor.applyVisual(key, chosen)
                    refresh()
                }
            }
        )
    }

    // ---- rows ---------------------------------------------------------------------------

    override fun pageTitle(): String = activity.getString(R.string.v_theme)

    override fun pageSoftkeys(): SoftkeyLabels = SoftkeyLabels(
        leftTop = activity.getString(R.string.gui_s_030),
        center = activity.getString(R.string.garaho_font_editor_key_select),
        rightBottom = activity.getString(R.string.garaho_font_editor_key_back)
    )

    override fun pageRows(): List<KeypadVisualRowList.Row> {
        val out = ArrayList<KeypadVisualRowList.Row>()
        val theme = themeNow()

        // Material --------------------------------------------------------------
        val themeLabels = VisualKeypadModel.themeOrder.map { SettingsText.themeLabel(activity, it) }
        val themeIndex = VisualKeypadModel.themeIndex(theme)
        out += choiceRow(
            id = "theme",
            title = activity.getString(R.string.settings_v2_theme_style),
            labels = themeLabels,
            initial = themeIndex
        ) { index ->
            setTheme(VisualKeypadModel.themeOrder.getOrElse(index) { ThemePolicy.FLAT })
        }

        // Home polarity ---------------------------------------------------------
        val darkModes = listOf(
            ThemePolarity.FOLLOW_SYSTEM, ThemePolarity.LIGHT,
            ThemePolarity.DARK, ThemePolarity.LIGHT_GREY
        )
        val darkMode = SettingsModel.darkMode(prefs)
        out += choiceRow(
            id = "dark",
            title = activity.getString(R.string.settings_v2_theme_home_polarity),
            labels = darkModes.map { SettingsText.darkModeLabel(activity, it) },
            initial = darkModes.indexOf(darkMode).let { if (it < 0) 0 else it }
        ) { index ->
            SettingsModel.setDarkMode(prefs, darkModes.getOrElse(index) { ThemePolarity.FOLLOW_SYSTEM })
            visuals.update(false, true)
            refresh()
        }

        // Accent ----------------------------------------------------------------
        val accent = SettingsModel.visualAccent(prefs)
        out += row(
            id = "accent",
            title = activity.getString(R.string.v_accent),
            value = hex(accent),
            swatch = accent,
            chevron = true,
            onStep = { direction, _ -> applyAccentStep(direction) },
            onOk = {
                editor.pickColor(activity.getString(R.string.v_accent), accent) { chosen ->
                    editor.applyVisual("accent", chosen)
                    refresh()
                }
            }
        )

        // Shape & corners -------------------------------------------------------
        out += section(activity.getString(R.string.settings_theme_shape))
        out += numRow(R.string.v_corner, VisualKeypadModel.Num.TILE_RADIUS)
        out += numRow(R.string.dialog_radius_heading, VisualKeypadModel.Num.DIALOG_CORNER)

        // Wallpaper (not for Neumorphism: Material forces a solid backdrop) ----
        if (VisualKeypadModel.hasWallpaper(theme)) {
            out += section(activity.getString(R.string.v_wall))
            val wall = storedWall()
            val effectiveWall = VisualKeypadModel.effectiveWallSource(theme, wall)
            val wallLabels = VisualKeypadModel.wallOrder.map { SettingsText.wallSourceLabel(activity, it) }
            out += choiceRow(
                id = "wall",
                title = activity.getString(R.string.v_wall),
                labels = wallLabels,
                initial = VisualKeypadModel.wallIndex(wall)
            ) { index ->
                applyWallChoice(VisualKeypadModel.wallOrder.getOrElse(index) { VisualKeypadModel.WALL_SOLID })
            }
            if (VisualKeypadModel.wallDimVisible(theme, wall)) {
                out += numRow(R.string.v_wall_dim, VisualKeypadModel.Num.WALL_DIM)
            }
            if (effectiveWall == VisualKeypadModel.WALL_IMAGE) {
                out += row(
                    id = "wallPick",
                    title = activity.getString(R.string.v_select),
                    chevron = true,
                    onOk = {
                        dismiss()
                        editor.openWallpaperPicker()
                    }
                )
            }
            out += row(
                id = "wallReset",
                title = activity.getString(R.string.settings_v2_theme_wall_reset),
                chevron = true,
                onOk = {
                    SettingsModel.resetWallpaperToSystem(prefs)
                    visuals.update(false, true)
                    refresh()
                }
            )
        }

        // Material-specific parameters -----------------------------------------
        when {
            VisualKeypadModel.usesSurface(theme) -> {
                out += section(activity.getString(R.string.settings_theme_surface))
                val wall = VisualKeypadModel.effectiveWallSource(theme, storedWall())
                if (wall == VisualKeypadModel.WALL_SOLID) {
                    out += colorRow(
                        id = "base",
                        titleRes = R.string.v_base,
                        key = "base",
                        default = flatBases[0],
                        palette = VisualKeypadModel.flatBasePalette
                    )
                }
                out += colorRow(
                    id = "face",
                    titleRes = R.string.v_face,
                    key = "face",
                    default = rgb(0xFAFAFA),
                    palette = VisualKeypadModel.flatFacePalette
                )
                out += numRow(R.string.v_opacity, VisualKeypadModel.Num.TILE_ALPHA)
            }

            VisualKeypadModel.usesNeo(theme) -> {
                out += section(activity.getString(R.string.settings_theme_lighting))
                val neo = prefs.getInt("visual.neo", 0).coerceIn(0, 9)
                val finishLabels = listOf(
                    R.string.v_light, R.string.v_gray, R.string.v_dark,
                    R.string.v_white, R.string.v_black, R.string.neo_custom
                ).map { activity.getString(it) }
                out += choiceRow(
                    id = "neoBase",
                    title = activity.getString(R.string.v_neo_base),
                    labels = finishLabels,
                    initial = VisualKeypadModel.neoFinishIndex(neo)
                ) { index ->
                    editor.applyVisual("neo", VisualKeypadModel.neoFromFinish(index))
                    refresh()
                }
                if (VisualKeypadModel.neoShowsVariant(neo)) {
                    val white = neo < 6
                    val variantLabels = listOf(
                        if (white) R.string.v_a_white else R.string.v_a_black,
                        if (white) R.string.v_b_white else R.string.v_b_black,
                        if (white) R.string.v_c_white else R.string.v_c_black
                    ).map { activity.getString(it) }
                    out += choiceRow(
                        id = "neoVariant",
                        title = activity.getString(R.string.v_neo_base),
                        labels = variantLabels,
                        initial = VisualKeypadModel.neoVariant(neo)
                    ) { index ->
                        editor.applyVisual("neo", VisualKeypadModel.neoWithVariant(neo, index))
                        refresh()
                    }
                }
                if (VisualKeypadModel.neoCustomBase(neo)) {
                    out += colorRow(
                        id = "neoBaseColor",
                        titleRes = R.string.v_base,
                        key = "neoBase",
                        default = neoBases[0],
                        palette = VisualKeypadModel.neoBasePalette
                    )
                }
                out += numRow(R.string.neo_shadow, VisualKeypadModel.Num.NEO_SHADOW)
                out += numRow(R.string.neo_gloss, VisualKeypadModel.Num.NEO_GLOSS)
                out += numRow(R.string.v_depth, VisualKeypadModel.Num.NEO_OFFSET)
                out += numRow(R.string.v_soft, VisualKeypadModel.Num.NEO_SOFT)
                out += numRow(R.string.v_angle, VisualKeypadModel.Num.NEO_ANGLE)
                out += numRow(R.string.v_press, VisualKeypadModel.Num.NEO_PRESS)
                out += row(
                    id = "resetLights",
                    title = activity.getString(R.string.reset_lights),
                    chevron = true,
                    onOk = { confirmReset { resetGroup(Reset.Group.SHADOW) } }
                )
            }

            VisualKeypadModel.usesGlass(theme) -> {
                out += section(activity.getString(R.string.settings_theme_frost))
                val blur = prefs.getBoolean("visual.blur", true)
                out += numRow(R.string.v_frost, VisualKeypadModel.Num.GLASS_FROST)
                out += row(
                    id = "blur",
                    title = activity.getString(R.string.v_blur),
                    value = onOff(blur),
                    onStep = { _, _ -> toggleBlur() },
                    onOk = { toggleBlur() }
                )
                if (blur) {
                    out += numRow(R.string.v_blur_radius, VisualKeypadModel.Num.GLASS_BLUR_RADIUS)
                    out += numRow(R.string.v_saturation, VisualKeypadModel.Num.GLASS_SATURATION)
                }
            }
        }

        out += row(
            id = "resetTheme",
            title = activity.getString(R.string.reset_theme),
            chevron = true,
            onOk = { confirmReset { resetGroup(Reset.Group.THEME) } }
        )
        return out
    }

    private fun onOff(value: Boolean): String =
        activity.getString(if (value) R.string.ce_on else R.string.ce_off)

    // ---- physical keys ------------------------------------------------------------------

    override fun handleSoftkey(key: GarahoKey): Boolean = when (key) {
        GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_RIGHT_BOTTOM -> {
            dismiss()
            true
        }
        GarahoKey.SOFT_LEFT_TOP -> {
            confirmReset { resetGroup(Reset.Group.THEME) }
            true
        }
        GarahoKey.SOFT_RIGHT_TOP -> true
        else -> false
    }
}
