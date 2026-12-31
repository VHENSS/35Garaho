package zes.grh.garaho

/**
 * Pure-JVM helpers for the three keypad-first paths that used to depend on touch dialogs:
 *
 *  - App Drawer full-text search: trimmed query + the original name/reading/package matcher;
 *  - colour channel numeric entry: R/G/B 0..255 and Alpha 0..100 % (stored as 0..255);
 *  - third-party AppWidget provider picker: row labels and the allocated-ID cleanup guard.
 *
 * Kept free of Android imports so every bound and edge case is covered by plain JUnit.
 */
object DrawerSearchPolicy {
    /** Longest query accepted by the keypad text-entry page. */
    const val MAX_QUERY_LENGTH = 96

    fun normalize(raw: String): String = raw.trim()

    /**
     * The exact full-text rule the drawer has always used: a caseless substring match against
     * the app display name, its spoken reading and the package name. A blank query matches all.
     *
     * Because a physical keypad can only enter ASCII here, an ASCII query also tries Hepburn
     * Romaji against the reading/name. ReadingIndex stores Japanese readings as Hiragana, so
     * without this fallback a keypad user could not search "カメラ" by typing "kamera" (the
     * Chinese zip key already contains ASCII Pinyin and matches the plain reading path).
     */
    fun matches(query: String, name: String, reading: String, packageName: String): Boolean {
        val q = normalize(query)
        if (q.isEmpty()) return true
        if (name.contains(q, ignoreCase = true) ||
            reading.contains(q, ignoreCase = true) ||
            packageName.contains(q, ignoreCase = true)) return true
        // Only letter queries may take the Romaji fallback; digit/symbol queries (including
        // the reading's sort prefix) must keep their exact substring semantics.
        if (!q.all { it in 'a'..'z' || it in 'A'..'Z' || it == ' ' }) return false
        return SearchAndSort.kanaToRomaji(name).contains(q, ignoreCase = true) ||
            SearchAndSort.kanaToRomaji(reading).contains(q, ignoreCase = true)
    }
}

/**
 * A numeric colour channel exposed by [KeypadColorEditor]. RGB edit a 0..255 byte directly;
 * Alpha edits the user-facing 0..100 % value that the old dialog showed.
 */
enum class ColorChannel(val index: Int, val inputMax: Int) {
    RED(0, 255),
    GREEN(1, 255),
    BLUE(2, 255),
    ALPHA(3, 100);

    val range: IntRange get() = 0..inputMax
    val isAlpha: Boolean get() = this == ALPHA
    val title: String
        get() = when (this) {
            RED -> "R (0–255)"
            GREEN -> "G (0–255)"
            BLUE -> "B (0–255)"
            ALPHA -> "Alpha (0–100%)"
        }

    companion object {
        fun fromIndex(index: Int): ColorChannel? = values().firstOrNull { it.index == index }
    }
}

/** Immutable RGBA snapshot; keeps the commit rules pure and testable. */
data class ColorChannelValues(val r: Int, val g: Int, val b: Int, val a: Int)

object ColorChannelInput {
    private fun clamp8(value: Int): Int = value.coerceIn(0, 255)

    /** Value shown in the numeric page for [channel]: RGB byte, or the truncated 0..100 % alpha. */
    fun displayValue(channel: ColorChannel, values: ColorChannelValues): Int = when (channel) {
        ColorChannel.RED -> clamp8(values.r)
        ColorChannel.GREEN -> clamp8(values.g)
        ColorChannel.BLUE -> clamp8(values.b)
        ColorChannel.ALPHA -> (clamp8(values.a) * 100 / 255).coerceIn(0, 100)
    }

    /** Display format for the numeric page (percent sign only on the Alpha channel). */
    fun format(channel: ColorChannel, value: Int): String =
        if (channel.isAlpha) "${value.coerceIn(0, 100)}%"
        else value.coerceIn(0, 255).toString()

    /**
     * Applies a confirmed numeric value. RGB clamps to 0..255; Alpha accepts the displayed
     * 0..100 % and converts back with the same `value * 255 / 100` rule as the old dialog,
     * so stored ARGB bytes remain byte-for-byte compatible with existing colour settings.
     */
    fun updated(channel: ColorChannel, value: Int, current: ColorChannelValues): ColorChannelValues =
        when (channel) {
            ColorChannel.RED -> current.copy(r = clamp8(value))
            ColorChannel.GREEN -> current.copy(g = clamp8(value))
            ColorChannel.BLUE -> current.copy(b = clamp8(value))
            ColorChannel.ALPHA ->
                current.copy(a = (value.coerceIn(0, 100) * 255 / 100).coerceIn(0, 255))
        }
}

/** Pure helpers for the keypad third-party AppWidget provider picker. */
object WidgetProviderPickerModel {
    /**
     * Row label parity with the old picker: "App · Widget   (4 × 2)". Falls back to the
     * application/package label when a widget has no separate label, collapses duplicate
     * widget/app labels (many widgets reuse the app name), and never emits a dangling "·".
     */
    fun rowTitle(appLabel: String?, widgetLabel: String?, cols: Int, rows: Int): String {
        val app = appLabel?.trim().orEmpty()
        val widget = widgetLabel?.trim().orEmpty()
        val head = when {
            app.isEmpty() -> widget
            widget.isEmpty() || widget.equals(app, ignoreCase = true) -> app
            else -> "$app · $widget"
        }
        return if (head.isEmpty()) "($cols × $rows)" else "$head   ($cols × $rows)"
    }

    /** Stable identity used to de-duplicate providers across user profiles. */
    fun dedupeKey(profileKey: String, providerFlatten: String): String = "$profileKey:$providerFlatten"

    /**
     * A provider-row dismissal may only discard the allocated AppWidget ID when the user
     * did not pick a provider and that ID is still the pending one. A successful selection
     * (which starts the bind/configure flow) must never be deleted by a late dismiss callback.
     */
    fun shouldAbandonPendingWidget(
        picked: Boolean,
        appWidgetId: Int,
        pendingInMemory: Int,
        pendingInPrefs: Int
    ): Boolean = !picked && appWidgetId > 0 &&
        (pendingInMemory == appWidgetId || pendingInPrefs == appWidgetId)
}
