package zes.grh.widget.weather

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Built-in catalogue of the 58 JMA forecast offices.
 *
 * The office codes and the Japanese/English area names come from JMA's public
 * area master (`https://www.jma.go.jp/bosai/common/const/area.json`, `offices`).
 * JMA does not publish a simple office-coordinate feed, so each office carries
 * a small set of **approximate city-centre anchors** for its forecast area:
 * the first anchor is the office city and the extra anchors are population
 * centres that sit clearly inside that office's area (Chiba city, Kashiwa and
 * Kisarazu for Chiba; Saitama city and Kawagoe for Saitama; Yamaguchi, Iwakuni
 * and Hagi for Yamaguchi; ...). They are not official boundaries.
 *
 * `reverseGeocode` can supply the prefecture reported by Android's Geocoder;
 * when it does, the prefecture table below narrows the office pool before the
 * nearest anchor is picked, which resolves border cases such as Saitama/Chiba
 * (close to Tokyo) and Shimonoseki/Kitakyushu across the strait. The nearest
 * anchor search is the offline fallback and is also only an approximation.
 *
 * Everything here is pure Kotlin so it can be unit tested on the JVM.
 */
internal object JmaAreas {
    data class Area(
        val code: String,
        val name: String,
        val enName: String,
        val anchors: List<Pair<Double, Double>>
    ) {
        /** Matches the editor's `name  ·  code` region label in the active language. */
        fun label(language: String): String = (if (language == "en") enName else name) + "  ·  " + code
    }

    /** Address fields used to narrow the search; all optional. */
    data class Reverse(
        val adminArea: String?,
        val subAdminArea: String?,
        val locality: String?,
        val countryCode: String?
    )

    private fun p(lat: Double, lon: Double) = lat to lon

