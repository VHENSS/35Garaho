package zes.grh.ui.launcher

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import zes.grh.core.grid.Tile
import java.io.ByteArrayInputStream

class BackupTest {
    private val pinned = listOf(Tile("clock", 4, 4, 0, 0), Tile("pkg/.App", 1, 1, 14, 14))
    private val tiled = listOf(Tile("pkg/.App", 2, 2, 0, 0), Tile("controls", 4, 2, 2, 0))
    private val hidden = setOf("pkg/pkg.Activity", "test.app/.Hidden")

    private fun array(tiles: List<Tile>) = JSONArray().apply { tiles.forEach { put(it.json()) } }

    private fun source(): Map<String, Any> = mapOf(
        "tiles" to array(pinned).toString(),
        "tilesAll" to array(tiled).toString(),
        "hidden" to hidden,
        "cols" to 15, "rows" to 15, "paged" to true, "stretch" to false,
        "widgets.monday" to true, "visual.theme" to 2
    )

    // Independent fixture so decoder tests cannot pass solely because the encoder
    // makes the same mistake. Tile arrays in the file are native JSON arrays.
    private fun fixture() = JSONObject().put("format", "zes.grh").put("version", 1).put("desktop",
        JSONObject().put("cols", 15).put("rows", 15).put("tiles", array(pinned))
            .put("hidden", JSONArray(hidden)).put("widgets.monday", true).put("visual.theme", 2))

    private fun reject(label: String, action: () -> Unit) {
        try {
            action()
            fail("Accepted invalid backup: $label")
        } catch (_: IllegalArgumentException) {
        } catch (_: org.json.JSONException) {
        } catch (_: java.io.IOException) {
        }
    }

    private fun verifyRestored(map: Map<String, Any>) {
        assertEquals(pinned, Tile.parse(JSONArray(map["tiles"] as String)))
        assertEquals(tiled, Tile.parse(JSONArray(map["tilesAll"] as String)))
        assertEquals(hidden, map["hidden"])
        for ((key, value) in source()) {
            if (key != "tiles" && key != "tilesAll") assertEquals(key, value, map[key])
        }
    }

    @Test fun roundTripPreservesBothLayoutsPreferenceTypesAndHiddenSet() {
        val wire = Backup.encode(source())
        val envelope = JSONObject(wire)
        assertEquals("zes.grh", envelope.getString("format"))
        assertEquals(1, envelope.getInt("version"))
        val desktop = envelope.getJSONObject("desktop")
        assertEquals(pinned, Tile.parse(desktop.getJSONArray("tiles")))
        assertEquals(tiled, Tile.parse(desktop.getJSONArray("tilesAll")))
        assertEquals(hidden.size, desktop.getJSONArray("hidden").length())
        val restored = Backup.decode(wire)
        verifyRestored(restored)
        verifyRestored(Backup.read(Backup.encode(restored).byteInputStream()))
    }

    @Test fun independentFileCanRestoreSmallAndLargeGridSettings() {
        for (size in listOf(1, 15)) {
            val document = fixture()
            document.getJSONObject("desktop").put("cols", size).put("rows", size)
            val map = Backup.read(document.toString().byteInputStream())
            assertEquals(size, map["cols"])
            assertEquals(size, map["rows"])
            assertEquals(hidden, map["hidden"])
            assertEquals(pinned, Tile.parse(JSONArray(map["tiles"] as String)))
            assertEquals(true, map["widgets.monday"])
            assertEquals(2, map["visual.theme"])
        }
    }

    @Test fun exportOmitsUnknownPreferencesAndPrivateWeatherData() {
        val extras = listOf("unknown.pref", "weather.key", "weather.headers", "weather.url", "weather_private",
            "weather_cache", "key.QWEATHER", "apiKey", "token")
        val wire = Backup.encode(source() + extras.associateWith { "PRIVATE_SENTINEL" })
        val output = JSONObject(wire).getJSONObject("desktop")
        extras.forEach { assertFalse(it, output.has(it)) }
        assertFalse(wire.contains("PRIVATE_SENTINEL"))
        verifyRestored(Backup.decode(wire))
    }

