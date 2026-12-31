package zes.grh.ui.launcher

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import zes.grh.core.grid.Tile
import zes.grh.core.theme.ThemePolicy

/**
 * Pure-JVM coverage for the preferences that the live 35Garaho configuration classes write
 * (KeyConfig, FocusAndLayerConfig, DrawerPrefs, SoftkeyConfig, FontManager, window corner
 * radius) and for the `.vhlbackup` v2 grouping that carries them.
 *
 * These keys are deliberately NOT derived from Backup.kt: they mirror the literal names and
 * value ranges of the configuration classes so an omitted whitelist entry is a test failure.
 */
class BackupPrefsTest {
    private class MemoryPrefs : SharedPreferences {
        val values = linkedMapOf<String, Any>()

        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            values[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removed = linkedSetOf<String>()
            private var cleared = false
            private fun set(key: String, value: Any?): SharedPreferences.Editor { pending[key] = value; return this }
            override fun putString(key: String, value: String?) = set(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?) = set(key, values?.toMutableSet())
            override fun putInt(key: String, value: Int) = set(key, value)
            override fun putLong(key: String, value: Long) = set(key, value)
            override fun putFloat(key: String, value: Float) = set(key, value)
            override fun putBoolean(key: String, value: Boolean) = set(key, value)
            override fun remove(key: String): SharedPreferences.Editor { pending.remove(key); removed.add(key); return this }
            override fun clear(): SharedPreferences.Editor { pending.clear(); removed.clear(); cleared = true; return this }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (cleared) values.clear()
                removed.forEach { values.remove(it) }
                for ((key, value) in pending) if (value == null) values.remove(key) else values[key] = value
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    private fun prefs(values: Map<String, Any>): MemoryPrefs = MemoryPrefs().apply { this.values.putAll(values) }

    private val tiles: String = JSONArray().put(Tile("clock", 4, 4, 0, 0).json()).toString()

    /**
     * Every non-legacy preference family that must survive a `.vhlbackup` round trip.
     * Key names are the literals from KeyProfile.kt / FocusAndLayerStyle.kt /
     * GarahoDrawerView.kt (DrawerPrefs) / SoftkeyBarView.kt / Home.kt (font.weight).
     */
    private val realKeys: Map<String, List<String>> = mapOf(
        "KeyConfig" to listOf(
            "key.profile", "key.learned.kc", "key.learned.sc",
            "key.debounceMs", "key.longPressMs", "key.doublePressMs",
            "key.repeatInitialMs", "key.repeatIntervalMs", "key.repeatAccel",
            "key.sound", "key.vibrate", "key.twoLayerTimeoutMs",
            "key.defaultLeft", "key.defaultRight", "key.statusBarSwap",
            "key.oem.mail", "key.oem.browser", "key.oem.camera", "key.oem.tv",
            "key.oem.side1", "key.oem.side2"
        ) + (0..9).flatMap { listOf("key.g1.$it", "key.g2.$it") },
        "FocusAndLayerConfig" to listOf(
            "tile.bgOpacity", "tile.fgOpacity", "tile.textShadow", "tile.textStroke",
            "tile.iconShadow", "tile.hideIcons", "tile.layerOverrides", "labels",
            "focus.style", "focus.color", "focus.strokeDp", "focus.opacity", "focus.radiusDp",
            "focus.scalePct", "focus.shadow", "focus.textColor", "focus.anim", "focus.animMs",
            "focus.infoReveal", "focus.infoRevealPlace",
            "num.badges", "num.badgeRight", "num.badgeSp", "num.badgeAlpha", "num.directLaunch",
            "num.multiCellAny", "num.largeMode", "num.homeNamePick",
            "nav.wrapRowEdges", "perf.lowSpecMode", "edit.moveMode",
            "anim.focusMove", "anim.menuSelect", "anim.okPress", "anim.softkeyFeedback",
            "anim.verticalScroll", "anim.scrollBounce"
        ),
        "DrawerPrefs" to listOf(
            "garaho.drawer.openAnim", "garaho.drawer.closeAnim", "garaho.drawer.hideTopHint",
            "drawer.searchLang"
        ),
        "SoftkeyConfig" to listOf(
            "softkey.engine", "softkey.autoHideSysNav", "softkey.mode", "softkey.style",
            "softkey.heightDp", "softkey.bgColor", "softkey.bgOpacity", "softkey.fontSp",
            "softkey.boldCenter", "softkey.dividerW", "softkey.hideInDefault"
        ),
        "WindowCornerAndFont" to listOf("dialog.corner", "dialog.cornerMode", "font.weight"),
        "FourEdgeMargins" to listOf("marginLeft", "marginRight", "marginTop", "marginBottom"),
        "ModernThemeAndWallUri" to listOf(
            "visual.wallUri", "visual.dynamicWallUri",
            "visual.wall", "visual.dynamicWall",
            "visual.wallDim", "visual.blur", "visual.blurRadius"
        ),
        "DrawerBackdropMusicAndAspect" to listOf(
            "garaho.drawer.backdropOpacity", "garaho.drawer.backdropBlur",
            "garaho.drawer.backdropBlurRadius", "garaho.drawer.backdropColorMode",
            "garaho.drawer.backdropCustomColor", "garaho.grid.aspectMode",
            "garaho.music.openAnim", "garaho.music.closeAnim"
        ),
        "NotificationPanel" to listOf("garaho.notif.panel"),
        "NonHomeAppAnim" to listOf("motion.nonHomeOpen", "motion.nonHomeClose"),
        "DrawerStyleAndMaskExit" to listOf(
            "garaho.drawer.openStyle", "garaho.drawer.closeStyle",
            "motion.maskExitStyle", "motion.maskExitDuration"
        ),
        "HangupTopAction" to listOf("garaho.hangup.topMode"),
        "CallKeyAction" to listOf("garaho.callKey.action"),
        "UxPreferences" to listOf(
            "advancedCustomizationEnabled", "optionPickerPopupEnabled", "statusBarIconMode",
            "drawer.followHomeCornerRadius", "drawer.tileCornerRadius",
            "screenCornerEnabled", "screenCornerRadius", "controlCenter.showShortcutHints"
        ),
        "HomeDrawerTextColor" to listOf(
            "visual.textColorMode", "visual.textColorValue", "visual.backdropTone",
            "garaho.drawer.textColorMode", "garaho.drawer.textColorValue"
        )
    )

    /** Values written by the live config classes; deliberately non-default everywhere possible. */
    private fun realValues(): Map<String, Any> {
        val learnedKc = JSONObject()
            .put("131", "SOFT_LEFT_TOP").put("132", "SOFT_RIGHT_TOP")
            .put("133", "SOFT_LEFT_BOTTOM").put("134", "SOFT_RIGHT_BOTTOM")
            .put("28", "BACK").toString()
        val learnedSc = JSONObject()
            .put("59", "SOFT_LEFT_TOP").put("60", "SOFT_RIGHT_TOP")
            .put("61", "SOFT_LEFT_BOTTOM").put("62", "SOFT_RIGHT_BOTTOM")
            .put("116", "BACK").toString()
        val overrides = JSONObject().put("pkg/.App", JSONObject()
            .put("bgOpacity", 40).put("fgOpacity", 90).put("bgColor", 0xFF102030.toInt())
            .put("hideIcon", true).put("hideLabel", false)).toString()
        val out = linkedMapOf<String, Any>(
            // KeyConfig: five learned slots carry both keyCode and scanCode maps.
            "key.profile" to "kyocera",
            "key.learned.kc" to learnedKc,
            "key.learned.sc" to learnedSc,
            "key.debounceMs" to 42,
            "key.longPressMs" to 520,
            "key.doublePressMs" to 300,
            "key.repeatInitialMs" to 400,
            "key.repeatIntervalMs" to 120,
            "key.repeatAccel" to true,
            "key.sound" to true,
            "key.vibrate" to true,
            "key.twoLayerTimeoutMs" to 2500,
            "key.defaultLeft" to "action:drawer",
            "key.defaultRight" to "action:settings",
            "key.statusBarSwap" to true,
            "key.oem.mail" to "action:mail",
            "key.oem.browser" to "action:search",
            "key.oem.camera" to "action:camera",
            "key.oem.tv" to "app:com.example/.Tv",
            "key.oem.side1" to "action:control_center",
            "key.oem.side2" to "action:music",
            // FocusAndLayerConfig: layers, focus visuals, numeric badges, navigation and animation.
            "tile.bgOpacity" to 55,
            "tile.fgOpacity" to 90,
            "tile.textShadow" to true,
            "tile.textStroke" to true,
            "tile.iconShadow" to false,
            "tile.hideIcons" to true,
            "tile.layerOverrides" to overrides,
            "labels" to false,
            "focus.style" to 5,
            "focus.color" to 0xFF112233.toInt(),
            "focus.strokeDp" to 6,
            "focus.opacity" to 70,
            "focus.radiusDp" to 18,
            "focus.scalePct" to 108,
            "focus.shadow" to false,
            "focus.textColor" to 0xFF445566.toInt(),
            "focus.anim" to 3,
            "focus.animMs" to 180,
            "focus.infoReveal" to true,
            "focus.infoRevealPlace" to 1,
            "num.badges" to false,
            "num.badgeRight" to true,
            "num.badgeSp" to 14,
            "num.badgeAlpha" to 60,
            "num.directLaunch" to false,
            "num.multiCellAny" to false,
            "num.largeMode" to 2,
            "num.homeNamePick" to true,
            "nav.wrapRowEdges" to true,
            "perf.lowSpecMode" to true,
            "edit.moveMode" to 2,
            "anim.focusMove" to false,
            "anim.menuSelect" to false,
            "anim.okPress" to false,
            "anim.softkeyFeedback" to false,
            "anim.verticalScroll" to false,
            "anim.scrollBounce" to false,
            // DrawerPrefs: independent open/close animation switches and the top hint bar.
            "garaho.drawer.openAnim" to false,
            "garaho.drawer.closeAnim" to false,
            "garaho.drawer.hideTopHint" to true,
            "garaho.drawer.backdropOpacity" to 55,
            "garaho.drawer.backdropBlur" to true,
            "garaho.drawer.backdropBlurRadius" to 14,
            "garaho.drawer.backdropColorMode" to 3,
            "garaho.drawer.backdropCustomColor" to 0xFF334455.toInt(),
            "garaho.grid.aspectMode" to 1,
            "garaho.music.openAnim" to false,
            "garaho.music.closeAnim" to false,
            "garaho.notif.panel" to 1,
            "motion.nonHomeOpen" to 3,
            "motion.nonHomeClose" to 4,
            "garaho.drawer.openStyle" to 2,
            "garaho.drawer.closeStyle" to 3,
            "motion.maskExitStyle" to 4,
            "motion.maskExitDuration" to 480,
            "garaho.hangup.topMode" to 2,
            "garaho.callKey.action" to 1,
            "advancedCustomizationEnabled" to true,
            "optionPickerPopupEnabled" to false,
            "statusBarIconMode" to 2,
            "drawer.followHomeCornerRadius" to false,
            "drawer.tileCornerRadius" to 24,
            "screenCornerEnabled" to true,
            "screenCornerRadius" to 20,
            "controlCenter.showShortcutHints" to false,
            "drawer.searchLang" to 2,
            // SoftkeyConfig: engine, layout, sizing, colours and divider.
            "softkey.engine" to 1,
            "softkey.autoHideSysNav" to false,
            "softkey.mode" to 2,
            "softkey.style" to 2,
            "softkey.heightDp" to 56,
            "softkey.bgColor" to 0xFF102030.toInt(),
            "softkey.bgOpacity" to 64,
            "softkey.fontSp" to 16,
            "softkey.boldCenter" to false,
            "softkey.dividerW" to 3,
            "softkey.hideInDefault" to true,
            // Window corner radius, font weight and independent four-edge margins.
            "dialog.corner" to 27,
            "dialog.cornerMode" to 0,
            "font.weight" to 4,
            // Standard Mode, custom SAF wallpaper and the wall-source/dim family.
            "visual.wallUri" to "content://com.android.externalstorage.documents/document/primary%3APictures%2Fwall.jpg",
            "visual.dynamicWallUri" to "content://com.android.externalstorage.documents/document/primary%3APictures%2Fdynamic.jpg",
            "visual.wall" to 2,
            "visual.dynamicWall" to 1,
            "visual.wallDim" to 55,
            "visual.blur" to true,
            "visual.blurRadius" to 44,
            // Home / Drawer text colour + backdrop scrim polarity.
            "visual.textColorMode" to 3,
            "visual.textColorValue" to 0xFFF5F5F5.toInt(),
            "visual.backdropTone" to 2,
            "garaho.drawer.textColorMode" to 5,
            "garaho.drawer.textColorValue" to 0xFF334455.toInt(),
            "marginLeft" to 12,
            "marginRight" to 8,
            "marginTop" to 4,
            "marginBottom" to 0
        )
        for (i in 0..9) {
            out["key.g1.$i"] = if (i % 2 == 0) "action:weather" else "app:com.example/.Main"
            out["key.g2.$i"] = if (i == 9) "action:lock" else ""
        }
        return out
    }

    /** Legacy names that older installs / archives can still carry. */
    private fun legacyValues(): Map<String, Any> = linkedMapOf(
        "garaho.key.configJson" to JSONObject().put("format", "35garaho-keymap-v1")
            .put("profile", "kyocera").put("debounceMs", 35).toString(),
        "garaho.key.fstrip" to true,
        "garaho.key.twoLayer" to false,
        "garaho.focus.style" to "FILL_AND_BORDER",
        "garaho.focus.anim" to "GLIDE",
        "garaho.focus.animMs" to 160,
        "garaho.focus.strokeDp" to 5,
        "garaho.focus.colorFollow" to true,
        "garaho.focus.customColor" to 0xFF00FF00.toInt(),
        "garaho.focus.reveal" to true,
        "garaho.focus.revealPos" to "BELOW_TILE",
        "garaho.focus.wrap" to true,
        "garaho.focus.numBadges" to true,
        "garaho.focus.numDirect" to false,
        "garaho.focus.numOver12" to 2,
        "garaho.focus.sbSwap" to true,
        "garaho.layer.bgOpacity" to 71,
        "garaho.layer.fgOpacity" to 72,
        "garaho.layer.textShadow" to true,
        "garaho.layer.textStroke" to false,
        "garaho.layer.iconShadow" to true,
        "garaho.layer.hideIcons" to false,
        "garaho.layer.perTileOverrides" to "{}",
        "garaho.drawer.mode" to 1,
        "garaho.drawer.cols" to 3,
        "garaho.drawer.rows" to 4,
        "garaho.drawer.iconSizePct" to 110,
        "garaho.drawer.sort" to 1,
        "garaho.sort.cnMode" to 1,
        "garaho.sort.jpMode" to 1,
        "garaho.sort.digitsTop" to true,
        "garaho.lock.mode" to 2,
        "garaho.lock.flipGuard" to true,
        "garaho.lock.customKeyCode" to 82,
        "garaho.perf.low" to true,
        "garaho.anim.masterOff" to false,
        "garaho.anim.focus" to true,
        "garaho.anim.menu" to true,
        "garaho.anim.ok" to true,
        "garaho.anim.softkey" to true,
        "garaho.anim.scroll" to true,
        "garaho.softkey.hideDefault" to false,
        "garaho.wizard.completed" to true,
        "garaho.grid.moveMode" to "DISPLACE",
        "garaho.settings.favorites" to setOf("grid_cols", "drawer_mode"),
        "vertical" to true,
        // Retired standalone F1-F3 bindings are accepted but no longer read by KeyConfig.
        "key.f1.short" to "action:control_center",
        "key.f1.long" to "action:settings",
        "key.f2.short" to "action:music",
        "key.f2.long" to "action:notifications",
        "key.f3.short" to "action:camera",
        "key.f3.long" to "action:edit",
        "key.f1f3Strip" to true,
        // Legacy shared keys.
        "drawerMode" to 1,
        "drawerOrder" to "[]"
    )

    private fun payload(): Map<String, Any> = realValues() + ("tiles" to tiles)

    @Test fun everyRealPreferenceFamilyIsWhitelistedAndOwnedExactlyOnce() {
        val catalogKeys = BackupCatalog.leaves.values.flatMap { it.keys }
        assertEquals("catalog keys must be unique", catalogKeys.size, catalogKeys.toSet().size)
        for ((family, keys) in realKeys) {
            assertTrue("duplicate keys inside $family fixture", keys.size == keys.toSet().size)
            for (key in keys) {
                assertTrue("$family:$key missing from Backup.portable", Backup.portable(key))
                assertEquals("$family:$key owners", 1, catalogKeys.count { it == key })
            }
        }
        // Keeping the catalogue and the portable codec in sync is the core invariant of the backup.
        val nonPrivate = catalogKeys.filterNot { it.startsWith(BackupCatalog.WP) }
        assertTrue(nonPrivate.all { Backup.portable(it) })
        val unowned = Backup.allPortableKeys() - catalogKeys.toSet()
        assertTrue("portable keys missing a catalog owner: $unowned", unowned.isEmpty())
    }

    @Test fun realPayloadRoundTripsThroughBackupEncodeDecode() {
        val values = realValues()
        val restored = Backup.decode(Backup.encode(payload()))
        for ((key, value) in values) assertEquals(key, value, restored[key])

        val direct = Backup.decodeFields(Backup.fieldsJson(values), false)
        for ((key, value) in values) assertEquals(key, value, direct[key])
    }

    @Test fun collectDesktopAndArchiveGroupingCarryLiveValues() {
        val prefs = prefs(realValues() + ("tiles" to tiles))
        val desktop = BackupCatalog.collectDesktop(prefs, BackupCatalog.allIds)
        for ((key, value) in realValues()) assertEquals(key, value, desktop[key])

        val desktopJson = Backup.fieldsJson(desktop)
        val selectedFields = BackupCatalog.desktopFields(BackupCatalog.allIds)
        val (layout, groups) = BackupArchive.payloadJson(desktopJson, selectedFields)

        // Reassemble the two archive documents the way BackupArchive.flatten does.
        val flat = JSONObject()
        for (key in layout.keys()) if (key != "format" && key != "version") flat.put(key, layout.get(key))
        val groupIds = groups.keys()
        while (groupIds.hasNext()) {
            val group = groups.getJSONObject(groupIds.next())
            val keys = group.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                assertFalse("duplicate archive field $key", flat.has(key))
                flat.put(key, group.get(key))
            }
        }
        val decoded = Backup.decodeFields(flat, false)
        assertEquals(Backup.decodeFields(desktopJson, false), decoded)
        for ((key, value) in realValues()) assertEquals(key, value, decoded[key])

        // And the legacy v1 encoder still keeps the same values.
        val legacy = Backup.decode(Backup.encode(desktop))
        for ((key, value) in realValues()) assertEquals(key, value, legacy[key])
    }