    private val areas: List<Area> = listOf(
        Area("011000", "宗谷地方", "Soya", listOf(
            p(45.4154, 141.6731), p(45.24, 141.24), p(45.30, 141.04)
        )),
        Area("012000", "上川・留萌地方", "Kamikawa Rumoi", listOf(
            p(43.7706, 142.3650), p(43.9410, 141.6370), p(44.3557, 142.4633), p(43.7238, 142.0393)
        )),
        Area("013000", "網走・北見・紋別地方", "Abashiri Kitami Mombetsu", listOf(
            p(44.0202, 144.2736), p(43.8038, 143.8944), p(44.3565, 143.3544), p(43.9114, 144.6712)
        )),
        Area("014030", "十勝地方", "Tokachi", listOf(
            p(42.9232, 143.1973), p(42.9941, 143.1980), p(43.2444, 143.5538)
        )),
        Area("014100", "釧路・根室地方", "Kushiro Nemuro", listOf(
            p(42.9850, 144.3818), p(43.3300, 145.5828), p(43.5554, 144.9707), p(43.0523, 144.8473)
        )),
        Area("015000", "胆振・日高地方", "Iburi Hidaka", listOf(
            p(42.3154, 140.9738), p(42.6337, 141.6056), p(42.2808, 142.4433),
            p(42.1684, 142.7685), p(42.4128, 141.1061)
        )),
        Area("016000", "石狩・空知・後志地方", "Ishikari Sorachi Shiribeshi", listOf(
            p(43.0618, 141.3545), p(43.1907, 140.9945), p(43.1962, 141.7758),
            p(42.9014, 140.7378), p(42.8210, 141.6510), p(43.5575, 141.9100)
        )),
        Area("017000", "渡島・檜山地方", "Oshima Hiyama", listOf(
            p(41.7687, 140.7288), p(42.5193, 140.3700), p(41.8692, 140.1275),
            p(41.4301, 140.1100), p(42.4167, 139.8833)
        )),
        Area("020000", "青森県", "Aomori", listOf(
            p(40.8222, 140.7474), p(40.5122, 141.4884), p(40.6031, 140.4641), p(41.2928, 141.2111)
        )),
        Area("030000", "岩手県", "Iwate", listOf(
            p(39.7036, 141.1527), p(39.6414, 141.9573), p(38.9344, 141.1265), p(39.0819, 141.7167)
        )),
        Area("040000", "宮城県", "Miyagi", listOf(
            p(38.2682, 140.8694), p(38.4343, 141.3028), p(38.9083, 141.5704), p(38.0024, 140.6194)
        )),
        Area("050000", "秋田県", "Akita", listOf(
            p(39.7200, 140.1027), p(40.2118, 140.0272), p(39.3138, 140.5532), p(40.2714, 140.5642)
        )),
        Area("060000", "山形県", "Yamagata", listOf(
            p(38.2404, 140.3635), p(38.9144, 139.8365), p(37.9223, 140.1169), p(38.7272, 139.8266)
        )),
        Area("070000", "福島県", "Fukushima", listOf(
            p(37.7503, 140.4676), p(37.4014, 140.3596), p(37.0504, 140.8876), p(37.4948, 139.9290)
        )),
        Area("080000", "茨城県", "Ibaraki", listOf(
            p(36.3418, 140.4468), p(36.5992, 140.6510), p(36.0835, 140.0764), p(36.1783, 139.7550)
        )),
        Area("090000", "栃木県", "Tochigi", listOf(
            p(36.5551, 139.8828), p(36.3145, 139.8003), p(36.9614, 140.0458), p(36.7199, 139.6982)
        )),
        Area("100000", "群馬県", "Gunma", listOf(
            p(36.3895, 139.0634), p(36.3219, 139.0033), p(36.4052, 139.4973), p(36.6459, 139.0440)
        )),
        Area("110000", "埼玉県", "Saitama", listOf(
            p(36.1474, 139.3886), p(35.8617, 139.6455), p(35.9251, 139.4858),
            p(35.7996, 139.4687), p(35.9918, 139.0852), p(36.0650, 139.6660)
        )),
        Area("120000", "千葉県", "Chiba", listOf(
            p(35.7348, 140.8266), p(35.6074, 140.1065), p(35.8676, 139.9758), p(35.6947, 139.9826),
            p(35.4983, 140.1153), p(35.4300, 139.9545), p(35.3814, 139.9168), p(35.3314, 139.9028),
            p(35.7767, 140.3185), p(34.9964, 139.8666), p(35.1518, 140.3155)
        )),
        Area("130000", "東京都", "Tokyo", listOf(
            p(35.6895, 139.7619), p(35.6938, 139.7036), p(35.6662, 139.3157),
            p(35.7138, 139.4177), p(35.7877, 139.2748), p(35.5483, 139.4386)
        )),
        Area("140000", "神奈川県", "Kanagawa", listOf(
            p(35.4437, 139.6380), p(35.5308, 139.7029), p(35.5714, 139.3733),
            p(35.4431, 139.3648), p(35.2813, 139.6721), p(35.2645, 139.1523)
        )),
        Area("150000", "新潟県", "Niigata", listOf(
            p(37.9026, 139.0232), p(37.4463, 138.8512), p(37.1483, 138.2360),
            p(38.0183, 138.3683), p(38.2240, 139.4800)
        )),
        Area("160000", "富山県", "Toyama", listOf(
            p(36.6953, 137.2113), p(36.7542, 136.9875), p(36.8275, 137.4091), p(36.4730, 136.9430)
        )),
        Area("170000", "石川県", "Ishikawa", listOf(
            p(36.5613, 136.6562), p(37.3906, 136.8991), p(36.4075, 136.4455), p(37.0409, 136.9667)
        )),
        Area("180000", "福井県", "Fukui", listOf(
            p(36.0649, 136.2226), p(35.6450, 136.0550), p(35.9800, 136.4890), p(36.2110, 136.2290)
        )),
        Area("190000", "山梨県", "Yamanashi", listOf(
            p(35.6622, 138.5684), p(35.6105, 138.9402), p(35.4874, 138.8076), p(35.7089, 138.4463)
        )),
        Area("200000", "長野県", "Nagano", listOf(
            p(36.6513, 138.1811), p(36.2380, 137.9720), p(36.4020, 138.2490),
            p(35.5148, 137.8216), p(36.2487, 138.4769)
        )),
        Area("210000", "岐阜県", "Gifu", listOf(
            p(35.4233, 136.7606), p(36.1461, 137.2523), p(35.3601, 136.6118),
            p(35.4875, 137.5001), p(35.3328, 137.1320)
        )),
        Area("220000", "静岡県", "Shizuoka", listOf(
            p(34.9756, 138.3828), p(34.7108, 137.7261), p(35.0956, 138.8635),
            p(35.1614, 138.6762), p(34.6794, 138.9453), p(34.7686, 138.0144)
        )),
        Area("230000", "愛知県", "Aichi", listOf(
            p(35.1815, 136.9066), p(35.0826, 137.1563), p(34.9548, 137.1743),
            p(34.7692, 137.3915), p(35.3037, 136.8025)
        )),
        Area("240000", "三重県", "Mie", listOf(
            p(34.7186, 136.5058), p(34.9650, 136.6245), p(34.4868, 136.7277),
            p(33.8891, 136.1003), p(35.0662, 136.6890)
        )),
        Area("250000", "滋賀県", "Shiga", listOf(
            p(35.2744, 136.2594), p(35.0178, 135.8547), p(35.3811, 136.2755), p(35.0167, 135.9600)
        )),
        Area("260000", "京都府", "Kyoto", listOf(
            p(35.0116, 135.7681), p(35.2987, 135.1296), p(35.4744, 135.3861), p(35.0136, 135.5736)
        )),
        Area("270000", "大阪府", "Osaka", listOf(
            p(34.6937, 135.5023), p(34.5733, 135.4828), p(34.7814, 135.4698),
            p(34.8144, 135.6506), p(34.4603, 135.3712), p(34.6280, 135.6008)
        )),
        Area("280000", "兵庫県", "Hyogo", listOf(
            p(34.6901, 135.1955), p(34.8152, 134.6853), p(34.7333, 135.4064),
            p(35.5446, 134.8200), p(34.3433, 134.8933)
        )),
        Area("290000", "奈良県", "Nara", listOf(
            p(34.6851, 135.8048), p(34.5094, 135.7927), p(34.3520, 135.6990), p(34.5966, 135.8378)
        )),
        Area("300000", "和歌山県", "Wakayama", listOf(
            p(34.2305, 135.1708), p(33.7278, 135.3778), p(33.7240, 135.9940), p(34.3147, 135.6100)
        )),
        Area("310000", "鳥取県", "Tottori", listOf(
            p(35.5039, 134.2380), p(35.4314, 133.3309), p(35.4300, 133.8260)
        )),
        Area("320000", "島根県", "Shimane", listOf(
            p(35.4723, 133.0505), p(35.3669, 132.7547), p(34.8994, 132.0799), p(34.6749, 131.8430)
        )),
        Area("330000", "岡山県", "Okayama", listOf(
            p(34.6617, 133.9345), p(34.5851, 133.7720), p(35.0691, 133.9948), p(34.9773, 133.4690)
        )),
        Area("340000", "広島県", "Hiroshima", listOf(
            p(34.3853, 132.4553), p(34.4864, 133.3624), p(34.2492, 132.5666),
            p(34.8059, 132.8500), p(34.8578, 133.0167)
        )),
        Area("350000", "山口県", "Yamaguchi", listOf(
            p(33.9578, 130.9416), p(34.1785, 131.4738), p(34.1663, 132.2188),
            p(33.9514, 131.2467), p(34.4080, 131.3992), p(34.3711, 131.1819),
            p(34.0522, 131.5625), p(33.9639, 132.1006)
        )),
        Area("360000", "徳島県", "Tokushima", listOf(
            p(34.0658, 134.5593), p(34.1720, 134.6090), p(33.9214, 134.6593), p(34.0260, 133.8070)
        )),
        Area("370000", "香川県", "Kagawa", listOf(
            p(34.3428, 134.0466), p(34.2894, 133.7977), p(34.1284, 133.6614), p(34.4881, 134.2453)
        )),
        Area("380000", "愛媛県", "Ehime", listOf(
            p(33.8417, 132.7660), p(34.0660, 132.9980), p(33.2233, 132.5598),
            p(33.9604, 133.2834), p(33.4631, 132.4241)
        )),
        Area("390000", "高知県", "Kochi", listOf(
            p(33.5597, 133.5311), p(33.5754, 133.6416), p(33.4000, 133.2850),
            p(33.5028, 133.9056), p(32.9914, 132.9331)
        )),
        Area("400000", "福岡県", "Fukuoka", listOf(
            p(33.5903, 130.4017), p(33.3193, 130.5083), p(33.0303, 130.4458),
            p(33.6389, 130.6864), p(33.5578, 130.1958), p(33.8833, 130.8753)
        )),
        Area("410000", "佐賀県", "Saga", listOf(
            p(33.2494, 130.2988), p(33.4501, 129.9690), p(33.3776, 130.5060), p(33.1942, 130.0206)
        )),
        Area("420000", "長崎県", "Nagasaki", listOf(
            p(32.7447, 129.8737), p(33.1795, 129.7153), p(32.8444, 130.0533),
            p(33.7497, 129.6906), p(34.2031, 129.2875), p(32.6964, 128.8408)
        )),
        Area("430000", "熊本県", "Kumamoto", listOf(
            p(32.8031, 130.7078), p(32.5072, 130.6017), p(32.9369, 131.0806),
            p(32.4586, 130.1931), p(32.2109, 130.7626), p(33.0669, 130.5636)
        )),
        Area("440000", "大分県", "Oita", listOf(
            p(33.2396, 131.6095), p(33.2846, 131.4910), p(33.5982, 131.1880),
            p(32.9603, 131.9001), p(32.9733, 131.3978)
        )),
        Area("450000", "宮崎県", "Miyazaki", listOf(
            p(31.9077, 131.4202), p(31.7192, 131.0612), p(32.5833, 131.6649),
            p(31.6019, 131.3788), p(32.7117, 131.3076)
        )),
        Area("460040", "奄美地方", "Amami", listOf(
            p(28.3774, 129.4938), p(27.7267, 129.0186), p(27.3900, 128.6550), p(27.0386, 128.4325)
        )),
        Area("460100", "鹿児島県（奄美地方除く）", "Kagoshima (Excluding Amami)", listOf(
            p(31.5966, 130.5571), p(31.8165, 130.3028), p(31.3786, 130.8523),
            p(31.2729, 130.2975), p(30.7326, 131.0014), p(30.3370, 130.5035)
        )),
        Area("471000", "沖縄本島地方", "Okinawa Main Island", listOf(
            p(26.2124, 127.6809), p(26.5917, 127.9775), p(26.3344, 127.8057),
            p(26.1230, 127.6658), p(26.4244, 127.9954)
        )),
        Area("472000", "大東島地方", "Daitojima", listOf(
            p(25.8289, 131.2323), p(25.9445, 131.3036)
        )),
        Area("473000", "宮古島地方", "Miyakojima", listOf(
            p(24.7933, 125.2811), p(24.6598, 124.7115), p(24.8344, 125.1917)
        )),
        Area("474000", "八重山地方", "Yaeyama", listOf(
            p(24.3374, 124.1570), p(24.4676, 123.0042), p(24.3490, 123.8930)
        ))
    )

