package zes.grh.core.anim

import android.content.Context

/**
 * Pure system-package filter for return-to-home tracking.
 *
 * 35Garaho intentionally does not request external usage-access permissions; return animations rely solely
 * on the launcher's own in-memory launch records (desktop tiles and app drawer launches).
 */
internal object AppReturnTracker {
    private val ignoredPackages = setOf(
        "com.android.systemui",
        "android",
        "com.android.keyguard",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.android.dreams.basic",
        "com.android.dreams.phototable",
        "com.android.screensaver",
        "com.android.wallpaper.livepicker"
    )

    /** Pure filter excluding system UI, keyguard/lockscreen, dream, permission dialogs, and self. */
    internal fun isIgnoredSystemPackage(pkg: String, cls: String? = null, selfPackage: String): Boolean {
        if (pkg.isBlank() || pkg == selfPackage || pkg in ignoredPackages) return true
        val lowerPkg = pkg.lowercase()
        if (lowerPkg.startsWith("com.android.dreams.") ||
            ".systemui" in lowerPkg ||
            ".keyguard" in lowerPkg ||
            ".lockscreen" in lowerPkg ||
            ".permissioncontroller" in lowerPkg ||
            ".biometric" in lowerPkg
        ) return true
        if (!cls.isNullOrBlank()) {
            val lowerCls = cls.lowercase()
            if ("keyguard" in lowerCls ||
                "lockscreen" in lowerCls ||
                "biometricprompt" in lowerCls ||
                "grantpermissions" in lowerCls ||
                "dreamactivity" in lowerCls
            ) return true
        }
        return false
    }

    /** External usage-access tracking is intentionally disabled; return null so Motion uses internal launch records. */
    fun detectClosingApp(context: Context, selfPackage: String, lookbackMs: Long = 120_000L): Pair<String, String?>? = null
}
