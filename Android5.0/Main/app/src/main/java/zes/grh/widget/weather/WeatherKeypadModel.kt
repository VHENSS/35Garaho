package zes.grh.widget.weather

import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetSize
import java.util.Locale

/**
 * Pure-JVM model behind the keypad-first [WeatherEditor]: the single-column row inventory,
 * D-pad navigation arithmetic, draft validation and the keypad text-entry state machine.
 *
 * Nothing in this file touches Android. The Android layer only renders the rows and routes
 * physical keys into these rules, so the full 6-source Weather capability set and the
 * Save/Cancel draft contract can be unit-tested without an emulator.
 */
internal enum class WeatherEditorRow {
    SOURCE, AREA, CITY, SEARCH, GPS, HOST, URL, HEADERS, KEY,
    FIELD_TEMP, FIELD_DESC, FIELD_HIGH, FIELD_LOW, FIELD_HUMID, FIELD_PRECIP, FIELD_WIND,
    SIZE, LAYOUT, HIDE_ELEMENT, ADD_ELEMENT, RESTORE_ELEMENTS,
    REFRESH, TEST, CLEAR, SAVE, CANCEL;

    val isMappingField: Boolean
        get() = mappingIndex >= 0

    val isTextField: Boolean
        get() = this == CITY || this == HOST || this == URL || this == HEADERS || this == KEY || isMappingField

    /** Index into `R.array.wx_fields`, or -1 when this row is not a custom JSONPath field. */
    val mappingIndex: Int
        get() = when (this) {
            FIELD_TEMP -> 0
            FIELD_DESC -> 1
            FIELD_HIGH -> 2
            FIELD_LOW -> 3
            FIELD_HUMID -> 4
            FIELD_PRECIP -> 5
            FIELD_WIND -> 6
            else -> -1
        }

    companion object {
        val mappingRows: List<WeatherEditorRow> = listOf(
            FIELD_TEMP, FIELD_DESC, FIELD_HIGH, FIELD_LOW, FIELD_HUMID, FIELD_PRECIP, FIELD_WIND
        )

        fun mapping(index: Int): WeatherEditorRow = mappingRows.getOrElse(index) { FIELD_TEMP }
    }
}

/** Visual grouping above the single-column rows. ACTIONS has no header. */
internal enum class WeatherEditorSection { CONNECTION, CUSTOM_JSON, LAYOUT, ELEMENTS, ACTIONS }

/** Input snapshot for [WeatherKeypadModel.validate]. Every text value is already trimmed. */
internal data class WeatherDraftInput(
    val source: Source,
    val name: String,
    val chosen: Place?,
    val region: String,
    val language: String,
    val key: String,
    val host: String,
    val url: String,
    val headers: String,
    val paths: List<String>,
    val fallbackPlace: Place,
    val fallbackTitle: String
)

/** Outcome of [WeatherKeypadModel.validate]; mirrors the old draft() side-effect branches. */
internal sealed class WeatherDraftResult {
    data class Ready(val query: Query) : WeatherDraftResult()

    /** The old `bad(view)` branch: select/annotate this row with R.string.wx_bad. */
    data class Invalid(val row: WeatherEditorRow) : WeatherDraftResult()

    /** JMA with no region chosen: fetch the area list and open its picker. */
    object NeedAreas : WeatherDraftResult()

    /** A city/coordinate text must be resolved through manual coordinates or city search. */
    object NeedSearch : WeatherDraftResult()
}

internal object WeatherKeypadModel {
    private val keyRequiredSources = setOf(Source.SENIVERSE, Source.OPEN_WEATHER, Source.QWEATHER)
    private val hostPattern = Regex("[A-Za-z0-9.-]+")

    fun usesKey(source: Source): Boolean = source != Source.OPEN && source != Source.JMA

    /** Same ordered capability set as the old WeatherEditor.rebuild() form. */
    fun rowsFor(source: Source): List<WeatherEditorRow> {
        val rows = ArrayList<WeatherEditorRow>(24)
        rows.add(WeatherEditorRow.SOURCE)
        if (source == Source.JMA) {
            rows.add(WeatherEditorRow.AREA)
            rows.add(WeatherEditorRow.GPS)
        } else {
            rows.add(WeatherEditorRow.CITY)
            rows.add(WeatherEditorRow.SEARCH)
            rows.add(WeatherEditorRow.GPS)
        }
        if (source == Source.QWEATHER) rows.add(WeatherEditorRow.HOST)
        if (source == Source.CUSTOM) {
            rows.add(WeatherEditorRow.URL)
            rows.add(WeatherEditorRow.HEADERS)
        }
        if (usesKey(source)) rows.add(WeatherEditorRow.KEY)
        if (source == Source.CUSTOM) rows.addAll(WeatherEditorRow.mappingRows)
        rows.add(WeatherEditorRow.SIZE)
        rows.add(WeatherEditorRow.LAYOUT)
        rows.add(WeatherEditorRow.HIDE_ELEMENT)
        rows.add(WeatherEditorRow.ADD_ELEMENT)
        rows.add(WeatherEditorRow.RESTORE_ELEMENTS)
        rows.add(WeatherEditorRow.REFRESH)
        rows.add(WeatherEditorRow.TEST)
        rows.add(WeatherEditorRow.CLEAR)
        rows.add(WeatherEditorRow.SAVE)
        rows.add(WeatherEditorRow.CANCEL)
        return rows
    }

