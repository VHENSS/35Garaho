package zes.grh.garaho

import java.util.Locale

/**
 * Pure-JVM quick-select color preset catalog used across ALL color settings in 35Garaho
 * (Accent Color, Solid Wallpaper Color, Drawer Backdrop Color, Focus Color, Softkey Color,
 * Motion Mask Color, Lock Screen Colors, Clock Block Colors, etc.).
 *
 * Index 0 of [buildPalette] is ALWAYS the caller's built-in Default Color (explicitly marked
 * via [Preset.isDefault]), followed by curated MD2 & system neutral colors deduplicated by RGB.
 */
object ColorPresets {

    data class Preset(
        val id: String,
        val argb: Int,
        val isDefault: Boolean = false
    ) {
        fun hexRgb(): String = String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF)
    }

    /** Curated MD2 / system color swatches (opaque ARGB). */
    val CURATED: List<Preset> = listOf(
        Preset("md2_blue", 0xFF1A73E8.toInt()),
        Preset("steel_blue", 0xFF5482B8.toInt()),
        Preset("indigo", 0xFF3F51B5.toInt()),
        Preset("teal", 0xFF009688.toInt()),
        Preset("green", 0xFF2E7D32.toInt()),
        Preset("amber", 0xFFF9A825.toInt()),
        Preset("red", 0xFFD32F2F.toInt()),
        Preset("purple", 0xFF7B1FA2.toInt()),
        Preset("neutral_light", 0xFFF5F5F5.toInt()),
        Preset("neutral_mid", 0xFF757575.toInt()),
        Preset("neutral_dark", 0xFF2B2D30.toInt()),
        Preset("pure_white", 0xFFFFFFFF.toInt()),
        Preset("pure_black", 0xFF000000.toInt())
    )

    /**
     * Builds the ordered preset list for a specific color setting whose built-in default is
     * [defaultColor]. The built-in default is always placed first (`isDefault = true`); any
     * curated swatch with the exact same RGB is folded into index 0 (keeping its semantic id if
     * it matches) so the user never sees duplicate swatches.
     */
    fun buildPalette(defaultColor: Int): List<Preset> {
        val defOpaque = defaultColor or 0xFF000000.toInt()
        val defRgb = defOpaque and 0xFFFFFF
        val matched = CURATED.firstOrNull { (it.argb and 0xFFFFFF) == defRgb }
        val first = Preset(
            id = matched?.id ?: "default",
            argb = defOpaque,
            isDefault = true
        )
        val out = ArrayList<Preset>(CURATED.size + 1)
        out.add(first)
        for (p in CURATED) {
            if ((p.argb and 0xFFFFFF) != defRgb) out.add(p)
        }
        return out
    }

    /** Returns the index in [palette] matching [color]'s RGB, or -1 if custom. */
    fun indexOfColor(palette: List<Preset>, color: Int): Int {
        val rgb = color and 0xFFFFFF
        return palette.indexOfFirst { (it.argb and 0xFFFFFF) == rgb }
    }

    /** Steps cleanly across [palette] (wrapping around ends). */
    fun stepPreset(palette: List<Preset>, currentColor: Int, dir: Int): Preset {
        if (palette.isEmpty()) return Preset("default", currentColor or 0xFF000000.toInt(), isDefault = true)
        val idx = indexOfColor(palette, currentColor)
        val next = if (idx < 0) {
            if (dir >= 0) 0 else palette.lastIndex
        } else {
            ((idx + dir) % palette.size + palette.size) % palette.size
        }
        return palette[next]
    }

    /** Resource-backed localized human name for a preset id across all 14 locales. */
    fun labelRes(id: String): Int = when (id) {
        "default" -> zes.grh.R.string.gui_color_default
        "md2_blue" -> zes.grh.R.string.gui_color_md2_blue
        "steel_blue" -> zes.grh.R.string.gui_color_steel_blue
        "indigo" -> zes.grh.R.string.gui_color_indigo
        "teal" -> zes.grh.R.string.gui_color_teal
        "green" -> zes.grh.R.string.gui_color_green
        "amber" -> zes.grh.R.string.gui_color_amber
        "red" -> zes.grh.R.string.gui_color_red
        "purple" -> zes.grh.R.string.gui_color_purple
        "neutral_light" -> zes.grh.R.string.gui_color_neutral_light
        "neutral_mid" -> zes.grh.R.string.gui_color_neutral_mid
        "neutral_dark" -> zes.grh.R.string.gui_color_neutral_dark
        "pure_white" -> zes.grh.R.string.gui_color_pure_white
        "pure_black" -> zes.grh.R.string.gui_color_pure_black
        else -> zes.grh.R.string.gui_color_custom
    }

    fun label(context: android.content.Context, id: String): String = context.getString(labelRes(id))

    fun displayOption(context: android.content.Context, preset: Preset): String {
        val baseName = label(context, preset.id)
        val defTag = if (preset.isDefault && preset.id != "default") {
            context.getString(zes.grh.R.string.gui_color_default_tag)
        } else ""
        return "$baseName$defTag  ${preset.hexRgb()}"
    }

    /** Pure-JVM fallback name for unit tests without Android Context. */
    fun label(id: String, lang: String): String = when (id) {
        "default" -> when (lang) { "ja" -> "既定色"; "zh" -> "默认颜色"; else -> "Default" }
        "md2_blue" -> when (lang) { "ja" -> "ブルー"; "zh" -> "标准蓝"; else -> "Blue" }
        "steel_blue" -> when (lang) { "ja" -> "スチールブルー"; "zh" -> "钢青蓝"; else -> "Steel Blue" }
        "indigo" -> when (lang) { "ja" -> "インディゴ"; "zh" -> "靛蓝"; else -> "Indigo" }
        "teal" -> when (lang) { "ja" -> "ティール"; "zh" -> "青绿"; else -> "Teal" }
        "green" -> when (lang) { "ja" -> "グリーン"; "zh" -> "翠绿"; else -> "Green" }
        "amber" -> when (lang) { "ja" -> "アンバー"; "zh" -> "琥珀黄"; else -> "Amber" }
        "red" -> when (lang) { "ja" -> "レッド"; "zh" -> "朱红"; else -> "Red" }
        "purple" -> when (lang) { "ja" -> "パープル"; "zh" -> "深紫"; else -> "Purple" }
        "neutral_light" -> when (lang) { "ja" -> "ライトグレー"; "zh" -> "浅中性灰"; else -> "Light Grey" }
        "neutral_mid" -> when (lang) { "ja" -> "ミディアムグレー"; "zh" -> "中性灰"; else -> "Neutral Grey" }
        "neutral_dark" -> when (lang) { "ja" -> "ダークグレー"; "zh" -> "深中性灰"; else -> "Dark Grey" }
        "pure_white" -> when (lang) { "ja" -> "ホワイト"; "zh" -> "纯白"; else -> "Pure White" }
        "pure_black" -> when (lang) { "ja" -> "ブラック"; "zh" -> "纯黑"; else -> "Pure Black" }
        else -> when (lang) { "ja" -> "カスタム"; "zh" -> "自定义"; else -> "Custom" }
    }

    /** Formats a preset entry with an explicit Default marker on index 0. */
    fun displayOption(preset: Preset, lang: String): String {
        val baseName = label(preset.id, lang)
        val defTag = if (preset.isDefault && preset.id != "default") {
            when (lang) { "ja" -> " (既定)"; "zh" -> " (默认)"; else -> " (Default)" }
        } else ""
        return "$baseName$defTag  ${preset.hexRgb()}"
    }
}
