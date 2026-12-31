package zes.grh.core

import android.annotation.TargetApi
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Paint
import android.os.Build
import android.os.LocaleList
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import zes.grh.R
import java.util.Locale

/**
 * Single source of truth for 35Garaho's in-app language.
 *
 * The four Chinese choices are exact BCP-47 locales with both a script and a region:
 * `zh-Hans-CN`, `zh-Hant-TW`, `zh-Hant-HK` and `zh-Hant-MO`. They are built with
 * [Locale.Builder] instead of deriving a script-free `zh-TW`/`zh-HK`/`zh-MO`, so the
 * framework always picks the right regional glyph forms (and HK/MO never collapse to TW).
 *
 * The helper is deliberately Android-light: [Languages.canonicalTag] and [localeFor] only use
 * `java.util.Locale`, so they are covered by plain JVM unit tests. Android-only pieces live in
 * [Api24] (API 24+ `LocaleList`) and the API<24 `Configuration.setLocale` branch.
 *
 * No CJK font is bundled: VHENSSans is Latin-only, so regional Han glyphs always come from the
 * ROM's system font fallback. textLocale picks the right variant where the ROM ships one; on an
 * old ROM without region-specific Han subsets the system's default Han forms remain (the app
 * cannot and does not ship or swap CJK fonts).
 */
object Localization {
    const val PREFS: String = "desktop"
    const val LANG_KEY: String = "lang"

    /** Exact BCP-47 tags for the four Chinese variants, in language-picker order. */
    val regionalChinese: List<String> = listOf(
        "zh-Hans-CN", "zh-Hant-TW", "zh-Hant-HK", "zh-Hant-MO"
    )

    /** Canonical BCP-47 tag for a stored value; "" means follow system / unknown. */
    fun canonicalTag(raw: String): String = Languages.canonicalTag(raw)

    /**
     * Builds the exact locale for a stored tag. Chinese locales are constructed from
     * language + script + region (Locale.Builder); the remaining UI languages are plain tags.
     * Returns null for "follow system" and unknown values so callers fall back to resources.
     */
    fun localeFor(rawTag: String): Locale? {
        val tag = Languages.canonicalTag(rawTag)
        if (tag.isEmpty()) return null
        val chinese: Triple<String, String, String>? = when (tag) {
            "zh-Hans-CN" -> Triple("zh", "Hans", "CN")
            "zh-Hant-TW" -> Triple("zh", "Hant", "TW")
            "zh-Hant-HK" -> Triple("zh", "Hant", "HK")
            "zh-Hant-MO" -> Triple("zh", "Hant", "MO")
            else -> null
        }
        if (chinese != null) {
            return Locale.Builder()
                .setLanguage(chinese.first)
                .setScript(chinese.second)
                .setRegion(chinese.third)
                .build()
        }
        return Locale.forLanguageTag(tag).takeIf { it.language.isNotEmpty() }
    }

