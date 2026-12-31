package zes.grh.core.systembars

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Registration helper for context-registered receivers that listen **only** to protected
 * system broadcasts (broadcasts a third-party app cannot send).
 *
 * AndroidX [ContextCompat.RECEIVER_NOT_EXPORTED] is not safe for these filters on API < 33:
 * it adds the app-signature permission `<package>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`,
 * which system_server / SystemUI cannot hold, so the broadcast is dropped with a
 * `Permission Denial` (verified on F-03L API 27 for USER_PRESENT and BATTERY_CHANGED, and a
 * Permission Denial also blocks ACTION_SCREEN_OFF from reaching Home).
 *
 * On API 33+ system broadcasts are exempt from the dynamic-receiver export restriction, so
 * the recommended NOT_EXPORTED flag is used there. On API < 33, EXPORTED is safe here because
 * every action in [PROTECTED_SYSTEM_ACTIONS] is a protected broadcast: a third-party app
 * cannot send it. Do not use this helper for app-internal / non-protected broadcasts — those
 * must stay on `ContextCompat.RECEIVER_NOT_EXPORTED` directly.
 */
object ProtectedSystemBroadcastReceiver {

    /** Exact allow-list of protected system actions this helper may register. */
    @Suppress("DEPRECATION") // ACTION_WALLPAPER_CHANGED is still a protected system broadcast.
    val PROTECTED_SYSTEM_ACTIONS: Set<String> = setOf(
        Intent.ACTION_SCREEN_ON,
        Intent.ACTION_SCREEN_OFF,
        Intent.ACTION_USER_PRESENT,
        Intent.ACTION_BATTERY_CHANGED,
        Intent.ACTION_TIME_CHANGED,
        Intent.ACTION_TIMEZONE_CHANGED,
        Intent.ACTION_DATE_CHANGED,
        Intent.ACTION_WALLPAPER_CHANGED,
        AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED
    )

    fun isProtectedSystemAction(action: String?): Boolean =
        action != null && action in PROTECTED_SYSTEM_ACTIONS

    /** True only when [actions] is non-empty and every action is an allow-listed protected broadcast. */
    fun isProtectedSystemActions(actions: Collection<String>): Boolean =
        actions.isNotEmpty() && actions.all { it in PROTECTED_SYSTEM_ACTIONS }

    /**
     * API < 33: EXPORTED (the system sender cannot hold the AndroidX app-signature permission).
     * API >= 33: NOT_EXPORTED (system broadcasts remain exempt from the export restriction).
     */
    fun receiverFlags(sdkInt: Int): Int =
        if (sdkInt >= 33) ContextCompat.RECEIVER_NOT_EXPORTED else ContextCompat.RECEIVER_EXPORTED

    /**
     * Registers [receiver] for the protected system-broadcast [filter] with the API-correct
     * export flag. Throws [IllegalArgumentException] for anything outside the allow-list, so a
     * future non-system listener cannot silently opt out of the NOT_EXPORTED hardening.
     */
    fun register(context: Context, receiver: BroadcastReceiver, filter: IntentFilter): Intent? {
        val actions = filter.actionsIterator()?.asSequence()?.toList().orEmpty()
        require(isProtectedSystemActions(actions)) {
            "ProtectedSystemBroadcastReceiver only accepts protected system-broadcast filters; got $actions"
        }
        return ContextCompat.registerReceiver(context, receiver, filter, receiverFlags(Build.VERSION.SDK_INT))
    }
}
