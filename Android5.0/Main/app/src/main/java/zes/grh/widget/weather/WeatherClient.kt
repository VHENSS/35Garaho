package zes.grh.widget.weather

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs

internal class HttpStatus(val code: Int) : IOException()

internal fun interface WeatherGet {
    fun get(url: String, headers: Map<String, String>): String
}

/** Decompressed response cap shared by the real HTTP transport and fake-transport tests. */
internal const val WEATHER_RESPONSE_LIMIT_BYTES = 2 * 1024 * 1024

internal class WeatherResponseTooLargeException(limit: Int = WEATHER_RESPONSE_LIMIT_BYTES) :
    IOException("Weather response exceeded $limit bytes")

/** A polite-gate block. Carries the remaining wait so callers can re-schedule without failing. */
internal class WeatherThrottledException(val waitMs: Long) :
    IOException("Weather request paused for $waitMs ms")

/**
 * Read a decompressed weather body while enforcing the 2 MB cap on bytes actually read.
 * Never reads unbounded input and never truncates a valid body.
 */
internal fun readWeatherBody(input: InputStream, limit: Int = WEATHER_RESPONSE_LIMIT_BYTES): String {
    val data = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (data.size() + count > limit) throw WeatherResponseTooLargeException(limit)
        data.write(buffer, 0, count)
    }
    return data.toString("UTF-8")
}

/**
 * Per-provider polite gate: a minimum gap between requests plus an exponential failure
 * cooldown (base, 2×, 4× … capped). A user-initiated retry passes `manual = true` and
 * bypasses the wait exactly once. State can be persisted through [load]/[save] (the app
 * stores it in weather_cache, which is never backed up).
 */
internal class WeatherRequestGate(
    private val minGapMs: Long = 2_000L,
    private val baseCooldownMs: Long = 30_000L,
    private val maxCooldownMs: Long = 10 * 60_000L,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val load: (String) -> String? = { null },
    private val save: (String, String) -> Unit = { _, _ -> }
) {
    private data class State(
        val lastAttempt: Long = Long.MIN_VALUE,
        val failures: Int = 0,
        val blockedUntil: Long = 0L
    )

    /** In-memory authority for this gate instance; [load]/[save] persist it across clients. */
    private val memory = HashMap<String, State>()

    private fun read(provider: String): State {
        memory[provider]?.let { return it }
        val raw = runCatching { load(provider) }.getOrNull().orEmpty()
        val parts = raw.split(',')
        val state = if (parts.size != 3) State() else State(
            parts[0].toLongOrNull() ?: Long.MIN_VALUE,
            parts[1].toIntOrNull() ?: 0,
            parts[2].toLongOrNull() ?: 0L
        )
        memory[provider] = state
        return state
    }

    private fun write(provider: String, state: State) {
        memory[provider] = state
        runCatching { save(provider, "${state.lastAttempt},${state.failures},${state.blockedUntil}") }
    }

    private fun waitFor(state: State, now: Long): Long {
        val gap = if (state.lastAttempt == Long.MIN_VALUE) 0L
        else (state.lastAttempt + minGapMs - now).coerceAtLeast(0L)
        val cooldown = (state.blockedUntil - now).coerceAtLeast(0L)
        return maxOf(gap, cooldown)
    }

    /** Remaining wait for the provider at the current clock instant. */
    fun waitMs(provider: String): Long = waitFor(read(provider), clock())

    /** Returns null when the request may proceed, otherwise the remaining wait in ms. */
    fun check(provider: String, manual: Boolean = false): Long? {
        if (manual) return null
        return waitMs(provider).takeIf { it > 0L }
    }

    fun onAttempt(provider: String) {
        val state = read(provider)
        write(provider, state.copy(lastAttempt = clock()))
    }

    fun onSuccess(provider: String) {
        val state = read(provider)
        write(provider, State(state.lastAttempt, 0, 0L))
    }

    fun onFailure(provider: String) {
        val state = read(provider)
        val failures = (state.failures + 1).coerceAtMost(30)
        var cooldown = baseCooldownMs.coerceAtLeast(0L)
        repeat((failures - 1).coerceAtMost(20)) {
            cooldown = if (cooldown >= maxCooldownMs) maxCooldownMs else (cooldown * 2).coerceAtMost(maxCooldownMs)
        }
        if (maxCooldownMs > 0L) cooldown = cooldown.coerceAtMost(maxCooldownMs) else cooldown = 0L
        write(provider, State(state.lastAttempt, failures, clock() + cooldown))
    }
}