    private val byCode: Map<String, Area> = areas.associateBy { it.code }

    private data class Prefecture(val ja: String, val en: String, val offices: List<String>)

    /**
     * Prefecture → JMA offices. Hokkaido has eight offices, Kagoshima two and
     * Okinawa four; every other prefecture maps to exactly one office.
     */
    private val prefectures: List<Prefecture> = listOf(
        Prefecture("北海道", "Hokkaido", listOf(
            "011000", "012000", "013000", "014030", "014100", "015000", "016000", "017000"
        )),
        Prefecture("青森県", "Aomori", listOf("020000")),
        Prefecture("岩手県", "Iwate", listOf("030000")),
        Prefecture("宮城県", "Miyagi", listOf("040000")),
        Prefecture("秋田県", "Akita", listOf("050000")),
        Prefecture("山形県", "Yamagata", listOf("060000")),
        Prefecture("福島県", "Fukushima", listOf("070000")),
        Prefecture("茨城県", "Ibaraki", listOf("080000")),
        Prefecture("栃木県", "Tochigi", listOf("090000")),
        Prefecture("群馬県", "Gunma", listOf("100000")),
        Prefecture("埼玉県", "Saitama", listOf("110000")),
        Prefecture("千葉県", "Chiba", listOf("120000")),
        Prefecture("東京都", "Tokyo", listOf("130000")),
        Prefecture("神奈川県", "Kanagawa", listOf("140000")),
        Prefecture("新潟県", "Niigata", listOf("150000")),
        Prefecture("富山県", "Toyama", listOf("160000")),
        Prefecture("石川県", "Ishikawa", listOf("170000")),
        Prefecture("福井県", "Fukui", listOf("180000")),
        Prefecture("山梨県", "Yamanashi", listOf("190000")),
        Prefecture("長野県", "Nagano", listOf("200000")),
        Prefecture("岐阜県", "Gifu", listOf("210000")),
        Prefecture("静岡県", "Shizuoka", listOf("220000")),
        Prefecture("愛知県", "Aichi", listOf("230000")),
        Prefecture("三重県", "Mie", listOf("240000")),
        Prefecture("滋賀県", "Shiga", listOf("250000")),
        Prefecture("京都府", "Kyoto", listOf("260000")),
        Prefecture("大阪府", "Osaka", listOf("270000")),
        Prefecture("兵庫県", "Hyogo", listOf("280000")),
        Prefecture("奈良県", "Nara", listOf("290000")),
        Prefecture("和歌山県", "Wakayama", listOf("300000")),
        Prefecture("鳥取県", "Tottori", listOf("310000")),
        Prefecture("島根県", "Shimane", listOf("320000")),
        Prefecture("岡山県", "Okayama", listOf("330000")),
        Prefecture("広島県", "Hiroshima", listOf("340000")),
        Prefecture("山口県", "Yamaguchi", listOf("350000")),
        Prefecture("徳島県", "Tokushima", listOf("360000")),
        Prefecture("香川県", "Kagawa", listOf("370000")),
        Prefecture("愛媛県", "Ehime", listOf("380000")),
        Prefecture("高知県", "Kochi", listOf("390000")),
        Prefecture("福岡県", "Fukuoka", listOf("400000")),
        Prefecture("佐賀県", "Saga", listOf("410000")),
        Prefecture("長崎県", "Nagasaki", listOf("420000")),
        Prefecture("熊本県", "Kumamoto", listOf("430000")),
        Prefecture("大分県", "Oita", listOf("440000")),
        Prefecture("宮崎県", "Miyazaki", listOf("450000")),
        Prefecture("鹿児島県", "Kagoshima", listOf("460100", "460040")),
        Prefecture("沖縄県", "Okinawa", listOf("471000", "472000", "473000", "474000"))
    )