    @Test fun freshInstallDefaultsCoverRealKeys() {
        val desktop = BackupCatalog.collectDesktop(prefs(emptyMap()), BackupCatalog.allIds)
        val expected = mapOf<String, Any>(
            "key.learned.kc" to "{}", "key.learned.sc" to "{}",
            "key.debounceMs" to 35, "key.longPressMs" to 480, "key.doublePressMs" to 280,
            "key.repeatInitialMs" to 380, "key.repeatIntervalMs" to 110,
            "key.repeatAccel" to true, "key.sound" to false, "key.vibrate" to false,
            "key.twoLayerTimeoutMs" to 3000,
            "key.defaultLeft" to "action:mail", "key.defaultRight" to "action:camera",
            "key.statusBarSwap" to false,
            "tile.bgOpacity" to 100, "tile.fgOpacity" to 100, "tile.layerOverrides" to "{}",
            "tile.textShadow" to false, "tile.hideIcons" to false,
            "focus.style" to 7, "focus.color" to 0, "focus.strokeDp" to 1, "focus.opacity" to 50,
            "focus.radiusDp" to -1, "focus.scalePct" to 105, "focus.shadow" to true,
            "focus.anim" to 2, "focus.animMs" to 120, "focus.infoReveal" to false,
            "focus.infoRevealPlace" to 2,
            "num.badges" to false, "num.badgeStyle" to 1, "num.badgeRight" to false, "num.badgeSp" to 10,
            "num.badgeAlpha" to 82, "num.directLaunch" to true, "num.multiCellAny" to true,
            "num.largeMode" to 0, "num.homeNamePick" to false,
            "nav.wrapRowEdges" to false, "perf.lowSpecMode" to false, "edit.moveMode" to 1,
            "anim.focusMove" to true, "anim.menuSelect" to true, "anim.okPress" to true,
            "anim.softkeyFeedback" to true, "anim.verticalScroll" to true, "anim.scrollBounce" to true,
            "garaho.drawer.openAnim" to true, "garaho.drawer.closeAnim" to true,
            "garaho.drawer.hideTopHint" to true, "drawer.searchLang" to 0,
            "garaho.drawer.backdropOpacity" to 100, "garaho.drawer.backdropBlur" to false,
            "garaho.drawer.backdropBlurRadius" to 15, "garaho.drawer.backdropColorMode" to 0,
            "garaho.drawer.backdropCustomColor" to 0xFF1A1E24.toInt(),
            "garaho.grid.aspectMode" to 0,
            "garaho.music.openAnim" to false, "garaho.music.closeAnim" to false,
            "garaho.notif.panel" to 0,
            "motion.nonHomeOpen" to 0, "motion.nonHomeClose" to 1,
            "garaho.drawer.openStyle" to 0, "garaho.drawer.closeStyle" to 1,
            "motion.maskExitStyle" to 0, "motion.maskExitDuration" to 220,
            "garaho.hangup.topMode" to 0,
            "garaho.callKey.action" to 0,
            "advancedCustomizationEnabled" to false,
            "optionPickerPopupEnabled" to true,
            "statusBarIconMode" to 0,
            "drawer.followHomeCornerRadius" to true,
            "drawer.tileCornerRadius" to 12,
            "screenCornerEnabled" to false,
            "screenCornerRadius" to 12,
            "controlCenter.showShortcutHints" to true,
            "softkey.engine" to 0, "softkey.autoHideSysNav" to true, "softkey.mode" to 1,
            "softkey.style" to 0, "softkey.heightDp" to 42, "softkey.bgColor" to 0,
            "softkey.bgOpacity" to 92, "softkey.fontSp" to 12, "softkey.boldCenter" to true,
            "softkey.dividerW" to 1, "softkey.hideInDefault" to false,
            "dialog.corner" to 12, "dialog.cornerMode" to 0, "font.weight" to 2,
            "visual.wallUri" to "", "visual.dynamicWallUri" to "",
            "visual.wall" to 0, "visual.dynamicWall" to 0, "visual.wallDim" to 0,
            "visual.textColorMode" to 0, "visual.textColorValue" to 0xFFFFFFFF.toInt(),
            "visual.backdropTone" to 0,
            "garaho.drawer.textColorMode" to 0,
            "garaho.drawer.textColorValue" to 0xFFFFFFFF.toInt(),
            "marginLeft" to 10, "marginRight" to 10, "marginTop" to 0, "marginBottom" to 9
        )
        for ((key, value) in expected) assertEquals("default $key", value, desktop[key])
        assertTrue("key.profile" in desktop)
        assertTrue(desktop.getValue("key.profile") in setOf("kyocera", "sharp", "fujitsu", "generic"))
        for (key in realKeys.getValue("KeyConfig").filter { it.startsWith("key.g") }) {
            assertEquals("default $key", "", desktop[key])
        }
        for (key in listOf("key.oem.mail", "key.oem.browser", "key.oem.camera", "key.oem.tv",
            "key.oem.side1", "key.oem.side2")) {
            assertEquals("default $key", "", desktop[key])
        }
        // The defaults the catalog supplies must themselves pass every whitelist check.
        val decoded = Backup.decodeFields(Backup.fieldsJson(desktop), false)
        assertEquals(desktop.keys, decoded.keys)
    }

