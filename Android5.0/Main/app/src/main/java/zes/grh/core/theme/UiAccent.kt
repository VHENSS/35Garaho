package zes.grh.core.theme

import android.content.SharedPreferences

/**
 * MD2 dual-polarity accent palette: eight Pixel-style presets, each with a Light-surface
 * accent and a Dark-surface accent tuned for readability on the MD2 `#FFFFFF` / `#121212`
 * surfaces. The default (index 0) is MD2 Cobalt Blue: Light `#1A73E8`, Dark `#8AB4F8`.
 *
 * Storage contract (decoupled from the Home/Drawer tile accent):
 *  - `ui.accent` is the canonical App-UI selection and stores the **light** accent.
 *  - `ui.accentDark` is the paired dark accent mirror, written together with the light
 *    value so the selection survives backup/restore and the archive carries an explicit pair.
 *  - `visual.accent` / `visual.accentDark` belong to the Home / App Drawer / Focus Frame
 *    tile accent (`Material.accent`, legacy Steel Blue `#5482B8` default) and are NEVER read
 *    here. Choosing a UI accent can therefore never repaint Home tiles or the drawer, and
 *    changing the tile accent never changes the App UI. Old archives without `ui.accent` are
 *    migrated explicitly by [zes.grh.ui.launcher.Backup] (see `decodeFields`), not by this
 *    object.
 *  - Resolution is deterministic: if the stored light value matches a preset, the preset's
 *    authored Light/Dark pair is used (so a stale dark mirror can never override it). Any
 *    other value is a custom accent; its dark twin is derived from the light value by
 *    lifting it toward white until it reaches a readable 4.5:1 on `#121212`.
 */
object UiAccent {
    data class Preset(
        val id: String,
        val light: Int,
        val dark: Int,
        /** Localized (14 locales, `garaho_accent.xml`) display name key. */
        val nameKey: String
    )

    const val KEY_ACCENT = "ui.accent"
    const val KEY_ACCENT_DARK = "ui.accentDark"
    const val CUSTOM_NAME_KEY = "settings_v2_custom"

    const val DEFAULT_LIGHT: Int = 0xFF1A73E8.toInt()
    const val DEFAULT_DARK: Int = 0xFF8AB4F8.toInt()

    /** Display order. Index 0 is the factory default (MD2 Cobalt Blue). */
    val PRESETS: List<Preset> = listOf(
        Preset("cobalt", 0xFF1A73E8.toInt(), 0xFF8AB4F8.toInt(), "accent_preset_cobalt"),
        Preset("graphite", 0xFF2D3136.toInt(), 0xFFD2D6DC.toInt(), "accent_preset_graphite"),
        Preset("turquoise", 0xFF007B83.toInt(), 0xFF78D9EC.toInt(), "accent_preset_turquoise"),
        Preset("forest", 0xFF1E8E3E.toInt(), 0xFF81C995.toInt(), "accent_preset_forest"),
        Preset("dusk_indigo", 0xFF3F51B5.toInt(), 0xFF9FA8DA.toInt(), "accent_preset_dusk_indigo"),
        Preset("mist_orchid", 0xFF9C3D86.toInt(), 0xFFE1A1D1.toInt(), "accent_preset_mist_orchid"),
        Preset("warm_terracotta", 0xFFB05A3B.toInt(), 0xFFE6A98F.toInt(), "accent_preset_warm_terracotta"),
        Preset("quiet_violet", 0xFF7B46B8.toInt(), 0xFFC5A3ED.toInt(), "accent_preset_quiet_violet")
    )

    val lightColors: IntArray get() = IntArray(PRESETS.size) { PRESETS[it].light }
    val darkColors: IntArray get() = IntArray(PRESETS.size) { PRESETS[it].dark }
    val nameKeys: List<String> get() = PRESETS.map { it.nameKey }

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val DARK_SURFACE = 0xFF121212.toInt()

    /** Selected App-UI light accent (canonical `ui.accent`); defaults to MD2 Cobalt. */
    fun light(p: SharedPreferences): Int =
        p.getInt(KEY_ACCENT, DEFAULT_LIGHT) or 0xFF000000.toInt()

