package zes.grh.core

/**
 * Language choices shown for the app and for an individual calendar widget.
 *
 * Chinese choices use exact BCP-47 tags with script + region (`zh-Hans-CN`, `zh-Hant-TW`,
 * `zh-Hant-HK`, `zh-Hant-MO`) so the framework can never collapse Hong Kong or Macau into a
 * generic Traditional Chinese/Taiwan locale. Stores are normalised through [canonicalTag],
 * which also accepts the legacy `zh-CN` / `zh-TW` / `zh-HK` / `zh-MO` values from older
 * backups and preferences. The function only uses `java.util.Locale`-free string logic, so it
 * is covered by plain JVM unit tests.
 */
object Languages {
    data class Choice(val tag:String, val label:String)

    /**
     * Ordered so the most used choices are easy to reach. Every label is a native endonym.
     *
     * The four Chinese choices are **universal native endonyms**, identical in all 14 UI
     * locales and in each locale's `garaho_language_names.xml`: the option always names itself
     * in its own script (`简体中文（中国大陆）`, `繁體中文（中國台灣）`, `繁體中文（中國香港）`,
     * `繁體中文（中國澳門）`) and is never translated into English/Japanese/etc. Only the
     * separate "Follow System" row is localized per UI locale. The script+region tags keep
     * HK/MO glyph selection distinct from TW.
     */
    val appChoices:List<Choice> = listOf(
        Choice("zh-Hans-CN","简体中文（中国大陆）"),
        Choice("zh-Hant-TW","繁體中文（中國台灣）"),
        Choice("zh-Hant-HK","繁體中文（中國香港）"),
        Choice("zh-Hant-MO","繁體中文（中國澳門）"),
        Choice("en","English"),
        Choice("ja","日本語"),
        Choice("ko","한국어"),
        Choice("de","Deutsch"),
        Choice("fr","Français"),
        Choice("es","Español"),
        Choice("ru","Русский"),
        Choice("vi","Tiếng Việt"),
        Choice("ug","ئۇيغۇرچە"),
        Choice("mn","Монгол")
    )
    val tags:List<String> get() = appChoices.map { it.tag }
    const val CALENDAR_KEY="widgets.calendar.lang"

    /** Script-free Chinese tags persisted by builds before the exact-BCP-47 migration. */
    val legacyTags:Set<String> = setOf("zh-CN","zh-TW","zh-HK","zh-MO")

    /**
     * Normalises a stored language value to one of the 14 exact tags.
     * Returns "" for "follow system", empty input, or unknown values.
     */
    fun canonicalTag(raw:String):String {
        val t = raw.trim().replace('_','-')
        if(t.isEmpty()) return ""
        appChoices.firstOrNull { it.tag.equals(t, ignoreCase = true) }?.let { return it.tag }
        return when(t.lowercase()) {
            "zh-cn","zh-hans" -> "zh-Hans-CN"
            "zh-tw","zh-hant" -> "zh-Hant-TW"
            "zh-hk" -> "zh-Hant-HK"
            "zh-mo" -> "zh-Hant-MO"
            else -> ""
        }
    }

    /** True for both canonical tags and legacy Chinese aliases (used by backup validation). */
    fun isKnownTag(raw:String):Boolean = canonicalTag(raw).isNotEmpty()

    /**
     * Native endonym for a stored explicit language tag (canonical or legacy), or null when
     * the value means "Follow System" / is unknown. Used for the Settings language summary and
     * the language picker, where Chinese endonyms are never localized into the UI language.
     */
    fun endonymForTag(raw:String):String? {
        val tag = canonicalTag(raw)
        if(tag.isEmpty()) return null
        return appChoices.firstOrNull { it.tag == tag }?.label
    }

    /**
     * Picker row index for a saved language value: 0 = "Follow system", 1..14 = [appChoices]
     * order. Legacy `zh-CN/TW/HK/MO` values map to their canonical row, and unknown/empty
     * values highlight "Follow system". Used by the language picker to seed the highlight on
     * the active explicit locale when it is reopened.
     */
    fun languagePickerIndex(raw:String):Int {
        val tag = canonicalTag(raw)
        if(tag.isEmpty()) return 0
        val i = tags.indexOf(tag)
        return if(i < 0) 0 else i + 1
    }
}
