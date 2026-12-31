package zes.grh.core.systembars

import android.app.Activity
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.os.Build

/**
 * First-class app-wide screen orientation lock policy (`ui.screenOrientation`).
 *
 * Three modes:
 *  - [AUTO] (0): [ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED] — only when explicitly chosen
 *  - [PORTRAIT] (1, factory default): [ActivityInfo.SCREEN_ORIENTATION_PORTRAIT]
 *  - [LANDSCAPE] (2): [ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE]
 *
 * The default also applies when `ui.screenOrientation` has never been written (fresh install
 * or an old backup with no value): [read] returns [PORTRAIT]. Explicitly stored values —
 * including `0` ([AUTO]) — are always preserved and are never rewritten by a read.
 *
 * Pure policy logic is separated from the [Activity] call so it can be unit-tested on the JVM.
 */
object OrientationPolicyHelper {
    const val KEY_ORIENTATION = "ui.screenOrientation"

    const val AUTO = 0
    const val PORTRAIT = 1
    const val LANDSCAPE = 2
    /** Factory default: fresh installs (absent key) start in portrait. */
    const val DEFAULT = PORTRAIT

    /** Android 16+ large-screen threshold at which `requestedOrientation` is ignored. */
    const val LARGE_SCREEN_SW_DP = 600

    val LABEL_KEYS: List<String> = listOf(
        "settings_v2_orientation_auto",
        "settings_v2_orientation_portrait",
        "settings_v2_orientation_landscape"
    )

    fun normalize(raw: Int): Int = when (raw) {
        AUTO, PORTRAIT, LANDSCAPE -> raw
        else -> DEFAULT
    }

    fun read(prefs: SharedPreferences): Int =
        normalize(prefs.getInt(KEY_ORIENTATION, DEFAULT))

    fun write(prefs: SharedPreferences, mode: Int): Int {
        val clean = normalize(mode)
        prefs.edit().putInt(KEY_ORIENTATION, clean).apply()
        return clean
    }

    fun next(prefs: SharedPreferences, dir: Int): Int {
        val cur = read(prefs)
        val next = ((cur + dir) % 3 + 3) % 3
        return write(prefs, next)
    }

    fun activityOrientationFor(mode: Int): Int = when (normalize(mode)) {
        PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    fun labelKeyFor(mode: Int): String = LABEL_KEYS[normalize(mode)]

    /**
     * Android 16 (API 36) ignores `requestedOrientation` for apps targeting API 36+ on large
     * screens (`smallestScreenWidthDp >= 600dp`). This pure predicate is true only in that
     * exact case: it stays false for every phone (and for the current targetSdk 35, where the
     * system still honours the request). The logical preference is always kept; callers can
     * use this to present the lock as best-effort on large screens.
     */
    fun isRequestedOrientationIgnored(
        sdkInt: Int,
        smallestScreenWidthDp: Int,
        targetSdkInt: Int
    ): Boolean = sdkInt >= 36 &&
        targetSdkInt >= 36 &&
        smallestScreenWidthDp >= LARGE_SCREEN_SW_DP

    /**
     * Applies the stored orientation policy to [activity].
     *
     * Guards defensively against Android 8.0 (API 26) `IllegalStateException`
     * ("Only fullscreen opaque activities can request orientation") and any OEM/multi-window
     * rejection so calling this in `onCreate` or on live preference change can never crash.
     * On Android 16+ large screens with targetSdk 36+ the request is ignored by the platform,
     * so the no-op call is skipped (the persisted preference is untouched).
     */
    fun apply(activity: Activity, prefs: SharedPreferences): Boolean =
        applyMode(activity, read(prefs))

    fun applyMode(activity: Activity, mode: Int): Boolean {
        val target = activityOrientationFor(mode)
        if (activity.requestedOrientation == target) return true
        val config = activity.resources.configuration
        if (isRequestedOrientationIgnored(
                Build.VERSION.SDK_INT,
                config.smallestScreenWidthDp,
                activity.applicationInfo.targetSdkVersion
            )
        ) return false
        return runCatching {
            activity.requestedOrientation = target
            true
        }.getOrDefault(false)
    }
}
