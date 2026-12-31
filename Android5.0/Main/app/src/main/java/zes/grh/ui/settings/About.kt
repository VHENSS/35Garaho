package zes.grh.ui.settings

import zes.grh.ui.launcher.Home

/**
 * Keypad-first full-screen About reader. Keeps the public entry signature used by the live
 * Settings callbacks while routing to [KeypadAboutReader]: identity/version/intro, privacy
 * and permissions (with the keypad-operated Permissions & Diagnostics screen), Open-Meteo /
 * JMA weather credits, project/licence notes, third-party licence documents and the grouped
 * dependency list — all reachable with D-pad/OK/Back and the softkey bar.
 */
fun showAbout(h: Home) { KeypadAboutReader(h).show() }