    /** Points within this distance of an office city prefer that office. */
    private const val OFFICE_KM = 5.0

    /** Without a prefecture hint, reject points this far from any Japanese anchor. */
    private const val MAX_KM = 1500.0

    /** All 58 JMA forecast offices. */
    val offices: List<Area> get() = areas

    fun area(code: String): Area? = byCode[code]

    fun label(code: String, language: String): String? = byCode[code]?.label(language)

    fun nearest(lat: Double, lon: Double, among: Collection<Area> = areas): Area? =
        nearestKm(lat, lon, among).first

    private fun nearestKm(lat: Double, lon: Double, among: Collection<Area>): Pair<Area?, Double> {
        if (!lat.isFinite() || !lon.isFinite()) return null to Double.MAX_VALUE
        if (among.isEmpty()) return null to Double.MAX_VALUE
        // A point within OFFICE_KM of an office's own city belongs to that office,
        // even when an anchor across a bay or strait (Kitakyushu vs Shimonoseki)
        // sits marginally closer.
        var priority: Area? = null
        var priorityKm = OFFICE_KM
        for (area in among) {
            val km = distanceKm(lat, lon, area.anchors[0])
            if (km <= priorityKm) {
                priorityKm = km
                priority = area
            }
        }
        if (priority != null) return priority to priorityKm
        var best: Area? = null
        var bestKm = Double.MAX_VALUE
        for (area in among) for (anchor in area.anchors) {
            val km = distanceKm(lat, lon, anchor)
            if (km < bestKm) {
                bestKm = km
                best = area
            }
        }
        return best to bestKm
    }

