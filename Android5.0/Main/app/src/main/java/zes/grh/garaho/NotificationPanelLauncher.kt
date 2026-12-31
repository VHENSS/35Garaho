package zes.grh.garaho

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build

/**
 * Single launcher for every notification-panel trigger in 35Garaho.
 *
 * Two selectable backends:
 *  - ANDROID_NATIVE (0): the AOSP notification shade via StatusBarManager reflection.
 *  - KYOCERA_OEM (1): Kyocera's rebuilt notification list, verified live on KYF42 as
 *    `com.android.systemui/.statusbar.NotificationActivity` (MAIN + DEFAULT, launched by
 *    jp.kyocera.afphome with an explicit component + NEW_TASK).
 *
 * The OEM path is always validated at runtime (exists, exported, no unheld activity
 * permission). Any ActivityNotFoundException / SecurityException falls back automatically
 * to the native shade; an unsupported device never crashes and never needs root.
 *
 * The visible notification list is NOT drawn by this app: it is Android SystemUI's shade or
 * Kyocera's own single-column NotificationActivity. 35Garaho neither requests nor renders
 * notification text (MediaAccess filters every notification type out and never calls
 * getActiveNotifications), so the panel's MD2 styling cannot and must not be recreated here.
 */
internal object NotificationPanelLauncher {
    const val PREFS_KEY = "garaho.notif.panel"
    const val MODE_ANDROID_NATIVE = 0
    const val MODE_KYOCERA_OEM = 1
    const val MODE_COUNT = 2

    const val KYOCERA_PACKAGE = "com.android.systemui"
    const val KYOCERA_CLASS = "com.android.systemui.statusbar.NotificationActivity"

    fun normalizeMode(raw: Int): Int =
        if (raw == MODE_KYOCERA_OEM) MODE_KYOCERA_OEM else MODE_ANDROID_NATIVE

    fun mode(prefs: SharedPreferences): Int = normalizeMode(prefs.getInt(PREFS_KEY, MODE_ANDROID_NATIVE))

    fun setMode(prefs: SharedPreferences, mode: Int) {
        prefs.edit().putInt(PREFS_KEY, normalizeMode(mode)).apply()
    }

    fun nextMode(prefs: SharedPreferences, dir: Int): Int {
        val next = if (dir < 0) MODE_ANDROID_NATIVE else MODE_KYOCERA_OEM
        setMode(prefs, next)
        return next
    }

    fun kyoceraComponent(): ComponentName = ComponentName(KYOCERA_PACKAGE, KYOCERA_CLASS)

    /** Pure exported/permission eligibility check for the detected ActivityInfo. */
    fun isLaunchable(exported: Boolean, requiredPermission: String?, permissionGranted: Boolean): Boolean =
        exported && (requiredPermission.isNullOrEmpty() || permissionGranted)

    /**
     * Live detection for the Settings status hint. Returns true only when the Kyocera
     * NotificationActivity resolves and is genuinely launchable by this app's UID.
     */
    fun kyoceraAvailable(context: Context): Boolean {
        val intent = Intent().setComponent(kyoceraComponent()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.resolveActivity(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0L)
                )?.activityInfo
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.resolveActivity(intent, 0)?.activityInfo
            }
        }.getOrNull() ?: return false
        val permission = info.permission
        val granted = permission.isNullOrEmpty() ||
            runCatching { androidx.core.content.ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED }
                .getOrDefault(false)
        return isLaunchable(info.exported, permission, granted)
    }

    /** Ordered backend attempts for the chosen mode; pure and unit-testable. */
    fun attemptOrder(chosenMode: Int, kyoceraLaunchable: Boolean): List<Int> {
        val mode = normalizeMode(chosenMode)
        return if (mode == MODE_KYOCERA_OEM && kyoceraLaunchable) {
            listOf(MODE_KYOCERA_OEM, MODE_ANDROID_NATIVE)
        } else listOf(MODE_ANDROID_NATIVE)
    }

    private fun launchKyocera(context: Context, prefs: SharedPreferences): Boolean {
        if (!kyoceraAvailable(context)) return false
        return try {
            val intent = Intent().setComponent(kyoceraComponent()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val style = PanelMotion.effective(prefs, PanelMotion.OPEN)
            if (style == PanelMotion.Style.NONE) intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            val options = runCatching { PanelMotion.notificationOptions(context, style) }.getOrNull()
            if (options == null) context.startActivity(intent)
            else try {
                context.startActivity(intent, options)
            } catch (_: IllegalArgumentException) {
                context.startActivity(intent)
            }
            (context as? zes.grh.ui.launcher.Home)?.onNotificationPanelLaunched()
            true
        } catch (_: SecurityException) {
            false
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    @Suppress("PrivateApi", "DEPRECATION")
    private fun launchNativeShade(context: Context): Boolean = runCatching {
        val sb = context.getSystemService("statusbar")
        val cls = Class.forName("android.app.StatusBarManager")
        val method = runCatching { cls.getMethod("expandNotificationsPanel") }.getOrNull()
            ?: cls.getMethod("expand")
        method.invoke(sb)
        true
    }.getOrDefault(false)

    /**
     * Opens the notification panel via the configured backend. Returns true when a panel
     * was requested; `onFallback` runs only when even the native shade is blocked (for
     * example by a restrictive ROM), so the caller can open Control Center as a last resort.
     */
    fun open(context: Context, prefs: SharedPreferences, onFallback: (() -> Unit)? = null): Boolean {
        val kyocera = kyoceraAvailable(context)
        for (attempt in attemptOrder(mode(prefs), kyocera)) {
            if (attempt == MODE_KYOCERA_OEM) {
                if (launchKyocera(context, prefs)) return true
            } else if (launchNativeShade(context)) return true
        }
        onFallback?.invoke()
        return false
    }

}