    /**
     * Stored dark mirror. When the mirror was never written (fresh install, hand-written
     * `ui.accent`, or a preset selection) the matching authored/derived Dark value is used
     * so Light and Dark always stay in sync.
     */
    fun storedDark(p: SharedPreferences): Int =
        if (p.contains(KEY_ACCENT_DARK)) p.getInt(KEY_ACCENT_DARK, DEFAULT_DARK) or 0xFF000000.toInt()
        else effective(p, dark = true)

    /** Index of the preset whose Light accent equals [color], or -1 for a custom color. */
    fun presetIndexFor(color: Int): Int =
        PRESETS.indexOfFirst { (it.light and 0xFFFFFF) == (color and 0xFFFFFF) }

    /** Index of the currently selected preset, or -1 when the user picked a custom color. */
    fun selectedPreset(p: SharedPreferences): Int = presetIndexFor(light(p))

    /** Localized name key for the current selection (`settings_v2_custom` for custom colors). */
    fun nameKey(p: SharedPreferences): String =
        PRESETS.getOrNull(selectedPreset(p))?.nameKey ?: CUSTOM_NAME_KEY

    /**
     * Dark-surface twin of an arbitrary custom Light accent: lift it toward white (so the
     * pair is visibly brighter on dark surfaces) and enforce a readable 4.5:1 on `#121212`.
     */
    fun darkFor(light: Int): Int {
        val base = light or 0xFF000000.toInt()
        return DialogFocus.ensureContrast(DialogFocus.blend(base, WHITE, 0.32f), DARK_SURFACE, 4.5)
    }

    /**
     * Effective accent for the requested polarity: the preset's authored Light or Dark value,
     * or a derived dark twin for custom colors. Presets are returned exactly as authored.
     */
    fun effective(p: SharedPreferences, dark: Boolean): Int {
        val chosen = light(p)
        val preset = PRESETS.getOrNull(presetIndexFor(chosen))
        if (preset != null) return if (dark) preset.dark else preset.light
        return if (dark) darkFor(chosen) else chosen
    }

    /** Effective accent chosen from the surface luminance (`#121212`-like → Dark pair). */
    fun effectiveForSurface(p: SharedPreferences, surface: Int): Int =
        effective(p, DialogFocus.isDarkSurface(surface))

    /**
     * Accent for an MD2 surface: pick the Light or Dark member of the pair by luminance and
     * keep the existing readable 4.5:1 safety net (Cobalt Light is 4.51:1 on `#FFFFFF`, all
     * Dark members are ≥ 8:1 on `#121212`, so the authored values are preserved in practice).
     */
    fun forSurface(p: SharedPreferences, surface: Int): Int =
        DialogFocus.ensureContrast(effectiveForSurface(p, surface), surface, 4.5)

    /**
     * Selects a preset by index (out-of-range wraps) and persists the Light + Dark pair.
     * Returns the stored Light accent (the canonical `ui.accent` value).
     */
    fun setPreset(p: SharedPreferences, index: Int): Int {
        val preset = PRESETS[((index % PRESETS.size) + PRESETS.size) % PRESETS.size]
        p.edit().putInt(KEY_ACCENT, preset.light).putInt(KEY_ACCENT_DARK, preset.dark).apply()
        return preset.light
    }

    /**
     * Stores an explicit accent through the legacy single-color API. When [color] matches a
     * preset Light value the paired Dark accent is stored; otherwise a readable dark twin is
     * derived via [darkFor]. Returns the normalized opaque Light accent.
     */
    fun setAccent(p: SharedPreferences, color: Int): Int {
        val chosen = color or 0xFF000000.toInt()
        val dark = PRESETS.getOrNull(presetIndexFor(chosen))?.dark ?: darkFor(chosen)
        p.edit().putInt(KEY_ACCENT, chosen).putInt(KEY_ACCENT_DARK, dark).apply()
        return chosen
    }

    /**
     * Cycles the eight presets with wrap-around. A custom color steps onto the first preset
     * going forward or the last preset going backward (same semantics as the old accent row).
     */
    fun next(p: SharedPreferences, dir: Int): Int {
        val size = PRESETS.size
        val idx = selectedPreset(p)
        val next = if (idx < 0) {
            if (dir >= 0) 0 else size - 1
        } else {
            ((idx + dir) % size + size) % size
        }
        return setPreset(p, next)
    }
}
