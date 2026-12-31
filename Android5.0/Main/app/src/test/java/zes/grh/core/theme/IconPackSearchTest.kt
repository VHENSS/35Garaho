package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

/**
 * Verifies pure-JVM custom icon-pack keyword search index across raw drawable names,
 * humanized token splits, appfilter.xml aliases, localized app labels, ranking, and 3k+ scale.
 */
class IconPackSearchTest {

    @Test
    fun normalizesSeparatorsAndCamelCase() {
        assertEquals("ic google maps", IconSearchIndex.normalizeTokens("ic_google_maps"))
        assertEquals("google maps 24", IconSearchIndex.normalizeTokens("googleMaps24"))
        assertEquals("com android camera", IconSearchIndex.normalizeTokens("com.android.camera"))
        assertEquals("wechat pay", IconSearchIndex.normalizeTokens("wechat-pay"))
    }

    @Test
    fun filtersByDrawableNameSplitWordsAppFilterAliasesAndLabels() {
        val entries = listOf(
            IconSearchIndex.buildEntry(
                "ic_camera_pro",
                appFilterAliases = listOf("com.android.camera", "CameraActivity"),
                appLabels = listOf("相机")
            ),
            IconSearchIndex.buildEntry(
                "google_maps",
                appFilterAliases = listOf("com.google.android.apps.maps", "MapsActivity"),
                appLabels = listOf("地图")
            ),
            IconSearchIndex.buildEntry(
                "mm_chat",
                appFilterAliases = listOf("com.tencent.mm", "LauncherUI"),
                appLabels = listOf("微信", "WeChat")
            ),
            IconSearchIndex.buildEntry(
                "browser_alt",
                appFilterAliases = listOf("com.android.chrome", "Main"),
                appLabels = listOf("Chrome")
            )
        )

        // Empty query returns full catalog unchanged.
        assertEquals(entries, IconSearchIndex.filter(entries, ""))
        assertEquals(entries, IconSearchIndex.filter(entries, "   "))

        // Case-insensitive drawable name match.
        val cam = IconSearchIndex.filter(entries, "CAM")
        assertEquals(listOf("ic_camera_pro"), cam.map { it.drawableName })

        // Humanized multi-token AND match.
        val maps = IconSearchIndex.filter(entries, "google map")
        assertEquals(listOf("google_maps"), maps.map { it.drawableName })

        // Matches appfilter.xml package name even when drawable name is unrelated.
        val chrome = IconSearchIndex.filter(entries, "chrome")
        assertEquals(listOf("browser_alt"), chrome.map { it.drawableName })

        // Matches localized installed app label.
        val wechatZh = IconSearchIndex.filter(entries, "微信")
        assertEquals(listOf("mm_chat"), wechatZh.map { it.drawableName })
        val wechatEn = IconSearchIndex.filter(entries, "WECHAT")
        assertEquals(listOf("mm_chat"), wechatEn.map { it.drawableName })

        // Non-matching query produces empty list cleanly (drives quiet empty state).
        assertTrue(IconSearchIndex.filter(entries, "zzzz_nonexistent").isEmpty())
    }

    @Test
    fun ranksPrefixAndWordMatchesAheadOfAliasOnlyMatches() {
        val entries = listOf(
            IconSearchIndex.buildEntry("alt_icon", appFilterAliases = listOf("com.mail.client")),
            IconSearchIndex.buildEntry("ic_mail_round"),
            IconSearchIndex.buildEntry("mail_default")
        )
        val ranked = IconSearchIndex.filter(entries, "mail").map { it.drawableName }
        assertEquals(listOf("mail_default", "ic_mail_round", "alt_icon"), ranked)
    }

    @Test
    fun handlesLargeIconPackFastWithoutStutter() {
        val large = (0 until 3500).map { i ->
            val name = when (i) {
                1234 -> "ic_weather_sunny"
                2468 -> "weather_radar_pro"
                else -> "ic_pack_item_$i"
            }
            IconSearchIndex.buildEntry(name, appFilterAliases = listOf("org.example.app$i"))
        }
        var result: List<IconSearchEntry> = emptyList()
        val elapsedMs = measureTimeMillis {
            result = IconSearchIndex.filter(large, "weather")
        }
        assertEquals(listOf("weather_radar_pro", "ic_weather_sunny"), result.map { it.drawableName })
        assertTrue("3,500-icon search should finish quickly (<250ms), took ${elapsedMs}ms", elapsedMs < 250L)
    }
}