    fun sectionFor(row: WeatherEditorRow): WeatherEditorSection = when {
        row.isMappingField -> WeatherEditorSection.CUSTOM_JSON
        row == WeatherEditorRow.SIZE || row == WeatherEditorRow.LAYOUT -> WeatherEditorSection.LAYOUT
        row == WeatherEditorRow.HIDE_ELEMENT || row == WeatherEditorRow.ADD_ELEMENT ||
            row == WeatherEditorRow.RESTORE_ELEMENTS -> WeatherEditorSection.ELEMENTS
        row == WeatherEditorRow.REFRESH || row == WeatherEditorRow.TEST || row == WeatherEditorRow.CLEAR ||
            row == WeatherEditorRow.SAVE || row == WeatherEditorRow.CANCEL -> WeatherEditorSection.ACTIONS
        else -> WeatherEditorSection.CONNECTION
    }

    /** Wrap-around index arithmetic used by rows, sources, sizes, layouts and refresh presets. */
    fun wrap(index: Int, delta: Int, count: Int): Int {
        if (count <= 0) return 0
        return ((index + delta) % count + count) % count
    }

    fun nextSource(current: Source, delta: Int): Source {
        val values = Source.values()
        return values[wrap(values.indexOf(current), delta, values.size)]
    }

    fun nextSize(current: WidgetSize, delta: Int): WidgetSize {
        val values = WidgetSize.values()
        return values[wrap(values.indexOf(current), delta, values.size)]
    }

    fun nextLayout(current: WidgetLayoutMode, delta: Int): WidgetLayoutMode {
        val values = WidgetLayoutMode.values()
        return values[wrap(values.indexOf(current), delta, values.size)]
    }

    fun nextInterval(current: Int, delta: Int, intervals: IntArray): Int {
        if (intervals.isEmpty()) return current
        val found = intervals.indexOf(current)
        val base = if (found >= 0) found else 0
        return intervals[wrap(base, delta, intervals.size)]
    }

    fun intervalIndex(current: Int, intervals: IntArray): Int {
        val found = intervals.indexOf(current)
        return if (found >= 0) found else 0
    }

    /**
     * The old `manual()` helper: "lat, lon" (ASCII or full-width comma) becomes a Place whose
     * name is the formatted coordinate pair. Out-of-range values are rejected.
     */
    fun manualPlace(text: String): Place? {
        val values = text.replace('，', ',').split(',')
        if (values.size != 2) return null
        val lat = values[0].trim().toDoubleOrNull() ?: return null
        val lon = values[1].trim().toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return Place(String.format(Locale.US, "%.2f, %.2f", lat, lon), lat, lon, "")
    }

    /** Custom JSON may omit the coordinates unless its URL or headers reference them. */
    fun needsPosition(source: Source, url: String, headers: String): Boolean =
        source != Source.CUSTOM || "{lat}" in url || "{lon}" in url || "{lat}" in headers || "{lon}" in headers