    @Test fun invalidEnvelopeOrVersionIsNotRestored() {
        for (version in listOf(0, 2, "1", false)) {
            reject("version $version") { Backup.decode(fixture().put("version", version).toString()) }
        }
        reject("foreign format") { Backup.decode(fixture().put("format", "other").toString()) }
        reject("no desktop") { Backup.decode(fixture().apply { remove("desktop") }.toString()) }
        reject("wrong desktop type") { Backup.decode(fixture().put("desktop", JSONArray()).toString()) }
        reject("truncated file") { Backup.read("{".byteInputStream()) }
    }

    @Test fun wrongFieldTypesAndOutOfRangeDimensionsAreRejected() {
        val invalid = listOf(
            "cols" to 0, "cols" to 17, "rows" to -1, "rows" to 17,
            "cols" to "15", "rows" to 2.5, "widgets.monday" to 1, "paged" to "true",
            "visual.theme" to false, "hidden" to "pkg/.Main", "tiles" to JSONObject()
        )
        for ((key, value) in invalid) {
            val document = fixture()
            document.getJSONObject("desktop").put(key, value)
            reject("$key=$value") { Backup.decode(document.toString()) }
        }
    }

    @Test fun openingStyleAndCustomTimingRoundTripAsIndependentFields() {
        for (style in 0..7) for (preset in listOf(5, 6)) {
            val motion = mapOf(
                "motion.open" to style, "motion.preset" to preset, "motion.duration" to 527,
                "motion.p0" to 183, "motion.p1" to 1300, "motion.p2" to 1000, "motion.p3" to 0
            )
            val restored = Backup.decode(Backup.encode(source() + motion))
            for ((key, value) in motion) assertEquals(key, value, restored[key])
            assertEquals(motion, Backup.decodeFields(Backup.fieldsJson(motion), false))
        }
    }

    @Test fun outOfRangeMotionFieldsAreRejectedBeforeRestore() {
        val ranges = mapOf(
            "motion.open" to 0..7, "motion.followMode" to 0..1, "motion.preset" to 0..9,
            "motion.duration" to 100..2000, "motion.closeDuration" to 100..2000,
            "motion.maskDurationMs" to 0..1000,
            "motion.p0" to 0..1000, "motion.p1" to 0..1300, "motion.p2" to 0..1000, "motion.p3" to 0..1300
        )
        for ((key, valid) in ranges) for (value in listOf(valid.first - 1, valid.last + 1)) {
            val document = fixture()
            document.getJSONObject("desktop").put(key, value)
            reject("$key=$value") { Backup.decode(document.toString()) }
        }
    }

    @Test fun repeatedOrImpossibleTilesAreRejectedBeforeRestore() {
        for (tiles in listOf(pinned + pinned.first().copy(col = 8), listOf(Tile("controls", 4, 4)),
            listOf(Tile("clock", 4, 4, 0, 20001)), listOf(Tile("pkg/.Main", 1, 1, 20001, 0)))) {
            val document = fixture()
            document.getJSONObject("desktop").put("tiles", array(tiles))
            reject(tiles.toString()) { Backup.decode(document.toString()) }
        }
    }

    @Test fun boundedStreamAcceptsExactlyFourMiBAndRejectsOneMoreByte() {
        val limit = 4 * 1024 * 1024
        // Leading whitespace is valid JSON, so a failure cannot be caused by invalid trailing syntax.
        val valid = fixture().toString().toByteArray(Charsets.UTF_8)
        fun padded(length: Int): ByteArrayInputStream {
            val bytes = ByteArray(length) { 32 }
            valid.copyInto(bytes, length - valid.size)
            return ByteArrayInputStream(bytes)
        }
        assertEquals(hidden, Backup.read(padded(limit))["hidden"])
        reject("size > 4 MiB") { Backup.read(padded(limit + 1)) }
    }

