package zes.grh.ui.launcher

import zes.grh.core.anim.NativeMotionPolicy
import zes.grh.core.anim.SettingsRepository
import zes.grh.garaho.PanelMotion
import org.json.JSONArray
import org.json.JSONObject
import zes.grh.core.grid.Layout
import zes.grh.core.grid.Tile
import zes.grh.ui.settings.WidgetTune
import zes.grh.widget.WidgetSpacing
import zes.grh.widget.WidgetFonts
import zes.grh.widget.WidgetParts
import java.io.InputStream

/**
 * Legacy v1 layout codec plus the whitelist shared with the ZIP archive.
 * Only portable preferences are represented here. Binary files and weather-private
 * values are handled by [BackupArchive]; nothing in this object is base64 encoded.
 */
internal object Backup {
    const val LIMIT = 4 * 1024 * 1024
    const val PRESET_LIMIT = 30
    /** Legacy archives written before the preset library trim could hold up to 64 snapshots. */
    private const val LEGACY_PRESET_LIMIT = 64
    private val flags = setOf(
        "homeShortcuts", "locked", "hideSettings", "widgets.magnetic", "paged", "all", "stretch", "dots",
        "advancedCustomizationEnabled", "optionPickerPopupEnabled", "drawer.followHomeCornerRadius", "screenCornerEnabled",
        "controlCenter.showShortcutHints",
        "nav", "status", "visual.labels", "visual.uniform", "visual.tint", "visual.blur", "visual.iconShadow",
        "widgets.calendar.month", "widgets.calendar.year", "widgets.calendar.list", "widgets.monday",
        "widgets.agenda", "motion.unlock", "motion.follow", "motion.openEnabled", "motion.closeEnabled",
        "motion.openMaskEnabled", "motion.closeMaskEnabled", "motion.maskEnabled",
        zes.grh.core.anim.SettingsRepository.SHOW_ICON_OPEN,
        zes.grh.core.anim.SettingsRepository.SHOW_ICON_CLOSE,
        zes.grh.core.anim.SettingsRepository.SHOW_ICON_LEGACY,
        "motion.keepConstantCornerRadius", "motion.drawerLayeredAnimEnabled",
        "motion.overlay", "motion.overlayIcon", "motion.closeOverlay", "motion.closeOverlayIcon",
        "motion.openTileFade", "motion.closeTileFade", "motion.customCurve",
        "motion.editEnabled", "gesture.swipeDrawer", "gesture.swipeSettings", "drawer.showLabels",
        "gesture.homeTouch", "gesture.longPressMenu", "gesture.hideBarOnHomeTouch",
        "device.longPressOkMenu", "device.singleKeyNav",
        "widgets.alarm.weekday", "widgets.alarm.countdown", "widgets.alarm.accent", "board.autoCompact",
        "board.infinite", "board.customHome",
        "controls.showTitle", "controls.showArtist", "controls.showAlbum", "gapLinked", "motion.allOff",
        "lockscreen.enabled", "lockscreen.dateVisible", "lockscreen.dateAbove",
        "lockscreen.showStatus", "lockscreen.showNav", "lockscreen.snap", "lockscreen.hintVisible",
        "lockscreen.dateFollow", "lockscreen.customWall", "lock.maskEnabled",
        "widgets.part.snap", "menu.horizontal",
        // 无限向右 scroll-axis toggles (ScrollAxisPolicy): both default vertical/down.
        "home.scrollHorizontal", "drawer.scrollHorizontal",
        // 35Garaho flags
        "vertical", "garaho.lock.flipGuard", "garaho.sort.digitsTop",
        "garaho.wizard.completed", "garaho.softkey.hideDefault", "garaho.key.fstrip",
        "garaho.key.twoLayer", "garaho.focus.colorFollow", "garaho.focus.reveal",
        "garaho.focus.wrap", "garaho.focus.numBadges", "garaho.focus.numDirect",
        "garaho.focus.sbSwap", "garaho.layer.textShadow", "garaho.layer.textStroke",
        "garaho.layer.iconShadow", "garaho.layer.hideIcons", "garaho.perf.low",
        "garaho.anim.masterOff", "garaho.anim.focus", "garaho.anim.menu",
        "garaho.anim.ok", "garaho.anim.softkey", "garaho.anim.scroll",
        "softkey.autoHideSysNav", "num.badges", "num.directLaunch",
        // Real 35Garaho KeyConfig / FocusAndLayerConfig / drawer / softkey preferences.
        // These names are the ones the live configuration classes read and write.
        "key.repeatAccel", "key.sound", "key.vibrate", "key.statusBarSwap", "key.f1f3Strip",
        "tile.textShadow", "tile.textStroke", "tile.iconShadow", "tile.hideIcons", "labels",
        "focus.shadow", "focus.infoReveal",
        "num.badgeRight", "num.multiCellAny", "num.homeNamePick",
        "nav.wrapRowEdges", "perf.lowSpecMode",
        "anim.focusMove", "anim.menuSelect", "anim.okPress", "anim.softkeyFeedback",
        "anim.verticalScroll", "anim.scrollBounce",
        "softkey.boldCenter", "softkey.hideInDefault", "softkey.autoHideIdle",
        "garaho.drawer.openAnim", "garaho.drawer.closeAnim", "garaho.drawer.hideTopHint",
        "garaho.drawer.backdropBlur", "garaho.music.openAnim", "garaho.music.closeAnim",
        "garaho.subgrid.stepless",
        // QWERTY long-press Home shortcuts / Drawer type-to-search + touchpad → D-pad.
        "qwerty.enabled", "device.drawerTypeSearch",
        "input.touchpad.enabled", "input.touchpad.invertVertical", "input.touchpad.invertHorizontal",
        // Legacy DrawerPrefs mirrors: accepted and exported only when they are stored.
        "drawer.listMode", "drawer.symbolsTop"
    ) + WidgetParts.allKeys().filter { it.endsWith(".visible") }
    private val followKeys = WidgetSpacing.IDS.map { WidgetSpacing.followKey(it) }.toSet()
    private val widgetLayoutKeys = setOf("weather.layout", "weather.layout.2x2", "weather.layout.4x2", "weather.layout.4x4",
        "widgets.alarm.layout", "widgets.alarm.layout.2x2", "widgets.alarm.layout.4x2", "widgets.alarm.layout.4x4")
    private val widgetTargetKeys = WidgetTargets.WIDGETS.map { WidgetTargets.key(it) }.toSet()
    private val widgetTuneKeys = WidgetTargets.WIDGETS.flatMap {
        listOf(WidgetTune.scaleKey(it), WidgetTune.dxKey(it), WidgetTune.dyKey(it))
    }.toSet()
    private val rectTileLayoutKeys = RectTileSpec.SIZES.map { RectTileSpec.prefKey(it) }.toSet()
    private val text = setOf("lang", "visual.pack", "widgets.holidays", "local_presets", "tile.opacity", "controls.buttons",
        "lockscreen.timeFormat", "lockscreen.dateFormat", "lockscreen.hintFormat", "widgets.calendar.lang",
        "motion.openStyle", "motion.closeStyle",
        // Multi-device gesture + input preset prefs (string enums).
        "gesture.swipeDownTarget", "gesture.doubleTap", "device.preset", "device.navLayout",
        "device.phoneCategory",
        // QWERTY shortcut management + touchpad settings (string enum / encoded bindings).
        "input.touchpad.scope", "input.touchpad.sensitivity",
        // Press-any-key recorder full bindings (KeyBindingCodec Strings; "" = preset default).
        "device.remap.binding.softLeft", "device.remap.binding.softRight",
        "device.remap.binding.confirm", "device.remap.binding.up", "device.remap.binding.down",
        "device.remap.binding.left", "device.remap.binding.right",
        // 35Garaho text fields
        "key.profile", "visual.wallUri", "visual.dynamicWallUri", "garaho.focus.style", "garaho.focus.anim",
        "garaho.focus.revealPos", "garaho.grid.moveMode") +
        (('A'..'Z') + ('0'..'9')).map { "qwerty.binding.$it" } +
        followKeys + widgetLayoutKeys + widgetTargetKeys + rectTileLayoutKeys
    /** KeyAction / KeyConfig action strings: built-in "action:*", "app:*" or empty. */
    private val actionKeys = buildSet {
        add("key.defaultLeft"); add("key.defaultRight")
        add("key.oem.mail"); add("key.oem.browser"); add("key.oem.camera")
        add("key.oem.tv"); add("key.oem.side1"); add("key.oem.side2")
        // F1-F3 actions are retired from the UI; retained here for older archive compatibility.
        for (prefix in listOf("key.f1.", "key.f2.", "key.f3.")) {
            add(prefix + "short"); add(prefix + "long")
        }
        for (i in 0..9) { add("key.g1.$i"); add("key.g2.$i") }
    }
    private val learnedKeys = setOf("key.learned.kc", "key.learned.sc")
    private val overrideKeys = setOf("tile.layerOverrides")
    private val widgetBgKeys = setOf("tile.widgetBg")
    // Legacy JSON payloads are carried untouched: the live Focus/Key code never reads these
    // old fields, so only their size is bounded (never reject an old archive on structure).
    private val legacyJsonKeys = setOf("garaho.layer.perTileOverrides", "garaho.key.configJson")
    private val jsonTexts = learnedKeys + overrideKeys + widgetBgKeys + legacyJsonKeys
    private const val JSON_TEXT_LIMIT = 200_000
    /**
     * Values whose installed range shrank in a later release. Old archives may carry the
     * wider legacy range (dialog.corner was 0..64); decoding clamps them into the current
     * range instead of rejecting the whole backup.
     */
    private val clampedInts = mapOf("dialog.corner" to 0..32)
    private val lists = setOf("tiles", "tilesAll", "hidden", "removedAll", "drawerOrder", "readings", "garaho.settings.favorites")
    private val clock = Regex("""widgets\.clock\.(padding\.)?(4x4|4x2|2x2)""")
    private val subgridInt = Regex("""garaho\.subgrid\.[A-Za-z0-9_./-]+\.(dx|dy|scale|alpha)""")
    private val subgridFineInt = Regex("""garaho\.subgrid\.[A-Za-z0-9_./-]+\.(dxFine|dyFine)""")
    private val subgridFlag = Regex("""garaho\.subgrid\.[A-Za-z0-9_./-]+\.visible""")
    private val ints = buildMap<String, IntRange> {
        fun range(low: Int, high: Int, vararg keys: String) { for (key in keys) put(key, low..high) }
        range(1, 16, "rows", "cols", "drawercols")
        range(1, 8, "drawerRows")
        range(0, 100, "board.bounce")
        range(-Layout.MAX_SPACE_CELL, Layout.MAX_SPACE_CELL, "board.homeX", "board.homeY")
        range(0, 1, "lockscreen.clockStyle", "lockscreen.unlockMode")
        range(0, 2, "lockscreen.dateAlign")
        range(180, 640, "lockscreen.height")
        for (part in listOf("time", "date", "hint")) {
            range(50, 200, "lockscreen.part.$part.scale", "lockscreen.part.$part.line")
            range(0, 3, "lockscreen.part.$part.align")
            range(-600, 600, "lockscreen.part.$part.dx", "lockscreen.part.$part.dy")
        }
        range(0, 5, *WidgetFonts.allKeys().toTypedArray())
        for (key in WidgetParts.allKeys()) when {
            key.endsWith(".${WidgetParts.SCALE}") || key.endsWith(".${WidgetParts.LINE}") -> put(key, 50..200)
            key.endsWith(".${WidgetParts.TEXT_SIZE}") -> put(key, WidgetParts.TEXT_SIZE_MIN..WidgetParts.TEXT_SIZE_MAX)
            key.endsWith(".${WidgetParts.DX}") || key.endsWith(".${WidgetParts.DY}") -> put(key, -100..100)
            key.endsWith(".${WidgetParts.DX_FINE}") || key.endsWith(".${WidgetParts.DY_FINE}") -> put(key, -10000..10000)
            key.endsWith(".${WidgetParts.ALIGN}") -> put(key, 0..3)
        }
        range(0, 10, "garaho.subgrid.ver")
        range(0, 120, "top", "bottom", "left", "right")
        range(50, 150, "tile.2x1.icon", "tile.2x1.label", "tile.4x2.icon", "tile.4x2.label")
        range(0, 200, "tile.2x1.gap", "tile.2x1.pad", "tile.4x2.gap", "tile.4x2.pad")
        range(0, 40, "gapX", "gapY", "appInset", "labelGap", "drawerGapX", "drawerGapY")
        range(0, 2, "drawerMode", "font", "visual.wall", "visual.dynamicWall", "visual.dynamicMode",
            "visual.dynamicPalette", "motion.entrance")
        // 0..3 are the supported materials; 4 is the removed experimental theme which
        // ThemePolicy.normalizeTheme maps back to Flat, so old archives must still decode.
        range(0, 4, "visual.theme")
        // Accept legacy 0..7 numeric style indices from older 8-preset archives for smooth migration.
        range(0, 7, "motion.open", "motion.close")
        range(0, zes.grh.core.anim.MotionSpec.FOLLOW_FORCE, "motion.followMode")
        for (id in WidgetTargets.WIDGETS) {
            range(50, 150, WidgetTune.scaleKey(id))
            range(-80, 80, WidgetTune.dxKey(id), WidgetTune.dyKey(id))
        }
        range(0, 9, "visual.neo")
        range(0, 200, "visual.gloss", "visual.shadow")
        range(50, 200, "widgets.calendar.size")
        range(0, 3, "widgets.calendar.edge")
        range(0, 2, "widgets.calendar.align")
        range(0, 1, "widgets.calendar.wideMode")
        range(0, 1, "controls.musicLayout", "controls.musicLayout.4x2", "controls.musicLayout.4x4")
        range(0, 2, "controls.controlsLayout")
        for (id in WidgetSpacing.IDS) for (edge in WidgetSpacing.EDGES) put(WidgetSpacing.key(id, edge), 0..80)
        range(-100, 100, "widgets.calendar.x", "widgets.calendar.y")
        range(0, 240, "visual.radius", "visual.dynamicRadius")
        range(0, 24, "visual.offset")
        range(0, 36, "visual.soft")
        range(0, 360, "visual.angle")
        range(0, 100, "visual.press", "visual.alpha", "visual.frost", "visual.dynamicAlpha")
        range(0, 64, "visual.blurRadius")
        range(0, 160, "visual.saturation")
        range(12, 100, "visual.iconScale")
        range(7, 36, "visual.labelSp")
        range(0, 4, "visual.shape")
        range(0, 50, "visual.corner", "controls.coverRadius")
        range(0, 200, "visual.iconShadowIntensity")
        range(0, 24, "visual.iconShadowOffset")
        range(0, 36, "visual.iconShadowSoft")
        range(0, 360, "visual.iconShadowAngle")
        range(0, 3, "visual.darkMode", "visual.appDarkMode", "num.badgeStyle")
        range(0, 100, "visual.wallDim")
        // Home / Drawer text-colour modes and backdrop scrim polarity (new additive controls).
        range(0, 4, "visual.textColorMode")
        range(0, 2, "visual.backdropTone")
        range(0, 5, "garaho.drawer.textColorMode")
        range(0, 2, "dialog.cornerMode")
        range(50, 140, "visual.zoom")
        range(Int.MIN_VALUE, Int.MAX_VALUE, "visual.accent", "visual.accentDark", "ui.accent", "ui.accentDark",
            "visual.neoBase", "visual.base", "visual.face",
            "visual.dynamicSeed", "visual.dynamicBase", "visual.dynamicFace", "visual.dynamicAccent",
            "motion.maskColor", "lock.maskColor", "lockscreen.textColor",
            "visual.textColorValue", "garaho.drawer.textColorValue")
        range(0, 100, "lock.maskOpacity")
        range(0, 5, "lockscreen.fontFamily")
        range(0, 4, "lockscreen.fontWeight")
        range(100, 2000, "motion.duration", "motion.closeDuration")
        range(0, zes.grh.core.anim.MotionSpec.MAX_MASK_DURATION_MS, "motion.maskDurationMs")
        range(32, 128, SettingsRepository.HOME_MASK_ICON, SettingsRepository.DRAWER_MASK_ICON)
        range(0, 48, "motion.radius")
        range(0, 3, "drawerAnimation")
        range(0, 9, "motion.preset")
        range(0, 1000, "motion.p0", "motion.p2")
        range(0, 1300, "motion.p1", "motion.p3")
        range(0, 6, "weather.source")
        range(30, 360, "weather.interval")
        // 35Garaho ints
        range(0, 100, "garaho.layer.bgOpacity", "garaho.layer.fgOpacity")
        range(1, 8, "garaho.focus.strokeDp", "garaho.drawer.cols", "garaho.drawer.rows")
        range(40, 130, "garaho.drawer.iconSizePct")
        range(0, 1, "softkey.engine")
        range(50, 500, "garaho.focus.animMs")
        range(0, 3, "garaho.focus.numOver12", "garaho.drawer.mode", "garaho.drawer.sort",
            "garaho.sort.cnMode", "garaho.sort.jpMode", "garaho.lock.mode")
        range(Int.MIN_VALUE, Int.MAX_VALUE, "garaho.focus.customColor", "garaho.lock.customKeyCode")
        range(8, 28, "font.tile", "font.drawer", "font.softkey", "font.menu", "font.settings",
            "font.badge", "font.reveal", "font.search", "font.detail")
        range(0, 5, "font.weight")
        // Real FocusAndLayerConfig / KeyConfig / Softkey / Drawer keys (35Garaho).
        range(0, 100, "tile.bgOpacity", "tile.fgOpacity")
        range(0, 7, "focus.style")
        range(Int.MIN_VALUE, Int.MAX_VALUE, "focus.color", "focus.textColor")
        range(1, 8, "focus.strokeDp")
        range(10, 100, "focus.opacity")
        range(-1, 32, "focus.radiusDp")
        range(100, 115, "focus.scalePct")
        range(0, 5, "focus.anim")
        range(50, 500, "focus.animMs")
        range(0, 2, "focus.infoRevealPlace")
        range(8, 16, "num.badgeSp")
        range(20, 100, "num.badgeAlpha")
        range(0, 2, "num.largeMode", "edit.moveMode")
        range(0, 200, "key.debounceMs")
        range(220, 1500, "key.longPressMs")
        range(150, 600, "key.doublePressMs")
        range(150, 900, "key.repeatInitialMs")
        range(45, 350, "key.repeatIntervalMs")
        range(1000, 10000, "key.twoLayerTimeoutMs")
        range(0, 2, "softkey.mode", "softkey.style")
        range(28, 64, "softkey.heightDp")
        range(Int.MIN_VALUE, Int.MAX_VALUE, "softkey.bgColor")
        range(0, 100, "softkey.bgOpacity")
        range(9, 18, "softkey.fontSp")
        range(0, 3, "softkey.dividerW")
        range(0, 3, "drawer.searchLang")
        // App Drawer backdrop (opacity / blur / colour mode / custom ARGB), grid aspect mode.
        range(0, 100, "garaho.drawer.backdropOpacity")
        range(1, 25, "garaho.drawer.backdropBlurRadius")
        range(0, 3, "garaho.drawer.backdropColorMode")
        range(Int.MIN_VALUE, Int.MAX_VALUE, "garaho.drawer.backdropCustomColor")
        range(0, 1, "garaho.grid.aspectMode")
        // Notification panel backend: 0 = Android native shade, 1 = Kyocera OEM NotificationActivity.
        range(0, 1, zes.grh.garaho.NotificationPanelLauncher.PREFS_KEY)
        // Non-Home app open/close animation options (0..4; defaults 0 = slide up, 1 = slide down).
        range(0, 4, "motion.nonHomeOpen", "motion.nonHomeClose")
        // Drawer open/close selectable styles (0=SLIDE_UP,1=SLIDE_DOWN,2=CENTER_SCALE,3=FADE).
        range(0, 3, "garaho.drawer.openStyle", "garaho.drawer.closeStyle")
        // Mask exit transition (0..5 style; 80..800 ms duration).
        range(0, 5, "motion.maskExitStyle")
        range(80, 800, "motion.maskExitDuration")
        // Independent Open / Close app-transition modes (0 = Mask, 1 = System Native; 2 accepted on legacy import).
        range(0, PanelMotion.Style.entries.lastIndex, PanelMotion.OPEN, PanelMotion.CLOSE)
        range(0, 5, NativeMotionPolicy.OPEN_STYLE)
        range(0, 2, NativeMotionPolicy.RETURN_STYLE)
        range(0, 1, NativeMotionPolicy.OPEN_PREF_KEY, NativeMotionPolicy.CLOSE_PREF_KEY)
        // Home-top Hangup action (0=OFF,1=SYSTEM_LOCK,2=BLACK_SCREEN,3=BUILTIN_LOCK).
        range(0, 3, "garaho.hangup.topMode")
        // Home Call key action (0=CALL_LOG,1=SYSTEM_DIALER,2=OFF).
        range(0, 2, "garaho.callKey.action")
        // Manual status bar icon inversion + independent drawer corner radius.
        range(0, 2, "statusBarIconMode")
        range(0, 32, "drawer.tileCornerRadius")
        // Global Screen Corner Radius curvature (0..28dp; toggle screenCornerEnabled above).
        range(0, 28, "screenCornerRadius")
        // Unified Internal UI Backdrop (0=SOLID, 1=FOLLOW_HOME; blur 0..100%; text 0=BLACK, 1=WHITE).
        range(0, 1, zes.grh.core.theme.InternalBackdropPolicy.KEY_MODE, zes.grh.core.theme.InternalBackdropPolicy.KEY_TEXT_COLOR)
        range(0, 100, zes.grh.core.theme.InternalBackdropPolicy.KEY_BLUR)
        // App-wide Screen Orientation Lock (0=AUTO, 1=PORTRAIT, 2=LANDSCAPE).
        range(0, 2, zes.grh.core.systembars.OrientationPolicyHelper.KEY_ORIENTATION)
        // Independent four-edge margins (Settings v2) mirrored from the legacy left/top/right/bottom.
        range(0, 120, "marginLeft", "marginRight", "marginTop", "marginBottom")
        // Legacy DrawerPrefs fallback mirrors, kept so older drawer prefs travel too.
        range(1, 8, "drawer.cols", "drawer.rows")
        range(0, 1, "drawer.cnKanaMode", "drawer.mode")
        range(0, 2, "drawer.jpSortMode", "drawer.sort")
        // Multi-device input remaps (0 = preset default; otherwise a physical Android keyCode).
        range(0, 400, "device.remap.softLeft", "device.remap.softRight", "device.remap.confirm",
            "device.remap.up", "device.remap.down", "device.remap.left", "device.remap.right")
        // QWERTY long-press threshold: only 400 / 500 / 650 ms are accepted (validated below).
        range(400, 650, "qwerty.thresholdMs")
    }

