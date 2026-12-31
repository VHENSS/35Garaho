package zes.grh.ui.settings

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import java.lang.ref.WeakReference
import zes.grh.R
import zes.grh.ui.launcher.Home
import zes.grh.widget.controls.MediaAccess

/**
 * Permission and system-status helpers shared by the keypad-operated
 * Permissions & Diagnostics screen, the About reader and the Home entry rows.
 */
object PermissionsPanel {
    const val REQUEST_CODE_PERM = 504

    private val activeRefreshers = ArrayList<WeakReference<() -> Unit>>()

    private fun registerRefresher(refresher: () -> Unit) {
        pruneRefreshers()
        activeRefreshers.add(WeakReference(refresher))
    }

    private fun pruneRefreshers() {
        val it = activeRefreshers.iterator()
        while (it.hasNext()) {
            if (it.next().get() == null) it.remove()
        }
    }

    /** Re-query live permission and system statuses for any visible Permissions UI. */
    fun refreshVisible() {
        pruneRefreshers()
        for (i in activeRefreshers.indices) {
            activeRefreshers[i].get()?.invoke()
        }
    }

    private fun isGrantedRuntime(h: Home, perm: String): Boolean {
        return if (Build.VERSION.SDK_INT >= 23) {
            h.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun canWriteSettings(h: Home): Boolean {
        return if (Build.VERSION.SDK_INT >= 23) {
            runCatching { Settings.System.canWrite(h) }.getOrDefault(false)
        } else {
            true
        }
    }

    private fun isNotificationListenerEnabled(h: Home): Boolean {
        val enabled = runCatching {
            Settings.Secure.getString(h.contentResolver, "enabled_notification_listeners")
        }.getOrNull().orEmpty()
        if (enabled.isBlank()) return false
        val cmp = ComponentName(h, MediaAccess::class.java)
        val flat = cmp.flattenToString()
        val shortFlat = cmp.flattenToShortString()
        return enabled.split(':').any { entry ->
            val trimmed = entry.trim()
            trimmed.equals(flat, ignoreCase = true) || trimmed.equals(shortFlat, ignoreCase = true)
        }
    }

    private fun isDefaultHome(h: Home): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = runCatching {
            h.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull()
        return resolved?.activityInfo?.packageName == h.packageName
    }

    /** Brief live summary subtitle for Settings / About entry rows. */
    fun summary(h: Home): String {
        val total = 4
        var granted = 0
        if (isGrantedRuntime(h, Manifest.permission.READ_CALENDAR)) granted++
        if (isGrantedRuntime(h, Manifest.permission.ACCESS_COARSE_LOCATION)) granted++
        if (canWriteSettings(h)) granted++
        if (isNotificationListenerEnabled(h)) granted++
        return if (granted == total) {
            h.getString(R.string.perm_summary_all_granted, total)
        } else {
            h.getString(R.string.perm_summary_counts, granted, total)
        }
    }
}