    @Test fun dshSwitchFlagsAndWeatherPrivateLeavesRoundTripInLegacyCodec() {
        val extra = mapOf(
            "motion.openEnabled" to false, "motion.closeEnabled" to false, "motion.editEnabled" to false,
            "motion.openStyle" to "TRADITIONAL", "motion.closeStyle" to "MODERN",
            "motion.customCurve" to true,
            "motion.showIconOnOpenMask" to false, "motion.showIconOnCloseMask" to true, "motion.openMaskEnabled" to true, "motion.closeMaskEnabled" to false,
            "motion.maskDurationMs" to 235, "motion.maskColor" to 0xFF1C1F24.toInt(),
            "motion.keepConstantCornerRadius" to true, "motion.drawerLayeredAnimEnabled" to true,
            "motion.overlay" to true, "motion.overlayIcon" to false,
            "motion.closeOverlay" to false, "motion.closeOverlayIcon" to false,
            "motion.openTileFade" to false, "motion.closeTileFade" to true,
            "widgets.alarm.weekday" to false, "widgets.alarm.countdown" to false, "widgets.alarm.accent" to false,
            "gesture.swipeDrawer" to false, "gesture.swipeSettings" to true
        )
        val restored = Backup.decode(Backup.encode(source() + extra))
        for ((k, v) in extra) assertEquals(k, v, restored[k])
        // Older backups referencing removed presets migrate safely without crashing.
        val legacyFlying = fixture()
        legacyFlying.getJSONObject("desktop").put("motion.openStyle", "FLYING_TILES")
        legacyFlying.getJSONObject("desktop").put("motion.closeStyle", "FLYING_TILES")
        val migrated = Backup.decode(legacyFlying.toString())
        assertEquals("FLIPPING_TILE_PRO", migrated["motion.openStyle"])
        assertEquals("FLIPPING_TILE_PRO", migrated["motion.closeStyle"])
        val legacyPro = fixture()
        legacyPro.getJSONObject("desktop").put("motion.openStyle", "TRADITIONAL_PRO")
        legacyPro.getJSONObject("desktop").put("motion.closeStyle", "MODERN_PRO")
        legacyPro.getJSONObject("desktop").put("motion.open", 7)
        legacyPro.getJSONObject("desktop").put("motion.close", 6)
        val migratedPro = Backup.decode(legacyPro.toString())
        assertEquals("TRADITIONAL", migratedPro["motion.openStyle"])
        assertEquals("MODERN", migratedPro["motion.closeStyle"])
        assertEquals(7, migratedPro["motion.open"])
        assertEquals(6, migratedPro["motion.close"])
        val props = setOf("motion.openEnabled", "motion.closeEnabled", "motion.editEnabled",
            "motion.openStyle", "motion.closeStyle", "motion.customCurve",
            "motion.duration", "motion.closeDuration",
            "motion.showIconOnOpenMask", "motion.showIconOnCloseMask", "motion.maskIconSizeDp",
            "motion.maskDurationMs", "motion.maskColor",
            "motion.keepConstantCornerRadius", "motion.drawerLayeredAnimEnabled",
            "motion.openTileFade", "motion.closeTileFade", "motion.followMode",
            "tile.layout.2x1", "tile.layout.4x2", "tile.layout.1x2", "tile.layout.2x4",
            "widgets.alarm.weekday", "widgets.alarm.countdown", "widgets.alarm.accent",
            "gesture.swipeDrawer", "gesture.swipeSettings", "gapLinked")
        assertTrue(BackupCatalog.leaves.values.flatMap { it.keys }.containsAll(props))
        assertEquals(350, BackupCatalog.defaultValue("motion.duration"))
        assertEquals(350, BackupCatalog.defaultValue("motion.closeDuration"))
        val badStyle = fixture()
        badStyle.getJSONObject("desktop").put("motion.openStyle", "UNKNOWN_BRAND")
        reject("unknown openStyle") { Backup.decode(badStyle.toString()) }
    }

