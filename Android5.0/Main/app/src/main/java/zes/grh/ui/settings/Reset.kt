package zes.grh.ui.settings

import zes.grh.R

/** Only settings owned by the selected group can change. Files and secrets are separate. */
object Reset {
    enum class Group(val title:Int) {
        SHADOW(R.string.reset_shadow), THEME(R.string.z_theme), GRID(R.string.reset_grid),
        LAYOUT(R.string.z_layout), DRAWER(R.string.z_drawer), ICONS(R.string.z_icons),
        CLOCK(R.string.z_customclock), CALENDAR(R.string.z_calendar), ALARM(R.string.z_alarm), MEDIA(R.string.ctrl_settings),
        MOTION(R.string.z_motion), FONT(R.string.z_font), LANGUAGE(R.string.z_language),
        BARS(R.string.z_bars), WEATHER(R.string.z_weather), GESTURE(R.string.z_gestures),
        LOCKSCREEN(R.string.lock_screen_title), ALL(R.string.reset_all)
    }
    private val shadow=setOf("visual.shadow","visual.gloss","visual.soft","visual.angle","visual.press","visual.offset")
    private val icon=setOf("visual.pack","visual.uniform","visual.shape","visual.zoom","visual.tint","visual.corner","visual.labels","visual.iconScale","visual.labelSp",
        "visual.iconShadow","visual.iconShadowIntensity","visual.iconShadowOffset","visual.iconShadowSoft","visual.iconShadowAngle",
        "tile.2x1.icon","tile.2x1.label","tile.2x1.gap","tile.2x1.pad","tile.4x2.icon","tile.4x2.label","tile.4x2.gap","tile.4x2.pad")
    private val grid=setOf("cols","rows","left","top","right","bottom","gapX","gapY","gapLinked","appInset","labelGap","dots","paged","stretch","drawercols","drawerRows","drawerGapX","drawerGapY","board.autoCompact","board.bounce","menu.horizontal",
        "board.infinite","board.customHome","board.homeX","board.homeY")
    fun matches(g:Group,k:String):Boolean=when(g) {
        Group.SHADOW -> k in shadow
        Group.THEME -> (k.startsWith("visual.") && k !in icon) || k.startsWith("dialog.") || k=="tile.opacity"
        Group.ICONS -> k in icon || k.startsWith("tile.layout.")
        Group.GRID -> k in grid || k.startsWith("widgets.padding.") || k.startsWith("widget.open.") || k.startsWith("widgets.tune.") || k.startsWith("widgets.font.") || k.startsWith("widgets.part.")
        Group.LAYOUT -> k in grid || k.startsWith("widgets.padding.") || k.startsWith("widget.open.") || k.startsWith("widgets.tune.") || k.startsWith("widgets.font.") || k.startsWith("widgets.part.") || k in setOf("tiles","tilesAll","removedAll","all","hideSettings")
        Group.DRAWER -> k.startsWith("drawer") || k=="homeShortcuts"
        Group.CLOCK -> k.startsWith("widgets.clock.") || k=="widgets.magnetic"
        Group.CALENDAR -> k.startsWith("widgets.calendar.") || k in setOf("widgets.agenda","widgets.monday","widgets.holidays")
        Group.ALARM -> k.startsWith("widgets.alarm.")
        Group.MEDIA -> k=="controls.coverRadius" || k=="controls.buttons" || k=="controls.controlsLayout" ||
            k=="controls.showTitle" || k=="controls.showArtist" || k=="controls.showAlbum" ||
            k=="controls.musicLayout" || k.startsWith("controls.musicLayout.")
        Group.MOTION -> k.startsWith("motion.") || k=="drawerAnimation"
        Group.FONT -> k=="font"
        Group.LANGUAGE -> k=="lang"
        Group.BARS -> k=="status" || k=="nav"
        Group.WEATHER -> k.startsWith("weather.")
        Group.GESTURE -> k.startsWith("gesture.")
        Group.LOCKSCREEN -> k.startsWith("lockscreen.") || k.startsWith("lock.")
        Group.ALL -> Group.values().any { it!=Group.ALL && matches(it,k) }
    }
}