/** No redirects with user-supplied credentials. Limit decompressed input on older tablets. */
internal class WeatherHttp : WeatherGet {
    override fun get(url: String, headers: Map<String, String>): String {
        require(url.length <= 8192)
        val address = URL(url)
        require(address.protocol == "https" && address.host.isNotBlank() && address.userInfo == null)
        val connection = address.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 8500
            connection.readTimeout = 10000
            connection.setRequestProperty("User-Agent", "35Garaho/" + zes.grh.BuildConfig.VERSION_NAME + " (zes.grh; Android)")
            connection.setRequestProperty("Accept-Encoding", "gzip")
            for ((name, value) in headers) {
                require(name.matches(Regex("[A-Za-z0-9_-]+")) && '\n' !in value && '\r' !in value)
                connection.setRequestProperty(name, value)
            }
            val status = connection.responseCode
            if (status == 304) throw HttpStatus(304)
            if (status !in 200..299) throw HttpStatus(status)
            lastModified = connection.getHeaderField("Last-Modified")
            return connection.inputStream.use { raw ->
                if ("gzip".equals(connection.contentEncoding, true)) {
                    GZIPInputStream(raw).use { readWeatherBody(it) }
                } else {
                    readWeatherBody(raw)
                }
            }
        } finally {
            connection.disconnect()
        }
    }
    /** Last-Modified of the most recent 200 response; null otherwise (kept volatile for IO reads). */
    @Volatile var lastModified: String? = null
}

