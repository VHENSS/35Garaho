package zes.grh.garaho

import android.content.SharedPreferences
import zes.grh.core.theme.FontManager
import zes.grh.widget.WidgetFonts
import java.io.File

/**
 * Pure-JVM state, persistence and navigation model for [FontEditorDialog].
 *
 * It owns every preference key the Global Font & Weight screen reads or writes:
 *  - `font`         global family: 0 = bundled VHENSSans, 1 = system default, 2 = imported file
 *  - `font.weight`  global weight: 0..5 = Thin, Light, Regular, Medium, Bold, Black
 *  - `widgets.font.<widget>.<part>`  12 per-component overrides (0..5, see [WidgetFonts])
 *
 * No Android view / graphics type is touched here, so every rule below is exercised by
 * plain JUnit tests (including the six-weight file table and the reset semantics).
 */
object FontEditorModel {
    const val KEY_FAMILY = "font"
    const val KEY_WEIGHT = "font.weight"

    /** Imported fonts are copied to `File(filesDir, "font")` by FontManager.install. */
    const val CUSTOM_FONT_FILE = "font"

    const val FAMILY_BUNDLED = 0
    const val FAMILY_SYSTEM = 1
    const val FAMILY_CUSTOM = 2
    const val FAMILY_COUNT = 3
    const val DEFAULT_FAMILY = FAMILY_BUNDLED

    /** Six global VHENSSans weights: Thin, Light, Regular, Medium, Bold, Black. */
    const val WEIGHT_COUNT = 6
    const val DEFAULT_WEIGHT = 2

    /** Per-component options: GLOBAL, BUNDLED, SANS, SERIF, MONO, IMPORTED. */
    const val ROLE_OPTION_COUNT = 6

    /** One independently styled widget text role (`widgets.font.<widget>.<part>`). */
    data class Role(val widget: String, val part: String) {
        val key: String get() = WidgetFonts.key(widget, part)
    }

    /** All 12 per-component roles, in the stable [WidgetFonts.parts] order. */
    val roles: List<Role> =
        WidgetFonts.parts.flatMap { (widget, parts) -> parts.map { Role(widget, it) } }

    /** Every per-component preference key, in row order. */
    val roleKeys: List<String> = roles.map { it.key }

    enum class RowKind { FAMILY, WEIGHT, IMPORT, RESET_CUSTOM, RESTORE_DEFAULTS, ROLE, RESET_ROLES }

    /** One focusable row on the single-column main list. */
    data class Row(val id: String, val kind: RowKind, val role: Role? = null)

    const val ROW_FAMILY = 0
    const val ROW_WEIGHT = 1
    const val ROW_IMPORT = 2
    const val ROW_RESET_CUSTOM = 3
    const val ROW_RESTORE_DEFAULTS = 4
    const val ROW_FIRST_ROLE = 5
    const val ROW_RESET_ROLES = ROW_FIRST_ROLE + 12
    const val ROW_COUNT = ROW_RESET_ROLES + 1

    /** The 18 focusable rows of the main screen, in visual order. */
    val rows: List<Row> = buildList {
        add(Row("family", RowKind.FAMILY))
        add(Row("weight", RowKind.WEIGHT))
        add(Row("import", RowKind.IMPORT))
        add(Row("reset_custom", RowKind.RESET_CUSTOM))
        add(Row("restore_defaults", RowKind.RESTORE_DEFAULTS))
        for (role in roles) add(Row("role:${role.widget}.${role.part}", RowKind.ROLE, role))
        add(Row("reset_roles", RowKind.RESET_ROLES))
    }

    // ---------------------------------------------------------------- wrap-around navigation

    /** Positive modulo so Left/Up from 0 lands on the last index. */
    fun wrap(index: Int, count: Int): Int =
        if (count <= 0) 0 else ((index % count) + count) % count

    /** Moves the list cursor across 0..count-1 with wrap-around (covers 0..lastIndex). */
    fun moveSelection(index: Int, delta: Int, count: Int): Int =
        if (count <= 0) 0 else wrap(index.coerceIn(0, count - 1) + delta, count)

    fun clampSelection(index: Int, count: Int): Int =
        if (count <= 0) 0 else index.coerceIn(0, count - 1)

    // ---------------------------------------------------------------- global family

    /** Selectable global families; the imported entry only exists while its file exists. */
    fun familyOptions(customAvailable: Boolean): List<Int> =
        if (customAvailable) listOf(FAMILY_BUNDLED, FAMILY_SYSTEM, FAMILY_CUSTOM)
        else listOf(FAMILY_BUNDLED, FAMILY_SYSTEM)

    /**
     * Effective family for the current preferences. A stored `font=2` whose file has vanished
     * behaves as System default, matching FontManager.load's imported-null fallback; an
     * out-of-range value falls back to the bundled default like FontManager's `else` branch.
     */
    fun readFamily(prefs: SharedPreferences, customAvailable: Boolean): Int {
        val raw = prefs.getInt(KEY_FAMILY, DEFAULT_FAMILY)
        if (raw == FAMILY_CUSTOM && !customAvailable) return FAMILY_SYSTEM
        return if (raw in 0..FAMILY_CUSTOM) raw else DEFAULT_FAMILY
    }

