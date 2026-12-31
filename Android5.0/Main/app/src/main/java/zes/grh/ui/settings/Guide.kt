package zes.grh.ui.settings

import zes.grh.ui.launcher.Home

/**
 * Keypad-first full-screen User Guide reader. Keeps the public entry signature used by the
 * live Settings callbacks while routing to the full-screen [KeypadGuideReader]: all eight
 * localized `guide_titles` / `guide_bodies` chapters, D-pad chapter/section navigation,
 * top-aligned auto-scroll, softkeys and Back. No touch `Panel` is opened on this path.
 */
fun showGuide(h: Home) { KeypadGuideReader(h, overview = false).show() }