    @Test fun rectTileLayoutsRoundTripAndRejectInvalidValues() {
        for (size in RectTileSpec.SIZES) {
            val spec = RectTileSpec.defaultFor(size)
            spec.iconX = 2; spec.iconY = 3; spec.iconSize = 84
            spec.labelDir = 1; spec.labelWeight = 4; spec.labelSize = 30
            val raw = spec.toJsonString()
            val key = RectTileSpec.prefKey(size)
            val restored = Backup.decode(Backup.encode(source() + (key to raw)))
            assertEquals(raw, restored[key])
            val parsed = RectTileSpec.parse(size, restored[key] as String)!!
            assertEquals(84, parsed.iconSize)
            assertEquals(4, parsed.labelWeight)
            assertEquals(1, parsed.labelDir)
            val bad = fixture()
            bad.getJSONObject("desktop").put(key, """{"is":999}""")
            reject("invalid rect tile $size") { Backup.decode(bad.toString()) }
        }
    }

    @Test fun allSupportedLanguagesRoundTripInBackupCodec() {
        for (tag in listOf("") + zes.grh.core.Languages.tags) {
            val restored = Backup.decode(Backup.encode(source() + ("lang" to tag) + ("gapLinked" to false)))
            assertEquals(tag, restored["lang"])
            assertEquals(false, restored["gapLinked"])
        }
        val bad = fixture()
        bad.getJSONObject("desktop").put("lang", "invalid-XX")
        reject("unsupported lang") { Backup.decode(bad.toString()) }
    }

    @Test fun presetListIsValidatedAndRoundTripsAsOnePortableField() {
        val values = JSONObject().put("cols", 12).put("visual.theme", 1).put("paged", true)
        val presets = JSONArray().put(JSONObject().put("name", "Desk").put("time", 7L).put("values", values)).toString()
        val restored = Backup.decode(Backup.encode(source() + ("local_presets" to presets)))
        assertEquals(presets, restored["local_presets"])
        assertEquals(3, BackupCatalog.defaultValue("cols"))
        assertEquals(0, BackupCatalog.defaultValue("top"))
        assertEquals(10, BackupCatalog.defaultValue("left"))
        assertEquals(10, BackupCatalog.defaultValue("gapX"))
        assertEquals(true, BackupCatalog.defaultValue("gesture.swipeDrawer"))
    }

    @Test fun nestedOrWrongPresetValuesAreRejected() {
        val nested = JSONArray().put(JSONObject().put("name", "Bad").put("time", 1L)
            .put("values", JSONObject().put("local_presets", "[]"))).toString()
        reject("nested presets") { Backup.validatePresets(nested) }
        val badType = JSONArray().put(JSONObject().put("name", "Bad").put("time", 1L)
            .put("values", JSONObject().put("cols", 99))).toString()
        reject("bad preset field") { Backup.validatePresets(badType) }
    }

    @Test fun individualSelectionAndDefaults() {
        val leaves = BackupCatalog.leaves.values
        assertTrue(leaves.all { it.keys.size<=1 && it.assets.size<=1 })
        val key = "widgets.part.calendar.day.scale"
        val one = leaves.single { key in it.keys }
        assertEquals(setOf(key),BackupCatalog.desktopFields(setOf(one.id)))
        val values = BackupCatalog.desktopFields(BackupCatalog.allIds).mapNotNull { k ->
            BackupCatalog.defaultValue(k)?.let { k to it }
        }.toMap()
        val flat=Backup.fieldsJson(values)
        assertEquals(values.keys, Backup.decodeFields(flat,false).keys)
        assertTrue("key.CUSTOM" in BackupCatalog.privateFields(BackupCatalog.allIds))
        assertTrue(BackupAsset.LOCK_WALL in BackupCatalog.assets(BackupCatalog.allIds))
    }

    @Test fun restoreRollsBackOnCommitFailure() {
        val dir=java.nio.file.Files.createTempDirectory("restore").toFile()
        try {
            val original=dir.resolve("wall").apply { writeText("old") }
            val fresh=dir.resolve("new").apply { writeText("selected") }
            val font=dir.resolve("font")
            val staged=dir.resolve("font-staged").apply { writeText("new font") }
            val failure=runCatching {
                BackupArchive.installBatch(dir,listOf(fresh to original,staged to font)) { error("interrupted") }
            }
            assertTrue(failure.isFailure)
            assertEquals("old",original.readText())
            assertFalse(font.exists())
        } finally { dir.deleteRecursively() }
    }
}
