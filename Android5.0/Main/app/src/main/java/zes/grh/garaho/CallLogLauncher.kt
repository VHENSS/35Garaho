package zes.grh.garaho

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CallLog

/** Home physical Call/Dial key action (default CALL_LOG). */
enum class CallKeyAction(val id: Int) {
    CALL_LOG(0),
    SYSTEM_DIALER(1),
    OFF(2);

    companion object {
        fun fromId(id: Int): CallKeyAction = values().firstOrNull { it.id == id } ?: CALL_LOG
        val options: List<CallKeyAction> = values().toList()
    }
}

/**
 * KYF42's OEM Home Call key launches `jp.kyocera.pairFunction/.PairActivity` with action
 * `jp.kyocera.pairFunction.action.start`. This launcher reproduces that from 35Garaho, and
 * falls back safely to the standard Call Log then Dialer on other/restricted ROMs.
 */
internal object CallLogLauncher {
    const val PREFS_KEY = "garaho.callKey.action"
    const val KYOCERA_PACKAGE = "jp.kyocera.pairFunction"
    const val KYOCERA_ACTIVITY = "jp.kyocera.pairFunction.PairActivity"
    const val KYOCERA_ACTION = "jp.kyocera.pairFunction.action.start"

    enum class Target { KYOCERA_PAIR, ANDROID_CALL_LOG, ANDROID_DIALER }

    fun action(prefs: SharedPreferences): CallKeyAction =
        CallKeyAction.fromId(prefs.getInt(PREFS_KEY, CallKeyAction.CALL_LOG.id))

    fun setAction(prefs: SharedPreferences, action: CallKeyAction) {
        prefs.edit().putInt(PREFS_KEY, action.id).apply()
    }

    fun kyoceraIntent(): Intent = Intent(KYOCERA_ACTION)
        .setComponent(ComponentName(KYOCERA_PACKAGE, KYOCERA_ACTIVITY))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    fun androidCallLogIntent(): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(CallLog.Calls.CONTENT_URI, CallLog.Calls.CONTENT_TYPE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun dialerIntent(): Intent = Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Pure fallback order (unit-testable): CALL_LOG → Kyocera OEM (if launchable) → Android
     * Call Log → Dialer; SYSTEM_DIALER → Dialer only; OFF → empty.
     */
    fun plan(action: CallKeyAction, kyoceraLaunchable: Boolean): List<Target> = when (action) {
        CallKeyAction.CALL_LOG -> buildList {
            if (kyoceraLaunchable) add(Target.KYOCERA_PAIR)
            add(Target.ANDROID_CALL_LOG)
            add(Target.ANDROID_DIALER)
        }
        CallKeyAction.SYSTEM_DIALER -> listOf(Target.ANDROID_DIALER)
        CallKeyAction.OFF -> emptyList()
    }

    /** Resolve + exported/permission check for the Kyocera PairActivity. */
    fun kyoceraAvailable(context: Context): Boolean {
        val intent = kyoceraIntent()
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.resolveActivity(
                    intent, PackageManager.ResolveInfoFlags.of(0L)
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
        return NotificationPanelLauncher.isLaunchable(info.exported, permission, granted)
    }

    private fun startSafely(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: SecurityException) {
        false
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: RuntimeException) {
        false
    }

    /** Launches via the preference-selected fallback chain; returns the target actually used. */
    fun launchWithFallback(context: Context, prefs: SharedPreferences): Target? {
        val action = action(prefs)
        val kyocera = if (action == CallKeyAction.CALL_LOG) kyoceraAvailable(context) else false
        for (target in plan(action, kyocera)) {
            val intent = when (target) {
                Target.KYOCERA_PAIR -> kyoceraIntent()
                Target.ANDROID_CALL_LOG -> androidCallLogIntent()
                Target.ANDROID_DIALER -> dialerIntent()
            }
            if (startSafely(context, intent)) return target
        }
        return null
    }
}
