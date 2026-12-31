package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Exhaustive 14-locale localization parity & quality contract:
 *  1. Every one of the 14 locales defines 100% of the string keys present in default `values/`
 *     (zero missing keys falling back to English or Simplified Chinese).
 *  2. Format specifiers (`%1$s`, `%1$d`, `%s`, `%d`, etc.) match identically across all 14 locales.
 *  3. Zero Simplified-only Chinese characters in `values-zh-rTW`, `values-zh-rHK`, `values-zh-rMO`
 *     (including the font preview sentence, which is Traditional in those locales).
 *  3b. Zero Mainland-terminology leaks in the Traditional locales, and a real TW vs HK/MO
 *     regional vocabulary split (桌布/飛航模式/字型/軟體/網路 vs 牆紙/飛行模式/字體/軟件/網絡).
 *  4. Zero archaic `制御` in `values-ja`.
 *  5. Zero accidental verbatim English leaks copied into `values-ko`, `values-ja`, `values-zh-*`
 *     (with an explicit allowlist for brand/tech tokens & required font/JMA samples).
 *  6. Zero hardcoded `fun t(zh, ja, en)` fallback traps left in Garaho UI Kotlin sources.
 */
class LocalizationParityTest {

    private val resDir: File by lazy {
        val candidates = listOf(
            File("app/src/main/res"),
            File("src/main/res")
        )
        candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/res from ${File(".").absolutePath}")
    }

    private val javaDir: File by lazy {
        val candidates = listOf(
            File("app/src/main/java"),
            File("src/main/java")
        )
        candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/java from ${File(".").absolutePath}")
    }

    private val allLocales = listOf(
        "values",
        "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ja", "values-ko",
        "values-de", "values-es", "values-fr", "values-ru",
        "values-vi", "values-mn", "values-ug"
    )