    @Test fun dialogCornerIsClampedToZeroThroughThirtyTwoInsteadOfRejected() {
        val cases = listOf(0 to 0, 1 to 1, 12 to 12, 32 to 32, 33 to 32, 64 to 32, 99 to 32,
            -1 to 0, -99 to 0, Int.MAX_VALUE to 32, Int.MIN_VALUE to 0)
        for ((input, expected) in cases) {
            assertEquals("decode $input", expected,
                Backup.decodeFields(JSONObject().put("dialog.corner", input))["dialog.corner"])
            assertEquals("fieldsJson $input", expected,
                Backup.fieldsJson(mapOf("dialog.corner" to input)).getInt("dialog.corner"))
            val restored = Backup.decode(Backup.encode(payload() + ("dialog.corner" to input)))
            assertEquals("roundtrip $input", expected, restored["dialog.corner"])
        }
        // The mode stays strict: 0 = independent, 1 = legacy follow-tile, 2 = legacy follow-icon.
        for (mode in 0..2) {
            assertEquals(mode, Backup.decodeFields(JSONObject().put("dialog.cornerMode", mode))["dialog.cornerMode"])
        }
        for (bad in listOf(-1, 3, 99)) {
            assertTrue("mode $bad", runCatching {
                Backup.decodeFields(JSONObject().put("dialog.cornerMode", bad))
            }.isFailure)
        }
        assertTrue(runCatching {
            Backup.decodeFields(JSONObject().put("dialog.corner", "12"))
        }.isFailure)
    }

