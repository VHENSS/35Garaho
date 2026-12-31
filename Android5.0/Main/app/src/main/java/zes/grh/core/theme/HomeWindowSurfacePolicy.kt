package zes.grh.core.theme

/**
 * Window-surface contract for the Home activity (pure policy, unit-tested on the JVM).
 *
 * Only a **live system wallpaper** (Material.source == 1) may use a transparent window
 * behind `FLAG_SHOW_WALLPAPER`. Solid / LIGHT_GREY / custom-bitmap backdrops are painted by
 * Home itself and must keep an **opaque** window background even when native motion asks
 * WindowManager for the wallpaper target flag:
 *
 *  - On Android 8.1 OEM firmware (F-03L), the idle keyguard hides/destroys the OEM
 *    NavigationBar window while `mWallpaperTarget` is the keyguard StatusBar. Leaving
 *    Home transparent + `FLAG_SHOW_WALLPAPER` on a solid Home exposed the ROM's default
 *    system wallpaper in the 96 px softkey strip for the whole keyguard period.
 *  - Even with opaque window background, retaining `FLAG_SHOW_WALLPAPER` on a solid Home
 *    lets F-03L's physical-wake idle-keyguard state keep Home visible above the keyguard:
 *    the user saw Home tiles but input went to the keyguard StatusBar and the OEM
 *    NavigationBar was gone ("can display but cannot operate, bottom bar lost").
 *    Therefore a solid/custom Home must NOT carry the flag at all. Native close motion keeps
 *    working through HomeThemeNativeAnim / the system task animation; the flag is reserved
 *    for a real live system wallpaper (source == 1), where transparent background + flag is
 *    the correct and unchanged path.
 */
internal object HomeWindowSurfacePolicy {
    const val SOURCE_SOLID = 0
    const val SOURCE_SYSTEM_WALLPAPER = 1
    const val SOURCE_CUSTOM_BITMAP = 2

    /** Only a real live system wallpaper may carry FLAG_SHOW_WALLPAPER. */
    fun usesSystemWallpaperFlag(source: Int): Boolean = source == SOURCE_SYSTEM_WALLPAPER

    /**
     * Window background to pair with the flag. System wallpaper: transparent so the
     * wallpaper shows through. Solid / LIGHT_GREY / custom bitmap: opaque flat backdrop,
     * never transparent and never a wallpaper leak.
     */
    fun windowBackgroundColor(source: Int, flatBackground: Int): Int =
        if (source == SOURCE_SYSTEM_WALLPAPER) 0
        else (flatBackground or 0xFF000000.toInt())

    fun windowBackgroundAlpha(source: Int): Int = if (source == SOURCE_SYSTEM_WALLPAPER) 0 else 255
}