    /**
     * The full validation contract of the old `draft()` (field order and messages included).
     * Side-effecting branches are returned as [WeatherDraftResult.NeedAreas] /
     * [WeatherDraftResult.NeedSearch] so the Android layer can trigger the same picker.
     */
    fun validate(input: WeatherDraftInput): WeatherDraftResult {
        val source = input.source
        if (source == Source.JMA) {
            if (input.region.isBlank()) return WeatherDraftResult.NeedAreas
            return WeatherDraftResult.Ready(
                Query(
                    source = source,
                    place = input.chosen ?: input.fallbackPlace,
                    jmaCode = input.region,
                    language = input.language,
                    key = input.key,
                    host = input.host,
                    url = input.url,
                    headers = input.headers,
                    paths = input.paths
                )
            )
        }
        var place = input.chosen
        if (place?.name != input.name) place = manualPlace(input.name)
        val needsPosition = needsPosition(source, input.url, input.headers)
        if (place == null && needsPosition) {
            if (input.name.isBlank()) return WeatherDraftResult.Invalid(WeatherEditorRow.CITY)
            return WeatherDraftResult.NeedSearch
        }
        if (source == Source.CUSTOM) {
            if (!input.url.startsWith("https://") || input.url.substringAfter("https://").isBlank()) {
                return WeatherDraftResult.Invalid(WeatherEditorRow.URL)
            }
            if (input.paths.firstOrNull().orEmpty().isEmpty()) {
                return WeatherDraftResult.Invalid(WeatherEditorRow.FIELD_TEMP)
            }
            if (input.headers.lines().any { it.isNotBlank() && ':' !in it }) {
                return WeatherDraftResult.Invalid(WeatherEditorRow.HEADERS)
            }
            if (input.name.isEmpty() && ("{city}" in input.url || "{city}" in input.headers)) {
                return WeatherDraftResult.Invalid(WeatherEditorRow.CITY)
            }
            if (("{key}" in input.url || "{key}" in input.headers) && input.key.isBlank()) {
                return WeatherDraftResult.Invalid(WeatherEditorRow.KEY)
            }
            if (place == null) place = Place(input.name.ifBlank { input.fallbackTitle }, 0.0, 0.0, "")
        }
        if (source == Source.QWEATHER &&
            !input.host.removePrefix("https://").trimEnd('/').matches(hostPattern)
        ) {
            return WeatherDraftResult.Invalid(WeatherEditorRow.HOST)
        }
        if (input.key.isEmpty() && source in keyRequiredSources) {
            return WeatherDraftResult.Invalid(WeatherEditorRow.KEY)
        }
        return WeatherDraftResult.Ready(
            Query(
                source = source,
                place = place ?: input.fallbackPlace,
                jmaCode = input.region,
                language = input.language,
                key = input.key,
                host = input.host,
                url = input.url,
                headers = input.headers,
                paths = input.paths
            )
        )
    }

    /**
     * The summary + forecast block shown after "Test and preview". Kept here so the exact
     * formatting contract (temperature fallback, description fallback to wx_skies, highs/lows,
     * feels/humidity and 5-day forecast lines) is unit-tested.
     */
    fun reportSummary(
        report: Report,
        conditions: List<String>,
        forecastOnly: String,
        feelsLabel: String,
        humidLabel: String
    ): String {
        fun skyName(sky: Sky): String = conditions.getOrElse(sky.ordinal) { "" }
        val text = listOfNotNull(
            report.city,
            report.temp?.let { "$it°C" } ?: forecastOnly,
            report.description.ifBlank { skyName(report.sky) },
            highs(report.high, report.low).takeIf { it.isNotBlank() },
            report.feels?.let { "$feelsLabel $it°" },
            report.humidity?.let { "$humidLabel $it%" }
        ).joinToString("  ·  ")
        val forecast = report.days.joinToString("\n") {
            it.date + "   " + skyName(it.sky) + "   " + it.range
        }
        return if (forecast.isBlank()) text else text + "\n" + forecast
    }

    /** Text-entry character sets. Every ASCII character needed by URLs/JSONPath/headers is reachable. */
    enum class TextMode(val label: String, val palette: String) {
        LOWER("abc", "abcdefghijklmnopqrstuvwxyz0123456789 .-_/:@?&=+%#~,;'\"()[]{}<>\\|!\$^*`"),
        UPPER("ABC", "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 .-_/:@?&=+%#~,;'\"()[]{}<>\\|!\$^*`"),
        DIGITS("123", "0123456789.-+/: _,;"),
        SYMBOLS("#+=", " .,:;/\\-_()[]{}@&=+%#?\"'<>~`!\$^*|");

        fun next(delta: Int): TextMode {
            val all = values()
            return all[((ordinal + delta) % all.size + all.size) % all.size]
        }
    }

    /** Classic phone-keypad groups used to jump the pending character quickly. */
    fun digitGroup(mode: TextMode, digit: Int): String = when (mode) {
        TextMode.LOWER -> when (digit) {
            1 -> ".,?!'-_"
            2 -> "abc"
            3 -> "def"
            4 -> "ghi"
            5 -> "jkl"
            6 -> "mno"
            7 -> "pqrs"
            8 -> "tuv"
            9 -> "wxyz"
            0 -> " "
            else -> ""
        }
        TextMode.UPPER -> when (digit) {
            1 -> ".,?!'-_"
            2 -> "ABC"
            3 -> "DEF"
            4 -> "GHI"
            5 -> "JKL"
            6 -> "MNO"
            7 -> "PQRS"
            8 -> "TUV"
            9 -> "WXYZ"
            0 -> " "
            else -> ""
        }
        TextMode.DIGITS -> ""
        TextMode.SYMBOLS -> when (digit) {
            1 -> " .,:;'-"
            2 -> "_/\\@"
            3 -> "?&=+"
            4 -> "%#~`"
            5 -> "()[]"
            6 -> "{}<>"
            7 -> "|^\$*"
            8 -> "!\""
            else -> ""
        }
    }
}