    @Test fun legacyRemovedThemeIdStillDecodesAndNormalizesToFlat() {
        // Older builds stored the removed Dynamic theme (3) and experimental theme (4); never
        // reject that archive, and normalize both retired ids back to Flat at render time.
        for (theme in 0..4) {
            assertEquals(theme, Backup.decodeFields(JSONObject().put("visual.theme", theme))["visual.theme"])
        }
        for (theme in 0..2) assertEquals(theme, ThemePolicy.normalizeTheme(theme))
        assertEquals(0, ThemePolicy.normalizeTheme(3))
        assertEquals("theme 4 is now the first-class Modern theme", ThemePolicy.MODERN, ThemePolicy.normalizeTheme(4))
        assertTrue(runCatching {
            Backup.decodeFields(JSONObject().put("visual.theme", 5))
        }.isFailure)
    }

    @Test fun legacyArchiveKeysStillDecodeAndOldCornerMigrates() {
        val legacy = legacyValues()
        // Go through the same JSON-native conversion the v1/v2 encoders use (sets -> arrays).
        val decoded = Backup.decodeFields(Backup.fieldsJson(legacy))
        for ((key, value) in legacy) assertEquals("legacy $key", value, decoded[key])

        // A full archive that mixes old and new keys is accepted, including the legacy 0..64 corner.
        val mixed = payload() + legacy + ("dialog.corner" to 64)
        val restored = Backup.decode(Backup.encode(mixed))
        for ((key, value) in realValues()) if (key != "dialog.corner") assertEquals("new $key", value, restored[key])
        for ((key, value) in legacy) assertEquals("old $key", value, restored[key])
        assertEquals("legacy corner clamps to 32", 32, restored["dialog.corner"])

        // Retired/removed fields have no default of their own: they are carried only when an
        // old archive actually contains them and the live config classes never read them.
        for (key in listOf("garaho.key.fstrip", "garaho.key.twoLayer", "garaho.key.configJson",
            "garaho.focus.style", "garaho.layer.bgOpacity", "key.f1.short", "key.f1f3Strip")) {
            assertNull("$key must not be invented on fresh installs", BackupCatalog.defaultValue(key))
        }
        val fresh = BackupCatalog.collectDesktop(prefs(emptyMap()), BackupCatalog.allIds)
        for (key in listOf("garaho.key.fstrip", "garaho.focus.style", "key.f1.short")) {
            assertFalse("$key must not be exported by default", key in fresh)
        }
    }

    @Test fun malformedLearnedMapsOverridesAndActionsAreRejected() {
        val bad = listOf(
            "key.learned.kc" to "not json",
            "key.learned.kc" to """{"not-an-int":"BACK"}""",
            "key.learned.sc" to """{"59":17}""",
            "tile.layerOverrides" to "[]",
            "tile.layerOverrides" to """{"pkg/.App":"bad"}""",
            "tile.layerOverrides" to """{"pkg/.App":{"bgOpacity":101}}""",
            "key.defaultLeft" to "x".repeat(513),
            "key.g1.0" to 5
        )
        for ((key, value) in bad) {
            assertTrue("$key=$value", runCatching {
                Backup.decodeFields(JSONObject().put(key, value))
            }.isFailure)
        }
        val good = JSONObject()
            .put("key.learned.kc", """{"28":"BACK"}""")
            .put("tile.layerOverrides", """{"pkg/.App":{"bgOpacity":0,"fgOpacity":100,"hideIcon":true}}""")
            .put("key.defaultLeft", "app:com.example/.Main")
        assertEquals(good.length(), Backup.decodeFields(good).size)
    }
}