    fun portable(k: String) = k == NativeMotionPolicy.LEGACY_ENGINE_KEY || k in flags || k in ints || k in clampedInts || k in actionKeys ||
        k in jsonTexts || k in text || k in lists || clock.matches(k) ||
        subgridInt.matches(k) || subgridFineInt.matches(k) || subgridFlag.matches(k)

    /** Current fields only. The retired single engine key is an import alias. */
    fun allPortableKeys(): Set<String> = flags + ints.keys + clampedInts.keys + actionKeys + jsonTexts + text + lists

    /** Convert one preference into the same JSON-native representation used by v1 files. */
    fun jsonValue(k: String, v: Any?): Any = when {
        k in clampedInts -> (v as? Int)?.coerceIn(clampedInts.getValue(k)) ?: v!!
        k == "hidden" || k == "removedAll" || k == "garaho.settings.favorites" -> JSONArray((v as Set<*>).map { it.toString() }.sorted())
        k == "readings" -> JSONObject(v as String)
        k in lists || clock.matches(k) -> JSONArray(v as String)
        else -> v!!
    }

    /** JSON object holding only portable fields; used by both backup formats and presets. */
    fun fieldsJson(source: Map<String, *>): JSONObject {
        val data = JSONObject()
        for (k in source.keys.sorted()) {
            if (!portable(k)) continue
            data.put(k, jsonValue(k, source[k]))
        }
        expandLegacyMotion(data)
        return data
    }

