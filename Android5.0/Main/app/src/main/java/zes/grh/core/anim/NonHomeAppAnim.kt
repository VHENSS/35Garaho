package zes.grh.core.anim

import android.content.SharedPreferences

/**
 * Animation styles for launching / returning from apps that are NOT placed on the Home grid
 * (App Drawer, Search, quick shortcuts, external jumps). Apps on Home keep the normal
 * tile-zoom Motion settings unchanged.
 *
 * Open option order: SLIDE_UP, SLIDE_DOWN, FADE, SCALE, NONE
 * Close option order: SLIDE_DOWN, SLIDE_UP, FADE, SCALE, NONE
 * The shared numeric ids are: 0=SLIDE_UP, 1=SLIDE_DOWN, 2=FADE, 3=SCALE, 4=NONE.
 * Defaults: open=SLIDE_UP(0), close=SLIDE_DOWN(1).
 */
enum class NonHomeAppAnim(val id: Int) {
    SLIDE_UP(0),
    SLIDE_DOWN(1),
    FADE(2),
    SCALE(3),
    NONE(4);

    companion object {
        fun fromId(id: Int): NonHomeAppAnim = values().firstOrNull { it.id == id } ?: SLIDE_UP
        val openOptions: List<NonHomeAppAnim> = listOf(SLIDE_UP, SLIDE_DOWN, FADE, SCALE, NONE)
        val closeOptions: List<NonHomeAppAnim> = listOf(SLIDE_DOWN, SLIDE_UP, FADE, SCALE, NONE)
    }
}

internal object NonHomeAppAnimConfig {
    const val KEY_OPEN = "motion.nonHomeOpen"
    const val KEY_CLOSE = "motion.nonHomeClose"
    const val DEFAULT_OPEN = 0   // SLIDE_UP
    const val DEFAULT_CLOSE = 1  // SLIDE_DOWN

    fun readOpen(prefs: SharedPreferences): NonHomeAppAnim =
        NonHomeAppAnim.fromId(prefs.getInt(KEY_OPEN, DEFAULT_OPEN).let { if (it in 0..4) it else DEFAULT_OPEN })

    fun readClose(prefs: SharedPreferences): NonHomeAppAnim =
        NonHomeAppAnim.fromId(prefs.getInt(KEY_CLOSE, DEFAULT_CLOSE).let { if (it in 0..4) it else DEFAULT_CLOSE })

    fun writeOpen(prefs: SharedPreferences, anim: NonHomeAppAnim) {
        prefs.edit().putInt(KEY_OPEN, anim.id).apply()
    }

    fun writeClose(prefs: SharedPreferences, anim: NonHomeAppAnim) {
        prefs.edit().putInt(KEY_CLOSE, anim.id).apply()
    }

    fun openEnabled(prefs: SharedPreferences): Boolean =
        readOpen(prefs) != NonHomeAppAnim.NONE &&
            NativeMotionPolicy.isOpenEnabled(prefs) &&
            !prefs.getBoolean("motion.allOff", false) &&
            !prefs.getBoolean("perf.lowSpecMode", false)

    fun closeEnabled(prefs: SharedPreferences): Boolean =
        readClose(prefs) != NonHomeAppAnim.NONE &&
            NativeMotionPolicy.isCloseEnabled(prefs) &&
            !prefs.getBoolean("motion.allOff", false) &&
            !prefs.getBoolean("perf.lowSpecMode", false)

    /** Home apps keep their normal tile animation; only apps without a Home tile use this path. */
    fun appliesTo(homePresent: Boolean): Boolean = !homePresent

    /**
     * Routing decision used by Home.launch and pure tests: returns the chosen non-home open
     * style when this app has no Home tile, or null when the normal Home tile path applies.
     */
    fun openRoute(prefs: SharedPreferences, homePresent: Boolean): NonHomeAppAnim? =
        if (appliesTo(homePresent) && openEnabled(prefs)) readOpen(prefs) else null

    fun closeRoute(prefs: SharedPreferences, homePresent: Boolean): NonHomeAppAnim? =
        if (appliesTo(homePresent) && closeEnabled(prefs)) readClose(prefs) else null

    fun enterAnimRes(anim: NonHomeAppAnim): Int = when (anim) {
        NonHomeAppAnim.SLIDE_UP -> zes.grh.R.anim.nonhome_slide_up_in
        NonHomeAppAnim.SLIDE_DOWN -> zes.grh.R.anim.nonhome_slide_down_in
        NonHomeAppAnim.FADE -> zes.grh.R.anim.nonhome_fade_in
        NonHomeAppAnim.SCALE -> zes.grh.R.anim.nonhome_scale_in
        NonHomeAppAnim.NONE -> zes.grh.R.anim.anim_none
    }
}