    private fun parseLocaleStrings(
        dirName: String,
        skipFiles: Set<String> = emptySet()
    ): Map<String, String> {
        val dir = File(resDir, dirName)
        assertTrue("Locale directory $dirName must exist", dir.isDirectory)
        val out = linkedMapOf<String, String>()
        val dbf = DocumentBuilderFactory.newInstance()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".xml") }?.sortedBy { it.name }.orEmpty()
        for (f in files) {
            if (f.name in skipFiles) continue
            val doc = dbf.newDocumentBuilder().parse(f)
            val nodes = doc.getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val elem = nodes.item(i)
                val name = elem.attributes?.getNamedItem("name")?.nodeValue ?: continue
                out[name] = elem.textContent ?: ""
            }
        }
        return out
    }

    private val fmtRegex = Regex("""%(?:\d+\$)?[sdfxXeEgGcbo]""")

    private fun extractFormats(s: String): List<String> =
        fmtRegex.findAll(s).map { it.value }.sorted().toList()

    @Test fun all14LocalesHaveCompleteKeyAndFormatSpecifierParity() {
        val base = parseLocaleStrings("values")
        assertTrue("Default values/ must define >1500 keys", base.size > 1500)
        for (loc in allLocales) {
            if (loc == "values") continue
            val map = parseLocaleStrings(loc)
            val missing = base.keys - map.keys
            assertTrue("$loc is missing ${missing.size} keys: ${missing.take(10)}", missing.isEmpty())
            val fmtErrors = mutableListOf<String>()
            for ((k, ev) in base) {
                val lv = map[k] ?: continue
                val ef = extractFormats(ev)
                val lf = extractFormats(lv)
                if (ef != lf) fmtErrors.add("$k: en=$ef vs $loc=$lf")
            }
            assertTrue("$loc has format specifier mismatches: ${fmtErrors.take(10)}", fmtErrors.isEmpty())
        }
    }

    @Test fun traditionalChineseLocalesContainZeroSimplifiedOnlyCharacters() {
        val scStrict = setOf(
            '设', '关', '开', '备', '显', '隐', '选', '图', '标', '体', '圆', '键', '动', '页', '边', '间',
            '宽', '长', '时', '锁', '闹', '钟', '历', '气', '乐', '电', '蓝', '红', '绿', '语', '简', '韩',
            '译', '连', '网', '扫', '导', '转', '储', '权', '许', '单', '双', '调', '缩', '读', '顺', '检',
            '项', '组', '块', '层', '阴', '浅', '顶', '竖', '栏', '盘', '软', '触', '弹', '线', '细', '认',
            '确', '还', '这', '们', '将', '对', '应', '产', '变', '质', '实', '风', '拟', '态', '缓', '阶',
            '迟', '随', '渐', '盖', '颜', '码', '输', '径', '录', '库', '状', '诊', '测', '验', '结', '败',
            '错', '详', '帮', '说', '议', '频', '声', '馈', '贴', '纸', '发', '为', '书', '买', '乱', '云',
            '亚', '亲', '亿', '仅', '从', '仓', '仪', '价', '众', '优', '伙', '会', '伟', '传', '伤', '伦',
            '伪', '佣', '侠', '侣', '侥', '侦', '侧', '侨', '侬', '俩', '俭', '债', '倾', '偿', '储', '催',
            '傲', '傻', '兑', '党', '兰', '兴', '养', '兽', '内', '冈', '册', '写', '军', '农', '冲', '决',
            '况', '冻', '净', '凄', '准', '凉', '减', '凑', '凤', '凭', '凯', '凳', '击', '函', '凿', '划',
            '刘', '则', '刚', '创', '删', '刹', '刽', '剂', '削', '剑', '剥', '剧', '劝', '办', '务', '励',
            '劳', '势', '勋', '匮', '区', '医', '华', '协', '卖', '卢', '厂', '厅', '压', '厕', '厢', '厦',
            '厩', '县', '叶', '团', '园', '围', '国', '圣', '场', '坛', '坝', '坞', '坟', '垄', '垒', '垦',
            '垫', '垮', '堕', '墙', '墟', '墩'
        )
        for (loc in listOf("values-zh-rTW", "values-zh-rHK", "values-zh-rMO")) {
            // `garaho_language_names.xml` is deliberately identical in all 14 locales: the four
            // Chinese options are universal native endonyms (简体中文（中国大陆）, 繁體中文（中國台灣）…),
            // so the Simplified Mainland endonym is expected in the Traditional locale tables.
            // Every other string in these locales must still be free of Simplified-only glyphs.
            val map = parseLocaleStrings(loc, skipFiles = setOf("garaho_language_names.xml"))
            val leaks = mutableListOf<String>()
            for ((k, v) in map) {
                val bad = v.filter { it in scStrict }
                if (bad.isNotEmpty()) leaks.add("$k ($bad): $v")
            }
            assertTrue("$loc has Simplified-only leaks: ${leaks.take(10)}", leaks.isEmpty())
        }
    }

    @Test fun japaneseContainsZeroArchaicSeigyoAndModernizesControlCenter() {
        val ja = parseLocaleStrings("values-ja")
        val bad = ja.filterValues { it.contains("制御") }
        assertTrue("values-ja must not contain dated 制御: ${bad.entries.take(10)}", bad.isEmpty())
        assertEquals("ライトブルー", ja["settings_v2_badge_style_blue"])
    }

    @Test fun cjkAndKoreanContainZeroVerbatimEnglishLeaks() {
        val en = parseLocaleStrings("values")
        val allow = setOf(
            "35Garaho", "KYF42", "Wi-Fi", "Bluetooth", "HEX", "Hex", "TTF/OTF", "VHENSSans",
            "Open-Meteo", "Open-Meteo · CC BY 4.0", "GPS", "RGB", "ARGB", "USB", "NFC", "SIM",
            "PIN", "IMEI", "DPI", "HTTP", "HTTPS", "URL", "GET URL · HTTPS", "JSON", "ZIP", "PNG",
            "APK", "OK", "OFF", "ON", "MD2", "12-Key", "24h", "12h", "am/pm", "AM/PM", "N/A",
            "0123456789 · ABC abc · 35Garaho",
            "The quick brown fox jumps over the lazy dog",
            "QWeather", "OpenWeather", "Seniverse", "Seniverse · SSL", "WeatherAPI", "OpenWeatherMap",
            "API", "Kyocera"
        )
        val asciiWord = Regex("[A-Za-z]{3,}")
        for (loc in listOf("values-ko", "values-ja", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO")) {
            val map = parseLocaleStrings(loc)
            val leaks = mutableListOf<String>()
            for ((k, v) in map) {
                val ev = en[k] ?: continue
                if (v.isNotEmpty() && v == ev && v !in allow && asciiWord.containsMatchIn(v) && !v.contains("気象庁")) {
                    leaks.add("$k = '$v'")
                }
            }
            assertTrue("$loc has verbatim English leaks: ${leaks.take(15)}", leaks.isEmpty())
        }
    }

    @Test fun noHardcodedThreeLangHelperRemainsInGarahoUiSources() {
        val uiFiles = listOf(
            "zes/grh/core/keypad/SoftkeyBarView.kt",
            "zes/grh/garaho/ControlCenterScreen.kt",
            "zes/grh/garaho/DetailPages.kt",
            "zes/grh/garaho/GarahoDrawerView.kt",
            "zes/grh/garaho/GarahoHomeCoordinator.kt",
            "zes/grh/garaho/GarahoPermissionsScreen.kt",
            "zes/grh/garaho/GarahoSettingsScreen.kt",
            "zes/grh/garaho/HiddenAppsDialog.kt",
            "zes/grh/garaho/KeypadColorEditor.kt",
            "zes/grh/garaho/KeypadSubGridEditorDialog.kt",
            "zes/grh/garaho/MusicControlScreen.kt",
            "zes/grh/garaho/OptionPickerPopup.kt",
            "zes/grh/garaho/SetupWizardDialog.kt",
            "zes/grh/garaho/ContextMenuDialog.kt"
        )
        for (rel in uiFiles) {
            val src = File(javaDir, rel).readText()
            assertTrue(
                "$rel must not retain hardcoded 3-language fun t(zh, ja, en)",
                !src.contains("fun t(zh: String, ja: String, en: String)")
            )
        }
    }

    @Test fun traditionalChineseLocalesHaveZeroMainlandTermLeaks() {
        // Terms whose characters are valid Traditional but whose usage is Mainland-specific.
        // (Simplified forms such as 设置/应用/网络 are already covered by the codepoint test.)
        val mainland = listOf(
            "界面", "保存", "搜索", "应用", "卸载", "默认", "自定义", "竖屏", "横屏",
            "刷新", "壁纸", "飞行模式", "软件", "字体", "网络", "文件", "文件夹",
            "视频", "音频", "信息", "登录", "缓存", "加载", "截图", "触摸", "点击",
            "屏幕", "后台", "账号", "默認", "自定義", "緩存", "卸載", "登錄",
            "服務器", "賬號"
        )
        for (loc in listOf("values-zh-rTW", "values-zh-rHK", "values-zh-rMO")) {
            val map = parseLocaleStrings(loc)
            val leaks = mutableListOf<String>()
            for ((k, v) in map) {
                for (term in mainland) {
                    if (v.contains(term)) leaks.add("$loc $k leaks 「$term」: ${v.take(80)}")
                }
            }
            assertTrue("Mainland terminology leaks: ${leaks.take(15)}", leaks.isEmpty())
        }
    }

    @Test fun taiwanAndHongKongMacauUseDistinctRegionalVocabulary() {
        val tw = parseLocaleStrings("values-zh-rTW")
        val hk = parseLocaleStrings("values-zh-rHK")
        val mo = parseLocaleStrings("values-zh-rMO")
        fun hits(map: Map<String, String>, term: String) = map.values.count { it.contains(term) }

        // Required shared Traditional terms: 介面/儲存/搜尋/套用/解除安裝/預設/自訂/直向/橫向/重新整理.
        val shared = listOf("介面", "儲存", "搜尋", "套用", "解除安裝", "預設", "自訂", "直向", "橫向", "重新整理")
        for ((name, map) in listOf("TW" to tw, "HK" to hk, "MO" to mo)) {
            for (term in shared) assertTrue("$name should use $term", hits(map, term) > 0)
        }

        // Taiwan: 桌布/飛航模式/字型/軟體/網路.
        for (term in listOf("桌布", "飛航模式", "字型", "軟體", "網路")) {
            assertTrue("TW should use $term", hits(tw, term) > 0)
        }
        for (term in listOf("牆紙", "飛行模式", "字體", "軟件", "網絡")) {
            assertTrue("TW must not use HK/MO term $term", hits(tw, term) == 0)
        }
        // Hong Kong & Macau: 牆紙/飛行模式/字體/軟件/網絡.
        for ((name, map) in listOf("HK" to hk, "MO" to mo)) {
            for (term in listOf("牆紙", "飛行模式", "字體", "軟件", "網絡")) {
                assertTrue("$name should use $term", hits(map, term) > 0)
            }
            for (term in listOf("桌布", "飛航模式", "字型", "軟體", "網路")) {
                assertTrue("$name must not use TW term $term", hits(map, term) == 0)
            }
        }

        // Tap wording: Taiwan 點選 vs Hong Kong/Macau 點擊 (a natural regional split).
        assertTrue("TW should use 點選", hits(tw, "點選") > 0 && hits(tw, "點擊") == 0)
        assertTrue("HK/MO should use 點擊", hits(hk, "點擊") > 0 && hits(hk, "點選") == 0)

        // TW vs HK/MO must differ broadly (not a naive S2T copy); HK vs MO must not be an
        // identical fallback either: Macau keeps its own authentic 手提電話 wording.
        val twHkDiff = tw.keys.count { tw[it] != hk[it] }
        assertTrue("TW vs HK should differ on many keys, got $twHkDiff", twHkDiff > 100)
        val hkMoDiff = hk.keys.filter { hk[it] != mo[it] }
        assertTrue("HK vs MO must differ (not a copy-paste fallback), got ${hkMoDiff.size}", hkMoDiff.size >= 5)
        assertTrue("MO should use 手提電話", hits(mo, "手提電話") > 0)
        assertTrue("MO keeps distinct weather wording", hits(hk, "間中多雲") != hits(mo, "間中多雲"))
        assertTrue("HK should keep 手機", hits(hk, "手機") > 0)
    }
}