/** Blocking operations. Called only inside Dispatchers.IO. */
internal class WeatherClient(
    private val cachePrefs: android.content.SharedPreferences? = null,
    gate: WeatherRequestGate? = null,
    private val transport: WeatherGet = WeatherHttp()
) {
    private val gate: WeatherRequestGate = gate ?: WeatherRequestGate(
        load = { provider -> cachePrefs?.getString("gate.$provider", null) },
        save = { provider, value -> cachePrefs?.edit()?.putString("gate.$provider", value)?.apply() }
    )
    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun coord(x: Double) = String.format(Locale.US, "%.4f", x)

    private fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        require(url.length <= 8192)
        val body = transport.get(url, headers)
        if (body.toByteArray(Charsets.UTF_8).size > WEATHER_RESPONSE_LIMIT_BYTES) {
            throw WeatherResponseTooLargeException()
        }
        return body
    }

    private fun request(url: String, headers: Map<String, String> = emptyMap()) =
        JSONObject(get(url, headers))

    /** Only official HTTPS JMA endpoints may be used for the JMA relay. */
    private fun jmaGet(url: String): String {
        require(JmaEndpoints.isOfficial(url)) { "Not an official JMA endpoint" }
        return get(url)
    }

    fun cities(phrase: String, language: String): List<Place> {
        require(phrase.isNotBlank())
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=" + encode(phrase.trim()) +
            "&count=12&language=$language&format=json"
        return request(url).optJSONArray("results")?.objects()?.map {
            val name = it.getString("name")
            val label = listOf(name, it.optString("admin1"), it.optString("country")).filter { s -> s.isNotBlank() }
                .distinct().joinToString(" · ")
            Place(name, it.getDouble("latitude"), it.getDouble("longitude"), it.optString("timezone"), label,
                it.optString("country_code"))
        }?.toList().orEmpty()
    }

    /**
     * Official JMA area master (area.json). When the network is unavailable the bundled
     * 58-office table derived from that same official file is used instead of an online
     * third-party geocoder; its names/codes are documented in [JmaAreas].
     */
    fun regions(language: String): List<Pair<String, String>> {
        val fetched = runCatching {
            val offices = request(JmaEndpoints.AREA_TABLE).getJSONObject("offices")
            offices.keys().asSequence().sorted().map { code ->
                val office = offices.getJSONObject(code)
                code to if (language == "en") office.optString("enName", office.getString("name")) else office.getString("name")
            }.toList()
        }.getOrNull()
        if (!fetched.isNullOrEmpty()) return fetched
        return JmaAreas.offices.map { area ->
            area.code to if (language == "en") area.enName else area.name
        }
    }

    /** Remaining polite-gate wait for a provider; never performs I/O. */
    fun waitMs(provider: String): Long = gate.waitMs(provider)

    /**
     * Fetch one report. Japan locations are routed to JMA only: a non-JMA provider for a
     * Japan place/area throws [JmaComplianceException] before any transport call, and a
     * failed JMA fetch is never retried against another provider. [manual] is the explicit
     * user retry bypass for the rate-limit/cooldown gate.
     */
    fun fetch(q: Query, manual: Boolean = false): Report {
        require(q.place.lat in -90.0..90.0 && q.place.lon in -180.0..180.0)
        when (val route = JmaPolicy.route(q)) {
            JmaPolicy.Route.ALLOWED -> Unit
            else -> throw JmaComplianceException(route)
        }
        if (q.source in listOf(Source.QWEATHER, Source.OPEN_WEATHER, Source.SENIVERSE)) require(q.key.isNotBlank())
        val provider = q.source.name
        if (!manual) {
            val wait = gate.check(provider, manual = false)
            if (wait != null) throw WeatherThrottledException(wait)
        }
        gate.onAttempt(provider)
        try {
            val report = when (q.source) {
                Source.OPEN -> open(q.place)
                Source.JMA -> jma(q)
                Source.QWEATHER -> qweather(q)
                Source.OPEN_WEATHER -> openWeather(q)
                Source.SENIVERSE -> seniverse(q)
                Source.CUSTOM -> custom(q)
            }
            gate.onSuccess(provider)
            return report
        } catch (error: Exception) {
            gate.onFailure(provider)
            throw error
        }
    }

    private fun open(p: Place): Report {
        val root = request("https://api.open-meteo.com/v1/forecast?latitude=" + coord(p.lat) +
            "&longitude=" + coord(p.lon) + "&models=best_match&timezone=auto&forecast_days=6" +
            "&wind_speed_unit=kmh" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day,wind_speed_10m" +
            "&hourly=precipitation_probability" +
            "&daily=temperature_2m_max,temperature_2m_min,weather_code,precipitation_probability_max,wind_speed_10m_max")
        val current = root.getJSONObject("current")
        val daily = root.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val days = (1 until dates.length()).take(5).map {
            Day(dates.getString(it), Sky.wmo(daily.getJSONArray("weather_code").getInt(it)),
                daily.at("temperature_2m_max", it), daily.at("temperature_2m_min", it),
                probability(daily.at("precipitation_probability_max", it)),
                windKmh(daily.at("wind_speed_10m_max", it)))
        }
        val code = current.getInt("weather_code")
        val wind = windKmh(current.opt("wind_speed_10m"))
        val sky = if (code in 0..3 && (wind ?: 0) >= 50) Sky.WIND
            else Sky.wmo(code, current.optInt("is_day", 1) == 1)
        return Report(p.name, requireNotNull(current.number("temperature_2m")), sky,
            daily.at("temperature_2m_max", 0), daily.at("temperature_2m_min", 0),
            current.number("relative_humidity_2m"), current.number("apparent_temperature"), days,
            precipProbability = openCurrentProbability(root, current.optString("time")),
            windSpeed = wind)
    }

    /**
     * Open-Meteo has no precipitation_probability in its `current` block. Use the hourly slot
     * whose local hour matches current.time (both are in the response timezone); if that slot
     * is absent, leave the value null instead of guessing.
     */
    private fun openCurrentProbability(root: JSONObject, currentTime: String): Int? {
        if (currentTime.length < 13) return null
        val hourly = root.optJSONObject("hourly") ?: return null
        val times = hourly.optJSONArray("time") ?: return null
        val values = hourly.optJSONArray("precipitation_probability") ?: return null
        val hour = currentTime.take(13)
        for (i in 0 until minOf(times.length(), values.length())) {
            if (times.optString(i).take(13) == hour) return probability(values.opt(i))
        }
        return null
    }

    private fun strings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { i ->
            val value = array.opt(i)
            if (value == null || value == JSONObject.NULL) "" else value.toString()
        }
    }

    private fun dateOf(iso: String): String = if (iso.length >= 10) iso.take(10) else ""

    /** Raw official scalar only when the JMA quality flag is 0; otherwise missing. */
    private fun rawObservation(obs: JSONObject, key: String): String {
        val array = obs.optJSONArray(key) ?: return ""
        if (array.length() < 2 || array.optInt(1, -1) != 0) return ""
        val value = array.opt(0)
        if (value == null || value == JSONObject.NULL) return ""
        return value.toString()
    }

    /**
     * Official AMeDAS point feed. Returns raw strings only (see [JmaObservation]); a
     * quality-flagged or absent value stays empty. Never converts m/s to km/h here.
     */
    private fun observation(station: String, stationName: String): JmaObservation? {
        if (!station.matches(Regex("[0-9]{5}"))) return null
        val stamp = jmaGet(JmaEndpoints.LATEST_TIME).trim()
        if (!Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\\+09:00").matches(stamp)) return null
        val date = stamp.take(10).replace("-", "")
        val hour = (stamp.substring(11, 13).toInt() / 3 * 3).toString().padStart(2, '0')
        val recent = JSONObject(jmaGet(JmaEndpoints.amedasPoint(station, date, hour)))
        val key = recent.keys().asSequence().filter { it.matches(Regex("[0-9]{14}")) }.maxOrNull() ?: return null
        val obs = recent.optJSONObject(key) ?: return null
        return JmaObservation(
            stationCode = station,
            stationName = stationName,
            observedAt = stamp,
            temperature = rawObservation(obs, "temp"),
            humidity = rawObservation(obs, "humidity"),
            wind = rawObservation(obs, "wind"),
            maxTemperature = rawObservation(obs, "maxTemp"),
            minTemperature = rawObservation(obs, "minTemp")
        )
    }

    /**
     * Strict verbatim JMA relay. The short-term forecast, the weekly outlook, the official
     * overview (`overview_forecast`) and optional AMeDAS observations are read from official
     * HTTPS `www.jma.go.jp/bosai` endpoints only. Official strings are copied unchanged
     * into [JmaBulletin]; missing values remain null/empty. Daily rows only use a single
     * official value: short-term 6-hour pops are never aggregated into a synthetic day value
     * (all of them remain in the bulletin for the detail page), and an official blank stays
     * null/`—`. Temperatures use the official short-term 09:00 high / 00:00 low slots and
     * the weekly values for later days. AMeDAS observations are kept separate in
     * [JmaBulletin.observation]; the current temperature/humidity summary is taken from
     * that observation (rounded only for the frozen integer tile), never from a forecast.
     */
    private fun jma(q: Query): Report {
        val code = q.jmaCode
        require(code.matches(Regex("[0-9]{6}"))) { "JMA forecast office code must be six digits" }
        val root = JSONArray(jmaGet(JmaEndpoints.forecast(code)))
        val shortBlock = root.getJSONObject(0)
        val short = shortBlock.getJSONArray("timeSeries")
        val brief = short.optJSONObject(0)?.optJSONArray("areas")?.optJSONObject(0)
        val area = brief?.optJSONObject("area")
        val stationArea = short.optJSONObject(2)?.optJSONArray("areas")?.optJSONObject(0)?.optJSONObject("area")
        val stationCode = stationArea?.optString("code").orEmpty()
        val stationName = stationArea?.optString("name").orEmpty()
        val areaName = area?.optString("name").orEmpty().ifBlank { stationName }.ifBlank { q.place.name }
        val areaCode = area?.optString("code").orEmpty()

        val weatherTimeDefines = strings(short.optJSONObject(0)?.optJSONArray("timeDefines"))
        val weatherCodes = strings(brief?.optJSONArray("weatherCodes"))
        val weathers = strings(brief?.optJSONArray("weathers"))
        val winds = strings(brief?.optJSONArray("winds"))
        val waves = strings(brief?.optJSONArray("waves"))
        val popSeries = short.optJSONObject(1)
        val popTimeDefines = strings(popSeries?.optJSONArray("timeDefines"))
        val pops = strings(popSeries?.optJSONArray("areas")?.optJSONObject(0)?.optJSONArray("pops"))
        val tempSeries = short.optJSONObject(2)
        val temperatureTimeDefines = strings(tempSeries?.optJSONArray("timeDefines"))
        val temperatures = strings(tempSeries?.optJSONArray("areas")?.optJSONObject(0)?.optJSONArray("temps"))

        val weekly = root.optJSONObject(1)
        val outlookWeather = weekly?.optJSONArray("timeSeries")?.optJSONObject(0)
        val outlookTimeDefines = strings(outlookWeather?.optJSONArray("timeDefines"))
        val outlookWeatherCodes = strings(outlookWeather?.optJSONArray("areas")?.optJSONObject(0)?.optJSONArray("weatherCodes"))
        val outlookPops = strings(outlookWeather?.optJSONArray("areas")?.optJSONObject(0)?.optJSONArray("pops"))
        val outlookReliabilities = strings(outlookWeather?.optJSONArray("areas")?.optJSONObject(0)?.optJSONArray("reliabilities"))
        val outlookTemps = weekly?.optJSONArray("timeSeries")?.optJSONObject(1)
        val outlookTempsMin = strings(outlookTemps?.optJSONArray("areas")?.optJSONObject(0)?.optJSONArray("tempsMin"))
        val outlookTempsMax = strings(outlookTemps?.optJSONArray("areas")?.optJSONObject(0)?.optJSONArray("tempsMax"))

        // The official overview bulletin is optional for display, but never fabricated: a
        // missing/failed overview simply leaves these fields empty.
        var overviewPublishing = ""
        var overviewReport = ""
        var overviewTarget = ""
        var overviewHeadline = ""
        var overviewText = ""
        runCatching {
            val overview = JSONObject(jmaGet(JmaEndpoints.overview(code)))
            overviewPublishing = overview.optString("publishingOffice")
            overviewReport = overview.optString("reportDatetime")
            overviewTarget = overview.optString("targetArea")
            overviewHeadline = overview.optString("headlineText")
            overviewText = overview.optString("text")
        }

        val zone = TimeZone.getTimeZone("Asia/Tokyo")
        val today = dateFormat("yyyy-MM-dd", zone).format(Date())
        val observation = runCatching { observation(stationCode, stationName) }.getOrNull()

        // Short-term temperatures are [today 09:00 high, today 00:00 low, tomorrow 00:00 low,
        // tomorrow 09:00 high] in the official feed: classify by the official timeDefine hour.
        val shortTemps = linkedMapOf<String, Pair<Int?, Int?>>()
        for (i in temperatureTimeDefines.indices) {
            val date = dateOf(temperatureTimeDefines[i])
            val value = temperatures.getOrNull(i)?.numeric() ?: continue
            if (temperatureTimeDefines[i].length < 13) continue
            val hour = temperatureTimeDefines[i].substring(11, 13)
            val current = shortTemps[date]
            when (hour) {
                "09" -> shortTemps[date] = value to current?.second
                "00" -> shortTemps[date] = current?.first to value
            }
        }
        val weeklyTemps = linkedMapOf<String, Pair<Int?, Int?>>()
        for (i in outlookTimeDefines.indices) {
            val date = dateOf(outlookTimeDefines[i])
            if (date.isEmpty()) continue
            val high = outlookTempsMax.getOrNull(i)?.numeric()
            val low = outlookTempsMin.getOrNull(i)?.numeric()
            if (high != null || low != null) weeklyTemps[date] = high to low
        }

        val forecastDates = (weatherTimeDefines + outlookTimeDefines)
            .map { dateOf(it) }
            .filter { it.isNotEmpty() && it > today }
            .distinct()
            .sorted()
            .take(5)
        val days = forecastDates.map { date ->
            val shortIndex = weatherTimeDefines.indexOfFirst { dateOf(it) == date }
            val weeklyIndex = outlookTimeDefines.indexOfFirst { dateOf(it) == date }
            val shortCode = if (shortIndex >= 0) weatherCodes.getOrNull(shortIndex)?.toIntOrNull() else null
            val weeklyCode = if (weeklyIndex >= 0) outlookWeatherCodes.getOrNull(weeklyIndex)?.toIntOrNull() else null
            val code = shortCode ?: weeklyCode
            val shortTemp = shortTemps[date]
            val weeklyTemp = weeklyTemps[date]
            val high = shortTemp?.first ?: weeklyTemp?.first
            val low = shortTemp?.second ?: weeklyTemp?.second
            // Only one official daily value exists in the weekly outlook; a blank stays null.
            val dailyPop = if (weeklyIndex >= 0) probability(outlookPops.getOrNull(weeklyIndex)) else null
            Day(
                date,
                code?.let { Sky.jma(it) } ?: Sky.UNKNOWN,
                high,
                low,
                precipProbability = dailyPop,
                windSpeed = null,
                weatherText = if (shortIndex >= 0) weathers.getOrNull(shortIndex)?.takeIf { it.isNotBlank() } else null,
                windText = if (shortIndex >= 0) winds.getOrNull(shortIndex)?.takeIf { it.isNotBlank() } else null
            )
        }

        // Today's conditions/forecast wording is the first official short-term slot when it
        // really covers today; fixtures without timeDefines still expose their first values.
        val todayShort = weatherTimeDefines.indexOfFirst { dateOf(it) == today }.let { if (it >= 0) it else 0 }
        val todayCode = weatherCodes.getOrNull(todayShort)?.toIntOrNull()
            ?: outlookWeatherCodes.firstOrNull()?.toIntOrNull()
        val kind = todayCode?.let { Sky.jma(it) } ?: Sky.UNKNOWN
        val hour = Calendar.getInstance(zone).get(Calendar.HOUR_OF_DAY)
        val sky = when (kind) {
            Sky.SUN -> if (hour in 6..17) kind else Sky.MOON
            Sky.PARTLY -> if (hour in 6..17) kind else Sky.PARTLY_NIGHT
            else -> kind
        }
        val todayWording = weathers.getOrNull(todayShort)?.takeIf { it.isNotBlank() }.orEmpty()
        val todayTemps = shortTemps[today] ?: weeklyTemps[today]
        val currentTemp = observation?.temperature?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { Math.round(it).toInt() }
        val currentHumidity = observation?.humidity?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { Math.round(it).toInt() }

        val bulletin = JmaBulletin(
            publishingOffice = shortBlock.optString("publishingOffice"),
            reportDatetime = shortBlock.optString("reportDatetime"),
            areaName = areaName,
            areaCode = areaCode,
            weatherTimeDefines = weatherTimeDefines,
            weatherCodes = weatherCodes,
            weathers = weathers,
            winds = winds,
            waves = waves,
            popTimeDefines = popTimeDefines,
            pops = pops,
            temperatureTimeDefines = temperatureTimeDefines,
            temperatures = temperatures,
            outlookTimeDefines = outlookTimeDefines,
            outlookWeatherCodes = outlookWeatherCodes,
            outlookPops = outlookPops,
            outlookReliabilities = outlookReliabilities,
            outlookTempsMin = outlookTempsMin,
            outlookTempsMax = outlookTempsMax,
            overviewPublishingOffice = overviewPublishing,
            overviewReportDatetime = overviewReport,
            overviewTargetArea = overviewTarget,
            overviewHeadlineText = overviewHeadline,
            overviewText = overviewText,
            observation = observation
        )
        return Report(
            city = areaName,
            temp = currentTemp,
            sky = sky,
            high = todayTemps?.first,
            low = todayTemps?.second,
            humidity = currentHumidity,
            days = days,
            description = todayWording,
            precipProbability = null,
            windSpeed = null,
            jma = bulletin
        )
    }

    private data class Sample(
        val at: Long, val temp: Int, val sky: Sky,
        val precip: Int? = null, val wind: Int? = null
    )

    private fun byDate(rows: List<Sample>, zone: TimeZone): List<Day> {
        val format = dateFormat("yyyy-MM-dd", zone)
        val clock = Calendar.getInstance(zone)
        val today = format.format(Date())
        return rows.groupBy { format.format(Date(it.at)) }.filterKeys { it >= today }.map { (date, data) ->
            val middle = data.minByOrNull {
                clock.timeInMillis = it.at
                abs(clock.get(Calendar.HOUR_OF_DAY) - 12)
            }!!
            Day(date, middle.sky, data.maxOf { it.temp }, data.minOf { it.temp },
                data.mapNotNull { it.precip }.maxOrNull(),
                data.mapNotNull { it.wind }.maxOrNull())
        }.sortedBy { it.date }
    }

    private fun openWeather(q: Query): Report {
        val root = "https://api.openweathermap.org/data/2.5/"
        val query = "?units=metric&lat=" + coord(q.place.lat) + "&lon=" + coord(q.place.lon) + "&appid=" + encode(q.key)
        val now = request(root + "weather" + query)
        val main = now.getJSONObject("main")
        fun condition(obj: JSONObject): Sky {
            val weather = obj.getJSONArray("weather").getJSONObject(0)
            return Sky.owm(weather.getInt("id"), weather.optString("icon").endsWith("n"))
        }
        val zone = java.util.SimpleTimeZone(now.optInt("timezone") * 1000, "city")
        val days = runCatching {
            val data = request(root + "forecast" + query).getJSONArray("list").objects().mapNotNull { r ->
                val degrees = r.getJSONObject("main").number("temp") ?: return@mapNotNull null
                Sample(r.getLong("dt") * 1000L, degrees, condition(r),
                    fractionToProbability(r.opt("pop")),
                    mpsToKmh(r.optJSONObject("wind")?.opt("speed")))
            }.toList()
            byDate(data, zone)
        }.getOrDefault(emptyList())
        val today = days.firstOrNull()?.takeIf { it.date == dateFormat("yyyy-MM-dd", zone).format(Date()) }
        return Report(q.place.name, requireNotNull(main.number("temp")), condition(now),
            today?.high ?: main.number("temp_max"), today?.low ?: main.number("temp_min"),
            main.number("humidity"), main.number("feels_like"), days.filter { it !== today }.take(5),
            windSpeed = mpsToKmh(now.optJSONObject("wind")?.opt("speed")))
    }

    private fun qweather(q: Query): Report {
        val host = q.host.removePrefix("https://").trimEnd('/')
        require(host.matches(Regex("[A-Za-z0-9.-]+")))
        val root = "https://$host/v7/weather/"
        val loc = String.format(Locale.US, "?location=%.2f,%.2f", q.place.lon, q.place.lat)
        val headers = mapOf("X-QW-Api-Key" to q.key)
        val now = request(root + "now" + loc, headers).getJSONObject("now")
        // QWeather's current block has no precipitation probability; its hourly `pop` does.
        // Use the first (current-hour) slot when the optional 24h request succeeds.
        val currentPop = runCatching {
            request(root + "24h" + loc, headers).getJSONArray("hourly").objects()
                .firstOrNull()?.let { probability(it.opt("pop")) }
        }.getOrNull()
        fun daily(days: Int) = request(root + days + "d" + loc, headers).getJSONArray("daily").objects().map {
            Day(it.getString("fxDate"), Sky.qweather(it.getInt("iconDay")), it.number("tempMax"), it.number("tempMin"),
                precipProbability = probability(it.opt("pop")),
                windSpeed = windKmh(it.opt("windSpeedDay") ?: it.opt("windSpeedNight")))
        }.toList()
        val days = runCatching { daily(7) }.recoverCatching { daily(3) }.getOrDefault(emptyList())
        return Report(q.place.name, requireNotNull(now.number("temp")), Sky.qweather(now.getInt("icon")),
            days.firstOrNull()?.high, days.firstOrNull()?.low, now.number("humidity"), now.number("feelsLike"),
            days.drop(1).take(5), precipProbability = currentPop,
            windSpeed = windKmh(now.opt("windSpeed")))
    }

    private fun seniverse(q: Query): Report {
        val root = "https://api.seniverse.com/v3/weather/"
        val params = "?key=" + encode(q.key) + "&location=" + coord(q.place.lat) + ":" + coord(q.place.lon) + "&unit=c"
        fun result(path: String, extra: String = "") =
            request(root + path + ".json" + params + extra).getJSONArray("results").getJSONObject(0)
        val now = result("now").getJSONObject("now")
        val days = runCatching {
            result("daily", "&start=0&days=6").getJSONArray("daily").objects().map {
                Day(it.getString("date"), Sky.seniverse(it.getInt("code_day")), it.number("high"), it.number("low"),
                    precipProbability = probability(it.opt("precip_probability")),
                    windSpeed = windKmh(it.opt("wind_speed")))
            }.toList()
        }.getOrDefault(emptyList())
        return Report(q.place.name, requireNotNull(now.number("temperature")), Sky.seniverse(now.getInt("code")),
            days.firstOrNull()?.high, days.firstOrNull()?.low, now.number("humidity"), now.number("feels_like"),
            days.drop(1).take(5), precipProbability = probability(now.opt("precip_probability")),
            windSpeed = windKmh(now.opt("wind_speed")))
    }

    private fun custom(q: Query): Report {
        // Expand each placeholder once, so braces in a city or token cannot redirect another substitution.
        val tokens = mapOf("lat" to coord(q.place.lat), "lon" to coord(q.place.lon), "city" to q.place.name, "key" to q.key)
        val pattern = Regex("\\{(lat|lon|city|key)\\}")
        fun fill(text: String, escape: Boolean) = pattern.replace(text) {
            val value = tokens.getValue(it.groupValues[1])
            if (escape) encode(value) else value
        }
        val headers = q.headers.lineSequence().filter { it.isNotBlank() }.associate { line ->
            require(':' in line)
            line.substringBefore(':').trim() to fill(line.substringAfter(':').trim(), false)
        }
        val result = get(fill(q.url, true), headers)
        return JsonField.parse(result, q.place.name, q.paths)
    }
}
