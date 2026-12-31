package zes.grh.garaho

import android.content.SharedPreferences

/**
 * Pure policy and re-entrancy guard for the Music Control page's open/close transitions.
 * It deliberately has no reference to Playback / MediaController: closing the page must
 * never pause, stop or otherwise mutate background playback, nothing in this policy can.
 */
internal object MusicAnimationPolicy {
    const val KEY_OPEN = "motion.openEnabled"
    const val KEY_CLOSE = "motion.closeEnabled"
    const val KEY_ALL_OFF = "motion.allOff"
    const val KEY_LOW_PERF = "perf.lowSpecMode"

    fun openPrefEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_OPEN, FactoryDefaults.MOTION_OPEN_ENABLED)

    fun closePrefEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_CLOSE, FactoryDefaults.MOTION_CLOSE_ENABLED)

    /** Global all-off and low-performance mode override both manual switches. */
    fun shouldAnimateOpen(prefs: SharedPreferences): Boolean =
        openPrefEnabled(prefs) && !prefs.getBoolean(KEY_ALL_OFF, false) && !prefs.getBoolean(KEY_LOW_PERF, false)

    fun shouldAnimateClose(prefs: SharedPreferences): Boolean =
        closePrefEnabled(prefs) && !prefs.getBoolean(KEY_ALL_OFF, false) && !prefs.getBoolean(KEY_LOW_PERF, false)

    /**
     * Prevents duplicate close starts / duplicate end callbacks when Back, softkey and the
     * global hang-up key arrive in quick succession or during the closing transition.
     */
    class CloseGuard {
        var closing: Boolean = false
            private set
        var closed: Boolean = false
            private set

        /** Returns true exactly once for the first close request; false for all duplicates. */
        fun beginClose(): Boolean {
            if (closing || closed) return false
            closing = true
            return true
        }

        /** Returns true exactly once when the dismissal actually completes. */
        fun complete(): Boolean {
            if (closed) return false
            closed = true
            closing = false
            return true
        }

        /** The animation was interrupted before dismissal; allow a later clean close. */
        fun cancel() {
            if (!closed) closing = false
        }
    }
}