/**
 * Deterministic keypad text-entry state used by the Weather text subpage.
 *
 * `cursor` is the insertion point (0..text.length) and `pending` is the character currently
 * shown in brackets at that point. D-pad Up/Down selects or cycles the pending character,
 * digit keys jump through phone-keypad groups (or insert directly in 123 mode), Right commits
 * the pending character (or advances the cursor), Left moves the cursor, # deletes, * clears,
 * and OK commits the pending character and applies the text. Touch/IME edits call
 * [updateFromText] so both input paths share the same buffer.
 */
internal class WeatherKeypadTextModel(initial: String, val maxLength: Int) {
    var text: String = initial.take(maxLength)
        private set
    var cursor: Int = text.length
        private set
    var mode: WeatherKeypadModel.TextMode = WeatherKeypadModel.TextMode.LOWER
        private set
    var pending: Char? = null
        private set
    private var pendingDigit: Int? = null

    val atLimit: Boolean get() = text.length >= maxLength

    fun moveLeft(): Boolean {
        pending = null
        pendingDigit = null
        if (cursor <= 0) return false
        cursor -= 1
        return true
    }

    /** Commits the pending character when present; otherwise advances the cursor. */
    fun moveRight(): Boolean {
        if (pending != null) return commitPending()
        if (cursor >= text.length) return false
        cursor += 1
        return true
    }

    /** D-pad Up (-1) / Down (+1): select or cycle the character to insert at the cursor. */
    fun step(delta: Int): Boolean {
        if (delta == 0) return false
        val palette = mode.palette
        if (palette.isEmpty() || atLimit) return false
        val current = pending
        if (current == null) {
            pending = if (delta > 0) palette[0] else palette[palette.lastIndex]
        } else {
            val found = palette.indexOf(current)
            val index = when {
                found >= 0 -> found
                delta > 0 -> 0
                else -> palette.lastIndex
            }
            pending = palette[WeatherKeypadModel.wrap(index, delta, palette.length)]
        }
        pendingDigit = null
        return true
    }

    /**
     * Digit keys: in 123 mode the digit is inserted directly; in every other mode the digit
     * selects the first character of its phone-keypad group and repeated presses cycle it.
     */
    fun tapDigit(digit: Int): Boolean {
        if (digit !in 0..9) return false
        if (mode == WeatherKeypadModel.TextMode.DIGITS) {
            if (atLimit) return false
            text = text.substring(0, cursor) + ('0'.code + digit).toChar() + text.substring(cursor)
            cursor += 1
            pending = null
            pendingDigit = null
            return true
        }
        if (atLimit) return false
        val group = WeatherKeypadModel.digitGroup(mode, digit)
        if (group.isEmpty()) return false
        val current = pending
        if (current != null && pendingDigit == digit) {
            val index = group.indexOf(current)
            pending = group[(index + 1) % group.length]
        } else {
            pending = group[0]
            pendingDigit = digit
        }
        return true
    }

    /** Inserts the pending character at the cursor. */
    fun commitPending(): Boolean {
        val next = pending ?: return false
        if (atLimit) {
            pending = null
            pendingDigit = null
            return false
        }
        text = text.substring(0, cursor) + next + text.substring(cursor)
        cursor += 1
        pending = null
        pendingDigit = null
        return true
    }

    /** # / Delete: removes the pending candidate or the character before the cursor. */
    fun backspace(): Boolean {
        if (pending != null) {
            pending = null
            pendingDigit = null
            return true
        }
        if (cursor <= 0) return false
        text = text.substring(0, cursor - 1) + text.substring(cursor)
        cursor -= 1
        return true
    }

    fun clear(): Boolean {
        if (text.isEmpty() && pending == null) return false
        text = ""
        cursor = 0
        pending = null
        pendingDigit = null
        return true
    }

    fun cycleMode(delta: Int = 1): Boolean {
        mode = mode.next(delta)
        pending = null
        pendingDigit = null
        return true
    }

    /** OK / Apply: commit a pending candidate and return the final text. */
    fun apply(): String {
        commitPending()
        return text
    }

    /** Mirrors an EditText/IME edit back into the shared buffer. */
    fun updateFromText(value: String, selection: Int) {
        text = value.take(maxLength)
        cursor = selection.coerceIn(0, text.length)
        pending = null
        pendingDigit = null
    }

    /**
     * Text preview with the insertion point: a pending candidate shown as `[c]`, otherwise a
     * caret glyph at the cursor. Password fields mask the committed text with bullets.
     */
    fun preview(mask: Boolean = false): String {
        val before = text.substring(0, cursor)
        val after = text.substring(cursor)
        val shownBefore = if (mask) "•".repeat(before.length) else before
        val shownAfter = if (mask) "•".repeat(after.length) else after
        val marker = pending?.let { "[$it]" } ?: "▌"
        return shownBefore + marker + shownAfter
    }
}