    /** Expand before presenting ZIP restore choices, so both directions can be selected. */
    internal fun expandLegacyMotion(fields: JSONObject) {
        if (fields.has(SettingsRepository.HOME_MASK_ICON) && !fields.has(SettingsRepository.DRAWER_MASK_ICON)) {
            fields.put(SettingsRepository.DRAWER_MASK_ICON, fields.get(SettingsRepository.HOME_MASK_ICON))
        }
        val old = fields.remove(NativeMotionPolicy.LEGACY_ENGINE_KEY) ?: return
        val mode = NativeMotionPolicy.persisted(old).id
        for (key in listOf(NativeMotionPolicy.OPEN_PREF_KEY, NativeMotionPolicy.CLOSE_PREF_KEY)) {
            if (!fields.has(key)) fields.put(key, mode)
        }
    }

    fun encode(source: Map<String, *>): String {
        val data = fieldsJson(source)
        val json = JSONObject().put("format", "zes.grh").put("version", 1).put("desktop", data).toString(2)
        require(json.toByteArray().size <= LIMIT)
        decode(json)
        return json
    }

    fun read(stream: InputStream): Map<String, Any> {
        val bytes = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            require(bytes.size() + n <= LIMIT)
            bytes.write(buf, 0, n)
        }
        return decode(bytes.toString("UTF-8"))
    }

    fun decode(raw: String): Map<String, Any> {
        require(raw.length <= LIMIT)
        val root = JSONObject(raw)
        val fmt = root.optString("format")
        require((fmt == "zes.grh" || fmt == "zes.tab") && root.get("version") == 1)
        val obj = root.getJSONObject("desktop")
        return decodeFields(obj, true)
    }

    /** Validate portable fields from an arbitrary flat object (ZIP groups, presets). */
    fun decodeFields(obj: JSONObject, requireLayout: Boolean = false): Map<String, Any> {
        if (requireLayout) require(obj.has("tiles") || obj.has("tilesAll"))
        val output = linkedMapOf<String, Any>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.get(k)
            require(portable(k))
            output[k] = when (k) {
                in NativeMotionPolicy.engineKeys -> NativeMotionPolicy.persisted(v).id
                in flags -> { require(v is Boolean); v }
                in clampedInts -> {
                    require(v is Int)
                    v.coerceIn(clampedInts.getValue(k))
                }
                in ints -> {
                    require(v is Int && v in ints.getValue(k))
                    if (k == "weather.interval") require(v in listOf(30, 60, 120, 240, 360))
                    if (k == "qwerty.thresholdMs") require(v in listOf(400, 500, 650))
                    v
                }
                in actionKeys -> {
                    // Built-in "action:*", "app:component" or empty; keep unknown old actions readable.
                    require(v is String && v.length <= 512)
                    v
                }
                in jsonTexts -> {
                    require(v is String && v.length <= JSON_TEXT_LIMIT)
                    when (k) {
                        in learnedKeys -> validateLearnedMap(v)
                        in overrideKeys -> validateLayerOverrides(v)
                        in widgetBgKeys -> validateWidgetBgMap(v)
                    }
                    v
                }
                "local_presets" -> {
                    require(v is String && v.length <= LIMIT)
                    validatePresets(v)
                }
                in rectTileLayoutKeys -> {
                    require(v is String)
                    RectTileSpec.validateJson(k.removePrefix("tile.layout."), v)
                    v
                }
                "tile.opacity" -> {
                    require(v is String && v.length <= 200_000)
                    val map = JSONObject(v)
                    require(map.length() <= 4096)
                    map.keys().forEach { id -> require(id.length in 1..512 && map.getInt(id) in 0..100) }
                    v
                }
                in followKeys -> {
                    require(v is String && (v.isEmpty() || v in WidgetSpacing.IDS))
                    v
                }
                in widgetLayoutKeys -> {
                    require(v is String && (v.isEmpty() || v in setOf("grid", "stack", "minimal")))
                    v
                }
                in widgetTargetKeys -> {
                    require(v is String && (v.isEmpty() || v == WidgetTargets.NONE ||
                        (v.length <= 512 && '/' in v)))
                    v
                }
                in text -> {
                    require(v is String && v.length <= 4096)
                    // Accept exact BCP-47 tags and legacy script-free Chinese tags (zh-TW/zh-HK/zh-MO).
                    if (k == "lang") require(v.isEmpty() || zes.grh.core.Languages.isKnownTag(v))
                    if (k == "key.profile") require(v.length <= 32)
                    if (k == "input.touchpad.scope") {
                        require(v in setOf("HOME_ONLY", "HOME_AND_DRAWER", "GLOBAL"))
                    }
                    if (k == "input.touchpad.sensitivity") {
                        require(v in setOf("LOW", "MEDIUM", "HIGH"))
                    }
                    if (k == "motion.openStyle" || k == "motion.closeStyle") {
                        val parsed = zes.grh.core.anim.MotionStyle.fromNameOrNull(v)
                        require(parsed != null)
                        parsed.name
                    } else v
                }
                "hidden", "removedAll", "garaho.settings.favorites" -> {
                    require(v is JSONArray && v.length() <= 4096)
                    (0 until v.length()).map { i ->
                        val id = v.get(i) as String
                        require(id.length in 1..512 && (k == "garaho.settings.favorites" || '/' in id))
                        id
                    }.toSet()
                }
                "drawerOrder" -> {
                    require(v is JSONArray && v.length() <= 4096)
                    val known = mutableSetOf<String>()
                    for (i in 0 until v.length()) {
                        val value = v.get(i)
                        require(value is String && (value.isEmpty() || (value.length <= 512 && '/' in value && known.add(value))))
                    }
                    v.toString()
                }
                "readings" -> {
                    require(v is JSONObject && v.length() <= 4096)
                    v.keys().forEach { id -> require(id.length <= 512 && '/' in id && v.getString(id).length <= 96) }
                    v.toString()
                }
                "tiles", "tilesAll" -> {
                    require(v is JSONArray)
                    val parsed = Tile.parse(v)
                    val normalized = JSONArray()
                    for (t in parsed) normalized.put(t.json())
                    normalized.toString()
                }
                else -> when {
                    subgridFlag.matches(k) -> {
                        require(v is Boolean)
                        v
                    }
                    subgridInt.matches(k) -> {
                        require(v is Int && v in -100..200)
                        v
                    }
                    subgridFineInt.matches(k) -> {
                        require(v is Int && v in -10000..10000)
                        v
                    }
                    else -> {
                        require(v is JSONArray && v.length() <= 64)
                        if (k.startsWith("widgets.clock.padding.")) {
                            require(v.length() == 4 && (0..3).all { v.getInt(it) in 0..450 })
                        } else for (i in 0 until v.length()) {
                            val block = v.getJSONObject(i)
                            require(block.getString("pattern").length <= 128 && block.toString().length < 8192)
                        }
                        v.toString()
                    }
                }
            }
        }
        // Restore single-size archives over both slots, even when the device has an existing override.
        output[SettingsRepository.HOME_MASK_ICON]?.let { output.getOrPut(SettingsRepository.DRAWER_MASK_ICON) { it } }
        // A legacy single value must replace both saved directions on an existing install.
        val legacy = output.remove(NativeMotionPolicy.LEGACY_ENGINE_KEY)
        if (legacy != null) {
            output.getOrPut(NativeMotionPolicy.OPEN_PREF_KEY) { legacy }
            output.getOrPut(NativeMotionPolicy.CLOSE_PREF_KEY) { legacy }
        }
        // Legacy accent migration (App UI accent was split out of the old shared accent):
        // archives written before the split have no `ui.accent`; mirror the old `visual.accent`
        // pair into the independent App-UI slot on decode. An archive that already carries
        // `ui.accent` is kept strictly separate: its `visual.accent` stays the tile accent only.
        if ("ui.accent" !in output && "visual.accent" in output) {
            output["ui.accent"] = output.getValue("visual.accent")
            output["visual.accentDark"]?.let { output["ui.accentDark"] = it }
        }
        return output
    }

    /** Learned bindings are a flat JSON object: numeric keyCode/scanCode -> GarahoKey.name. */
    private fun validateLearnedMap(raw: String) {
        val obj = JSONObject(raw)
        require(obj.length() <= 512)
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            require(key.length <= 10 && key.toIntOrNull() != null)
            val value = obj.get(key)
            require(value is String && value.length in 1..64)
        }
    }

    /** Per-tile layer overrides: tile id -> {bgOpacity, bgColor, fgOpacity, hideIcon, hideLabel}. */
    private fun validateLayerOverrides(raw: String) {
        val obj = JSONObject(raw)
        require(obj.length() <= 4096)
        val keys = obj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            require(id.length in 1..512)
            val value = obj.get(id)
            require(value is JSONObject)
            if (value.has("bgOpacity")) require(value.get("bgOpacity") is Int && value.getInt("bgOpacity") in 0..100)
            if (value.has("fgOpacity")) require(value.get("fgOpacity") is Int && value.getInt("fgOpacity") in 0..100)
            if (value.has("bgColor")) require(value.get("bgColor") is Int)
            if (value.has("hideIcon")) require(value.get("hideIcon") is Boolean)
            if (value.has("hideLabel")) require(value.get("hideLabel") is Boolean)
        }
    }

    /** Per-widget third-party tile background map: widget/<id> -> {on: Boolean, alpha: 0..100}. */
    private fun validateWidgetBgMap(raw: String) {
        val obj = JSONObject(raw)
        require(obj.length() <= 4096)
        val keys = obj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            require(id.length in 1..512)
            val value = obj.get(id)
            require(value is JSONObject)
            if (value.has("on")) require(value.get("on") is Boolean)
            if (value.has("alpha")) require(value.get("alpha") is Int && value.getInt("alpha") in 0..100)
        }
    }

    /**
     * Validate the compact local preset list. Each preset stores a portable flat object
     * (the same JSON-native value conventions as a v1 desktop object), never a nested
     * preset list. Legacy archives containing 31..64 presets are safely trimmed to the
     * current [PRESET_LIMIT] (30) instead of failing import.
     */
    fun validatePresets(raw: String): String {
        require(raw.length <= LIMIT)
        val arr = JSONArray(raw)
        require(arr.length() <= LEGACY_PRESET_LIMIT)
        val keep = arr.length().coerceAtMost(PRESET_LIMIT)
        val out = if (arr.length() > PRESET_LIMIT) JSONArray() else null
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            require(item.getString("name").length <= 80)
            require(item.optLong("time", 0L) >= 0L)
            val values = item.getJSONObject("values")
            require(!values.has("local_presets"))
            decodeFields(values, false)
            if (out != null && i < keep) out.put(item)
        }
        return out?.toString() ?: raw
    }

    /** Apply only the named fields; unselected fields are left untouched. */
    fun applySelected(p: android.content.SharedPreferences, data: Map<String, Any>, fields: Set<String>) {
        val edit = p.edit()
        for ((k, v) in data) {
            if (k !in fields) continue
            when (v) {
                is Int -> edit.putInt(k, v)
                is Boolean -> edit.putBoolean(k, v)
                is String -> edit.putString(k, v)
                is Set<*> -> edit.putStringSet(k, v.filterIsInstance<String>().toSet())
            }
        }
        edit.apply()
    }

    /** Legacy full replacement, retained for old import callers and tests. */
    fun apply(p: android.content.SharedPreferences, data: Map<String, Any>) {
        val edit = p.edit()
        for (k in p.all.keys) if (portable(k)) edit.remove(k)
        for ((k, v) in data) when (v) {
            is Int -> edit.putInt(k, v)
            is Boolean -> edit.putBoolean(k, v)
            is String -> edit.putString(k, v)
            is Set<*> -> edit.putStringSet(k, v.filterIsInstance<String>().toSet())
        }
        edit.apply()
    }
}