    /** Language currently stored for the app, normalised to an exact BCP-47 tag. */
    fun appTag(context: Context): String = Languages.canonicalTag(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LANG_KEY, "").orEmpty()
    )

    /** Resource id of the universal native endonym for a Chinese choice. */
    private fun languageNameRes(tag: String): Int? = when (Languages.canonicalTag(tag)) {
        "zh-Hans-CN" -> R.string.language_name_zh_hans_cn
        "zh-Hant-TW" -> R.string.language_name_zh_hant_tw
        "zh-Hant-HK" -> R.string.language_name_zh_hant_hk
        "zh-Hant-MO" -> R.string.language_name_zh_hant_mo
        else -> null
    }

    /**
     * Label for a language choice. Every option is a native endonym; the four Chinese choices
     * are universal native endonyms that are byte-for-byte identical in all 14
     * `garaho_language_names.xml` tables (`简体中文（中国大陆）`, `繁體中文（中國台灣）`,
     * `繁體中文（中國香港）`, `繁體中文（中國澳門）`). They are never translated into the UI
     * language; only the separate "Follow System" row uses the current locale's resources.
     */
    fun languageChoiceLabel(context: Context, choice: Languages.Choice): String {
        val res = languageNameRes(choice.tag) ?: return choice.label
        return runCatching { context.getString(res) }.getOrNull()?.takeIf { it.isNotBlank() } ?: choice.label
    }

    /** [Languages.appChoices] with the universal native-endonym labels from resources. */
    fun localizedLanguageChoices(context: Context): List<Languages.Choice> =
        Languages.appChoices.map { it.copy(label = languageChoiceLabel(context, it)) }

    /**
     * Text-shaping locale for one language option row / summary value. Each explicit tag keeps
     * its exact BCP-47 locale (Hans-CN, Hant-TW/HK/MO, ja, ko, ...) so a native endonym renders
     * with its own glyphs even when the UI language is English or Japanese. `null` means
     * Follow System / unknown, which inherits the window's current UI text locale.
     */
    fun choiceTextLocale(rawTag: String): Locale? = localeFor(rawTag)

    /**
     * Locale used for text shaping and font fallback in this window. The saved app tag wins
     * (so it always carries the Chinese script), then the Activity's configuration, then the
     * process locale.
     */
    fun textLocale(context: Context): Locale = textLocaleFor(
        appTag(context),
        configurationLocale(context.resources.configuration) ?: Locale.getDefault()
    )

    /**
     * Pure text-locale mapping: the exact saved tag wins (zh-MO -> zh-Hant-MO, never TW), and
     * "follow system"/unknown falls back to the window's current configuration locale.
     */
    fun textLocaleFor(rawTag: String, fallback: Locale): Locale = localeFor(rawTag) ?: fallback

    /** The device language, ignoring any in-app override (used when "follow system" is chosen). */
    fun systemLocale(): Locale {
        val config = Resources.getSystem().configuration
        return configurationLocale(config) ?: Locale.getDefault()
    }

    /**
     * Applies the chosen language to the process-wide text defaults. `Paint`/`TextPaint` (and
     * therefore every plain `TextView`) initialise their text locale from these defaults, so
     * this is what makes newly created controls and custom Canvas text pick regional glyphs
     * even before they receive an explicit textLocale. "Follow system" restores the device locale.
     */
    fun installProcessLocale(rawTag: String) {
        val locale = localeFor(rawTag) ?: systemLocale()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Api24.setDefault(locale)
        } else {
            Locale.setDefault(locale)
        }
    }

    /**
     * Wraps [base] with the app language for all API levels. API 24+ uses a one-element
     * [LocaleList] via `Configuration.setLocales`; API 21–23 falls back to
     * `Configuration.setLocale`. Returns [base] unchanged for "follow system".
     */
    @Suppress("DEPRECATION")
    fun wrap(base: Context, rawTag: String): Context {
        val locale = localeFor(rawTag) ?: return base
        val config = Configuration(base.resources.configuration)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Api24.apply(config, locale)
        } else {
            config.setLocale(locale)
        }
        return base.createConfigurationContext(config)
    }

    /** Recursively pins [TextView.textLocale] so regional Han glyph selection is deterministic. */
    fun applyTextLocale(root: View?, locale: Locale) {
        if (root == null) return
        if (root is TextView && root.textLocale != locale) root.textLocale = locale
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) applyTextLocale(root.getChildAt(i), locale)
        }
    }

    fun applyTextLocale(root: View?) {
        if (root != null) applyTextLocale(root, textLocale(root.context))
    }

    /** Pins a custom Canvas text paint to the app locale (no-op when already correct). */
    fun applyTextLocale(paint: Paint, locale: Locale) {
        if (paint.textLocale != locale) paint.textLocale = locale
    }

    @Suppress("DEPRECATION")
    private fun configurationLocale(config: Configuration): Locale? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) return Api24.first(config)
        return config.locale
    }

    /**
     * API 24+ calls are isolated in a nested class so old (API 21–23) ART verifiers never
     * resolve `android.os.LocaleList` while loading [Localization].
     */
    @TargetApi(Build.VERSION_CODES.N)
    private object Api24 {
        fun apply(config: Configuration, locale: Locale) {
            config.setLocales(LocaleList(locale))
        }

        fun setDefault(locale: Locale) {
            LocaleList.setDefault(LocaleList(locale))
        }

        fun first(config: Configuration): Locale? {
            val list = config.locales
            return if (list.isEmpty) null else list[0]
        }
    }
}