    private fun prefectureOf(text: String?): List<String>? {
        if (text.isNullOrBlank()) return null
        val compact = text.trim().lowercase().replace(" ", "").replace("　", "")
        val jp = if (compact.endsWith("都") || compact.endsWith("府") || compact.endsWith("県")) {
            compact.dropLast(1)
        } else compact
        val en = compact.removeSuffix("metropolis").removeSuffix("prefecture").removeSuffix("province")
        for (prefecture in prefectures) {
            val code = if (prefecture.ja.endsWith("都") || prefecture.ja.endsWith("府") || prefecture.ja.endsWith("県")) {
                prefecture.ja.dropLast(1)
            } else prefecture.ja
            val english = prefecture.en.lowercase().replace(" ", "")
            if (jp == code || en == english) return prefecture.offices
        }
        return null
    }

    /**
     * Resolves a device location to a JMA forecast office.
     *
     * Returns `null` when the Geocoder already reports a non-Japanese country,
     * or when no prefecture was recognised and the point is too far from Japan.
     */
    fun resolve(lat: Double, lon: Double, reverse: Reverse?): Area? {
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        val country = reverse?.countryCode
        if (!country.isNullOrBlank() && !country.equals("JP", ignoreCase = true)) return null
        val pool = listOfNotNull(reverse?.adminArea, reverse?.subAdminArea, reverse?.locality)
            .asSequence()
            .mapNotNull { prefectureOf(it) }
            .firstOrNull()
            ?.mapNotNull { byCode[it] }
            ?.takeIf { it.isNotEmpty() }
        val (best, km) = nearestKm(lat, lon, pool ?: areas)
        if (best == null) return null
        // A recognised prefecture already narrows the pool to its own offices. Without
        // one, reject far-away points rather than showing a Japanese forecast for an
        // arbitrary location.
        if (pool == null && km > MAX_KM) return null
        return best
    }

    private fun distanceKm(lat: Double, lon: Double, point: Pair<Double, Double>): Double {
        val dLat = Math.toRadians(point.first - lat)
        val dLon = Math.toRadians(point.second - lon)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat)) * cos(Math.toRadians(point.first)) * sin(dLon / 2).pow(2)
        return 2 * 6371.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}