    fun familyOptionIndex(family: Int, customAvailable: Boolean): Int {
        val options = familyOptions(customAvailable)
        val effective = if (family == FAMILY_CUSTOM && !customAvailable) FAMILY_SYSTEM else family
        val index = options.indexOf(effective.coerceIn(0, FAMILY_CUSTOM))
        return if (index < 0) 0 else index
    }

    /** Cycles through the available families in the given direction. */
    fun stepFamily(current: Int, delta: Int, customAvailable: Boolean): Int {
        val options = familyOptions(customAvailable)
        val index = familyOptionIndex(current, customAvailable)
        return options[wrap(index + delta, options.size)]
    }

    /** Persists a clamped family; the unavailable imported entry can never be selected. */
    fun writeFamily(prefs: SharedPreferences, family: Int, customAvailable: Boolean): Int {
        val value =
            if (family == FAMILY_CUSTOM && !customAvailable) FAMILY_SYSTEM
            else family.coerceIn(0, FAMILY_CUSTOM)
        prefs.edit().putInt(KEY_FAMILY, value).apply()
        return value
    }

    // ---------------------------------------------------------------- global weight

    /** Stored weight clamped to 0..5; missing or corrupt values mean Regular (2). */
    fun readWeight(prefs: SharedPreferences): Int = readWeightValue(prefs)

    fun readWeightValue(prefs: SharedPreferences): Int =
        FontManager.GlobalWeights.clamp(prefs.getInt(KEY_WEIGHT, DEFAULT_WEIGHT))

    fun writeWeight(prefs: SharedPreferences, weight: Int): Int {
        val value = FontManager.GlobalWeights.clamp(weight)
        prefs.edit().putInt(KEY_WEIGHT, value).apply()
        return value
    }

    fun stepWeight(current: Int, delta: Int): Int =
        wrap(FontManager.GlobalWeights.clamp(current) + delta, WEIGHT_COUNT)

    fun weightFiles(): List<String> = FontManager.GlobalWeights.files

    fun weightFile(weight: Int): String = FontManager.GlobalWeights.fileFor(weight)

    /** Only the bundled VHENSSans family carries the six static weights. */
    fun weightAppliesTo(family: Int): Boolean = family == FAMILY_BUNDLED

    // ---------------------------------------------------------------- per-component fonts

    fun roleOption(prefs: SharedPreferences, role: Role): Int =
        prefs.getInt(role.key, WidgetFonts.GLOBAL).coerceIn(0, ROLE_OPTION_COUNT - 1)

    fun roleOption(prefs: SharedPreferences, widget: String, part: String): Int =
        prefs.getInt(WidgetFonts.key(widget, part), WidgetFonts.GLOBAL)
            .coerceIn(0, ROLE_OPTION_COUNT - 1)

    fun stepRoleOption(current: Int, delta: Int): Int =
        wrap(current.coerceIn(0, ROLE_OPTION_COUNT - 1) + delta, ROLE_OPTION_COUNT)

    fun writeRoleOption(prefs: SharedPreferences, role: Role, option: Int): Int {
        val value = option.coerceIn(0, ROLE_OPTION_COUNT - 1)
        prefs.edit().putInt(role.key, value).apply()
        return value
    }

    fun allRoleOptionKeys(): List<String> = roleKeys

    /** "All components follow global": remove all 12 per-component overrides. */
    fun resetRoleOptions(prefs: SharedPreferences): Int {
        val editor = prefs.edit()
        for (role in roles) editor.remove(role.key)
        editor.apply()
        return roles.size
    }

    // ---------------------------------------------------------------- resets

    /** `File(filesDir, "font")` exists (the sole availability test for the imported family). */
    fun hasCustomFont(filesDir: File): Boolean = File(filesDir, CUSTOM_FONT_FILE).isFile

    /** Deletes the imported font file; true when a file was actually removed. */
    fun deleteCustomFont(filesDir: File): Boolean {
        val file = File(filesDir, CUSTOM_FONT_FILE)
        return file.isFile && file.delete()
    }

    /** "Reset custom font": drop the imported file and return the family to bundled. */
    fun resetCustomFont(prefs: SharedPreferences, filesDir: File): Boolean {
        val deleted = deleteCustomFont(filesDir)
        prefs.edit().putInt(KEY_FAMILY, FAMILY_BUNDLED).apply()
        return deleted
    }

    /**
     * "Restore default fonts": clears the global family (`font`) and weight (`font.weight`)
     * only. Per-component overrides are deliberately kept; [resetRoleOptions] is the
     * dedicated "all components follow global" action.
     */
    fun restoreDefaults(prefs: SharedPreferences) {
        prefs.edit().remove(KEY_FAMILY).remove(KEY_WEIGHT).apply()
    }
}
