package zes.grh.garaho

import android.app.Activity
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.OemSoftkeyBridge
import zes.grh.core.keypad.SoftkeyBarEngine
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import kotlin.math.roundToInt

/**
 * Restrained-MD2 Control Center for the 320dp KYF42 keypad screen.
 *
 * Layout (top → bottom, all on one flat #FFFFFF / #121212 surface, no cards):
 *  - 22sp page title, 16dp keyline.
 *  - A single-column, full-width tonal toggle list (Wi-Fi, Bluetooth, Airplane, Auto brightness,
 *    Silent, DND, Vibrate, Ring) — uniform 8dp gaps, 4dp MD2 tile corners, 1-line labels.
 *  - Two full-width sliders (Brightness, Media volume): Left/Right steps them inline and the
 *    percentage readout uses tabular numerals. OK on a slider enters a cancellable fine-adjust
 *    mode (Back restores the value captured on entry), matching the previous behaviour.
 *  - Two full-width rows that open System sound settings / Network settings.
 *  - Optional compact keypad-shortcut reference block at the very bottom (existing setting).
 *
 * D-pad: Up/Down moves through the single-column rows (leaving the last toggle row lands on
 * Brightness); Left/Right adjusts sliders and
 * adjusts sliders; OK toggles/opens; long OK opens the matching system settings page; digits
 * 1..9, *, 0, # jump straight to the matching cell. All state is real system state, never faked.
 */
class ControlCenterScreen(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    private val onDismissCallback: (() -> Unit)? = null
) {
    private val d = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).roundToInt()
    private val prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
    private val followBackdrop = zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(prefs)
    private val dark = Md2PanelStyle.dark(surfaceColor)
    private val secondary = if (followBackdrop) {
        androidx.core.graphics.ColorUtils.setAlphaComponent(inkColor, 214)
    } else Md2PanelStyle.mutedInk(surfaceColor, inkColor, 0.62f)
    private val focusConfig = FocusAndLayerConfig(prefs)

    private var selectedIndex = 0
    /** -1 = browsing; BRIGHTNESS/VOLUME = cancellable fine-adjust mode. */
    private var adjustingSlot = -1
    private var adjustBackupValue = 0
    private var closing = false

    private val itemRoots = arrayOfNulls<View>(ControlCenterGridPolicy.ITEM_COUNT)
    private val itemTitles = arrayOfNulls<TextView>(ControlCenterGridPolicy.ITEM_COUNT)
    private val itemValues = arrayOfNulls<TextView>(ControlCenterGridPolicy.ITEM_COUNT)
    private val itemIcons = arrayOfNulls<ImageView>(ControlCenterGridPolicy.ITEM_COUNT)
    private val itemFocusBars = arrayOfNulls<View>(ControlCenterGridPolicy.ITEM_COUNT)
    private val sliderBars = arrayOfNulls<Md2SlimBar>(2)
    private val sliderHints = arrayOfNulls<TextView>(2)
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout

    private data class ItemState(
        val label: String,
        val stateText: String,
        val active: Boolean,
        val unavailable: Boolean = false
    )

    private val dialog = KeypadDialog(activity, keyConfig).apply {
        keyController.longPressableKeys = setOf(GarahoKey.OK)
        onFocusGained = { refreshAll() }
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                if (closing) return true
                if (adjustingSlot >= 0) {
                    when (key) {
                        GarahoKey.DPAD_LEFT -> { stepAdjust(-1); return true }
                        GarahoKey.DPAD_RIGHT -> { stepAdjust(1); return true }
                        else -> return true
                    }
                }
                when (key) {
                    GarahoKey.DPAD_UP -> { selectItem(ControlCenterGridPolicy.moveVertical(selectedIndex, -1)); return true }
                    GarahoKey.DPAD_DOWN -> { selectItem(ControlCenterGridPolicy.moveVertical(selectedIndex, 1)); return true }
                    GarahoKey.DPAD_LEFT -> { horizontalStep(-1, repeatCount); return true }
                    GarahoKey.DPAD_RIGHT -> { horizontalStep(1, repeatCount); return true }
                    else -> return false
                }
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                if (closing) return true
                if (adjustingSlot >= 0) {
                    when (key) {
                        GarahoKey.OK -> { finishAdjust(); return true }
                        GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> {
                            cancelAdjust()
                            return true
                        }
                        else -> return true
                    }
                }
                when (key) {
                    // Defensive fallback: some OEM key stacks deliver a fresh D-pad press through
                    // the short-press path rather than the repeatable path. Handle it in both so
                    // list traversal is always responsive.
                    GarahoKey.DPAD_UP -> { selectItem(ControlCenterGridPolicy.moveVertical(selectedIndex, -1)); return true }
                    GarahoKey.DPAD_DOWN -> { selectItem(ControlCenterGridPolicy.moveVertical(selectedIndex, 1)); return true }
                    GarahoKey.OK -> { activateItem(selectedIndex); return true }
                    GarahoKey.SOFT_LEFT_BOTTOM -> { openSystemSettingsFor(selectedIndex); return true }
                    GarahoKey.SOFT_LEFT_TOP -> { refreshAll(); return true }
                    GarahoKey.SOFT_RIGHT_TOP -> { openSystemSettingsFor(ControlCenterGridPolicy.SOUND_SETTINGS); return true }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { requestClose(); return true }
                    else -> {
                        val idx = ControlCenterGridPolicy.digitIndex(key.grid3x4Index)
                        if (idx >= 0) {
                            selectedIndex = idx
                            refreshAll()
                            activateItem(idx)
                            return true
                        }
                        return false
                    }
                }
            }

            override fun onLongPress(key: GarahoKey): Boolean {
                if (key == GarahoKey.OK && adjustingSlot < 0) {
                    openSystemSettingsFor(selectedIndex)
                    return true
                }
                return false
            }
        }
    }

    private fun audioManager(): AudioManager? =
        activity.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private fun wifiManager(): WifiManager? =
        activity.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private fun notificationManager(): NotificationManager? =
        activity.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    private fun iconRes(key: String): Int =
        activity.resources.getIdentifier("ic_cc_$key", "drawable", activity.packageName)

    @Suppress("DEPRECATION")
    private fun readStates(): List<ItemState> {
        val on = activity.getString(R.string.gui_s_054)
        val off = activity.getString(R.string.gui_s_053)
        val unavail = activity.getString(R.string.gui_s_051)
        val openTxt = activity.getString(R.string.gui_s_057)

        // Wi-Fi
        val wifiState = runCatching {
            val wm = wifiManager()
            if (wm == null) ItemState("Wi-Fi", unavail, false, true)
            else when (wm.wifiState) {
                WifiManager.WIFI_STATE_ENABLED -> ItemState("Wi-Fi", on, true)
                WifiManager.WIFI_STATE_ENABLING, WifiManager.WIFI_STATE_DISABLING -> ItemState("Wi-Fi", "...", false)
                else -> ItemState("Wi-Fi", off, false)
            }
        }.getOrElse { ItemState("Wi-Fi", unavail, false, true) }

        // Bluetooth
        val btState = runCatching {
            val adapter = (activity.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            if (adapter == null) ItemState(activity.getString(R.string.gui_s_045), unavail, false, true)
            else {
                val enabled = adapter.isEnabled
                ItemState(activity.getString(R.string.gui_s_045), if (enabled) on else off, enabled)
            }
        }.getOrElse { ItemState(activity.getString(R.string.gui_s_045), unavail, false, true) }

        // Airplane mode (read-only status + Settings entry; Android forbids 3rd-party direct toggle)
        val airOn = runCatching {
            Settings.Global.getInt(activity.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        }.getOrDefault(false)
        val airplaneState = ItemState(activity.getString(R.string.gui_s_043), if (airOn) on else off, airOn)

        // Auto brightness
        val autoBri = runCatching {
            Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) ==
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        }.getOrDefault(false)
        val autoBriState = ItemState(activity.getString(R.string.gui_s_044), if (autoBri) on else off, autoBri)

        // Ringer mode (Silent / Vibrate / Normal Ring — mutually exclusive)
        val ringer = runCatching { audioManager()?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL }
            .getOrDefault(AudioManager.RINGER_MODE_NORMAL)
        val silentState = ItemState(activity.getString(R.string.gui_s_058),
            if (ringer == AudioManager.RINGER_MODE_SILENT) on else off, ringer == AudioManager.RINGER_MODE_SILENT)
        val vibrateState = ItemState(activity.getString(R.string.gui_s_060),
            if (ringer == AudioManager.RINGER_MODE_VIBRATE) on else off, ringer == AudioManager.RINGER_MODE_VIBRATE)
        val normalState = ItemState(activity.getString(R.string.gui_s_056),
            if (ringer == AudioManager.RINGER_MODE_NORMAL) on else off, ringer == AudioManager.RINGER_MODE_NORMAL)

        // Do Not Disturb (independent from ringer mode)
        val dndState = if (Build.VERSION.SDK_INT >= 23) {
            runCatching {
                val nm = notificationManager()
                val filter = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
                val isDnd = filter != NotificationManager.INTERRUPTION_FILTER_ALL
                ItemState(activity.getString(R.string.gui_s_048), if (isDnd) on else off, isDnd)
            }.getOrElse { ItemState(activity.getString(R.string.gui_s_048), openTxt, false) }
        } else {
            ItemState(activity.getString(R.string.gui_s_048), unavail, false, true)
        }

        // Brightness
        val briRaw = runCatching {
            Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        }.getOrDefault(128)
        val briState = ItemState(activity.getString(R.string.gui_s_046),
            "${ControlCenterGridPolicy.percent(briRaw, 255)}%", adjustingSlot == ControlCenterGridPolicy.BRIGHTNESS)

        // Media volume
        val am = audioManager()
        val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        val curVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        val volState = ItemState(activity.getString(R.string.gui_s_050),
            "${ControlCenterGridPolicy.percent(curVol, maxVol)}%", adjustingSlot == ControlCenterGridPolicy.VOLUME)

        // System settings links
        val soundSettings = ItemState(activity.getString(R.string.gui_s_059), openTxt, false)
        val netSettings = ItemState(activity.getString(R.string.gui_s_052), openTxt, false)

        return listOf(
            wifiState, btState, airplaneState, autoBriState,
            silentState, dndState, vibrateState, normalState,
            briState, volState, soundSettings, netSettings
        )
    }

    @Suppress("DEPRECATION")
    private fun activateItem(idx: Int) {
        when (idx) {
            ControlCenterGridPolicy.BRIGHTNESS -> beginAdjust(ControlCenterGridPolicy.BRIGHTNESS)
            ControlCenterGridPolicy.VOLUME -> beginAdjust(ControlCenterGridPolicy.VOLUME)
            ControlCenterGridPolicy.SOUND_SETTINGS -> launchSafe(Intent(Settings.ACTION_SOUND_SETTINGS))
            ControlCenterGridPolicy.NETWORK_SETTINGS ->
                launchSafe(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_WIFI_SETTINGS))
            else -> when (idx) {
                0 -> { // Wi-Fi
                    if (Build.VERSION.SDK_INT >= 29) {
                        launchSafe(Intent(Settings.Panel.ACTION_WIFI), Intent(Settings.ACTION_WIFI_SETTINGS))
                    } else {
                        val ok = runCatching {
                            val wm = wifiManager() ?: return@runCatching false
                            wm.setWifiEnabled(!wm.isWifiEnabled)
                        }.getOrDefault(false)
                        if (!ok) launchSafe(Intent(Settings.ACTION_WIFI_SETTINGS))
                    }
                }
                1 -> { // Bluetooth
                    val ok = if (Build.VERSION.SDK_INT >= 33) false else runCatching {
                        if (Build.VERSION.SDK_INT >= 31 &&
                            activity.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED) return@runCatching false
                        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return@runCatching false
                        if (adapter.isEnabled) adapter.disable() else adapter.enable()
                    }.getOrDefault(false)
                    if (!ok) launchSafe(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
                2 -> launchSafe(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS))
                3 -> { // Auto-brightness
                    if (!canWriteSettings()) {
                        openWriteSettingsPermission()
                    } else {
                        runCatching {
                            val cur = Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                            val next = if (cur == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
                                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                            Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, next)
                        }
                    }
                }
                4 -> setRingerModeSafe(AudioManager.RINGER_MODE_SILENT)
                5 -> toggleDndSafe()
                6 -> setRingerModeSafe(AudioManager.RINGER_MODE_VIBRATE)
                7 -> setRingerModeSafe(AudioManager.RINGER_MODE_NORMAL)
            }
        }
        refreshAll()
    }

    private fun openSystemSettingsFor(idx: Int) {
        when (idx) {
            0 -> launchSafe(Intent(Settings.ACTION_WIFI_SETTINGS))
            1 -> launchSafe(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            2 -> launchSafe(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS))
            3, ControlCenterGridPolicy.BRIGHTNESS -> launchSafe(Intent(Settings.ACTION_DISPLAY_SETTINGS))
            4, 6, 7, ControlCenterGridPolicy.VOLUME, ControlCenterGridPolicy.SOUND_SETTINGS ->
                launchSafe(Intent(Settings.ACTION_SOUND_SETTINGS))
            5 -> if (Build.VERSION.SDK_INT >= 23) {
                launchSafe(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), Intent(Settings.ACTION_SOUND_SETTINGS))
            } else launchSafe(Intent(Settings.ACTION_SOUND_SETTINGS))
            ControlCenterGridPolicy.NETWORK_SETTINGS ->
                launchSafe(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_WIFI_SETTINGS))
        }
    }

    private fun setRingerModeSafe(mode: Int) {
        val ok = runCatching {
            val am = audioManager() ?: return@runCatching false
            am.ringerMode = mode
            true
        }.getOrDefault(false)
        if (!ok) {
            if (Build.VERSION.SDK_INT >= 23) launchSafe(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), Intent(Settings.ACTION_SOUND_SETTINGS))
            else launchSafe(Intent(Settings.ACTION_SOUND_SETTINGS))
        }
    }

    private fun toggleDndSafe() {
        if (Build.VERSION.SDK_INT < 23) {
            launchSafe(Intent(Settings.ACTION_SOUND_SETTINGS))
            return
        }
        val nm = notificationManager()
        if (nm == null || !nm.isNotificationPolicyAccessGranted) {
            launchSafe(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), Intent(Settings.ACTION_SOUND_SETTINGS))
            return
        }
        runCatching {
            val next = if (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL)
                NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
            nm.setInterruptionFilter(next)
        }
    }

    private fun canWriteSettings(): Boolean =
        if (Build.VERSION.SDK_INT >= 23) Settings.System.canWrite(activity) else true

    private fun openWriteSettingsPermission() {
        if (Build.VERSION.SDK_INT >= 23) {
            launchSafe(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${activity.packageName}")),
                Intent(Settings.ACTION_DISPLAY_SETTINGS)
            )
        } else {
            launchSafe(Intent(Settings.ACTION_DISPLAY_SETTINGS))
        }
    }

    private fun launchSafe(vararg intents: Intent) {
        for (i in intents) {
            try {
                activity.startActivity(i)
                return
            } catch (_: Throwable) {
            }
        }
    }

    /** Capture the current value so Back can cancel an OK-entered fine-adjust session. */
    private fun beginAdjust(idx: Int) {
        if (idx == ControlCenterGridPolicy.BRIGHTNESS) {
            if (!canWriteSettings()) {
                openWriteSettingsPermission()
                return
            }
            adjustingSlot = ControlCenterGridPolicy.BRIGHTNESS
            adjustBackupValue = runCatching {
                Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            }.getOrDefault(128)
        } else {
            adjustingSlot = ControlCenterGridPolicy.VOLUME
            adjustBackupValue = audioManager()?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        }
        refreshAll()
    }

    private fun finishAdjust() {
        adjustingSlot = -1
        refreshAll()
    }

    private fun stepAdjust(dir: Int) {
        if (adjustingSlot == ControlCenterGridPolicy.BRIGHTNESS) {
            runCatching {
                Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                val cur = Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS,
                    ControlCenterGridPolicy.nextBrightness(cur, dir))
            }
        } else if (adjustingSlot == ControlCenterGridPolicy.VOLUME) {
            runCatching {
                val am = audioManager() ?: return@runCatching
                val maxV = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC,
                    ControlCenterGridPolicy.nextVolume(cur, dir, maxV), AudioManager.FLAG_SHOW_UI)
            }
        }
        refreshAll()
    }

    private fun cancelAdjust() {
        if (adjustingSlot == ControlCenterGridPolicy.BRIGHTNESS) {
            runCatching {
                Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, adjustBackupValue)
            }
        } else if (adjustingSlot == ControlCenterGridPolicy.VOLUME) {
            runCatching { audioManager()?.setStreamVolume(AudioManager.STREAM_MUSIC, adjustBackupValue, 0) }
        }
        adjustingSlot = -1
        refreshAll()
    }

    /** Direct (non-modal) adjustment from the browsing state, matching the old inline L/R step. */
    private fun directAdjust(idx: Int, dir: Int) {
        if (closing) return
        selectedIndex = idx
        if (idx == ControlCenterGridPolicy.BRIGHTNESS) {
            if (!canWriteSettings()) {
                openWriteSettingsPermission()
                return
            }
            adjustingSlot = ControlCenterGridPolicy.BRIGHTNESS
            adjustBackupValue = runCatching {
                Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            }.getOrDefault(128)
            stepAdjust(dir)
            adjustingSlot = -1
        } else if (idx == ControlCenterGridPolicy.VOLUME) {
            adjustingSlot = ControlCenterGridPolicy.VOLUME
            adjustBackupValue = audioManager()?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
            stepAdjust(dir)
            adjustingSlot = -1
        }
        refreshAll()
    }

    private fun selectItem(index: Int) {
        selectedIndex = index.coerceIn(0, ControlCenterGridPolicy.ITEM_COUNT - 1)
        refreshAll()
    }

    /**
     * Left/Right: swap columns in the toggle grid, adjust sliders, or open a link row.
     * Holding Left/Right keeps stepping a slider, but never re-triggers a column swap or a
     * settings launch on auto-repeat.
     */
    private fun horizontalStep(dir: Int, repeatCount: Int) {
        val index = selectedIndex
        when {
            ControlCenterGridPolicy.isGrid(index) -> if (repeatCount == 0) {
                selectItem(ControlCenterGridPolicy.rowMate(index))
            }
            ControlCenterGridPolicy.isSlider(index) -> directAdjust(index, dir)
            else -> if (repeatCount == 0) openSystemSettingsFor(index)
        }
    }

    /** Top of [view] relative to the scroll content (rows live in nested section containers). */
    private fun topInContent(view: View): Int {
        var total = 0
        var v: View? = view
        while (v != null && v !== content) {
            total += v.top
            v = v.parent as? View
        }
        return total
    }

    private fun scrollToSelected() {
        val row = itemRoots.getOrNull(selectedIndex) ?: return
        scroll.post {
            if (row.parent == null) return@post
            val vh = scroll.height
            if (vh <= 0) return@post
            val top = topInContent(row)
            val bottom = top + row.height
            var target = scroll.scrollY
            if (top < target + dp(4)) target = top - dp(4)
            else if (bottom > target + vh - dp(8)) target = bottom - vh + dp(8)
            target = target.coerceAtLeast(0)
            if (target == scroll.scrollY) return@post
            val smooth = focusConfig.animVerticalScroll && !focusConfig.lowPerfMode &&
                !prefs.getBoolean("motion.allOff", false)
            if (smooth) scroll.smoothScrollTo(0, target) else scroll.scrollTo(0, target)
        }
    }

    private fun refreshAll() {
        val states = readStates()
        for (i in 0 until ControlCenterGridPolicy.ITEM_COUNT) {
            val st = states.getOrNull(i) ?: continue
            val focused = i == selectedIndex
            val active = st.active || adjustingSlot == i
            val title = itemTitles[i] ?: continue
            val value = itemValues[i] ?: continue
            val icon = itemIcons[i]
            val root = itemRoots[i]

            title.text = st.label
            value.text = st.stateText

            // Pure-white flat list: no tonal blocks, cards, or dividers. Focus is a slim
            // left accent bar + accent state/icon; the row surface always stays the page colour.
            root?.background = null
            itemFocusBars[i]?.visibility = if (focused) View.VISIBLE else View.INVISIBLE
            title.setTextColor(if (st.unavailable) secondary else inkColor)
            value.setTextColor(when {
                st.unavailable -> secondary
                focused || active -> accentColor
                else -> secondary
            })
            icon?.setColorFilter(when {
                st.unavailable -> secondary
                focused || active -> accentColor
                else -> secondary
            })
            if (ControlCenterGridPolicy.isSlider(i)) {
                val slot = i - ControlCenterGridPolicy.BRIGHTNESS
                sliderBars[slot]?.let { bar ->
                    bar.trackColor = when {
                        followBackdrop -> androidx.core.graphics.ColorUtils.setAlphaComponent(inkColor, 64)
                        dark -> 0xFF3A3D42.toInt()
                        else -> 0xFFDADCE0.toInt()
                    }
                    bar.fillColor = accentColor
                    bar.fraction = percentFraction(value.text.toString())
                }
                sliderHints[slot]?.visibility = if (adjustingSlot == i) View.VISIBLE else View.GONE
                sliderHints[slot]?.setTextColor(if (focused) accentColor else secondary)
            }
        }
        scrollToSelected()
    }

    private fun percentFraction(text: String): Float =
        (text.trim().removeSuffix("%").toFloatOrNull() ?: 0f) / 100f

    /** Close via Back / softkey / Global Hang-up without touching any persistent panel state. */
    private fun requestClose() {
        if (closing) return
        closing = true
        if (dialog.isShowing) dialog.dismiss()
    }

    private fun focusBar(): View = View(activity).apply {
        setBackgroundColor(accentColor)
        visibility = View.INVISIBLE
    }

    private fun gridCell(index: Int, state: ItemState): View {
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            minimumHeight = dp(48)
            setPadding(dp(8), dp(10), dp(16), dp(10))
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                selectedIndex = index
                activateItem(index)
            }
        }
        val icon = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(iconRes(ControlCenterGridPolicy.ITEM_KEYS[index]))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val label = TextView(activity).apply {
            text = state.label
            textSize = UiTypography.ROW_SP
            typeface = FontManager.current
            setTextColor(inkColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val stateTv = TextView(activity).apply {
            textSize = UiTypography.VALUE_SP
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            typeface = FontManager.current
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(secondary)
        }
        val focusMark = focusBar()
        cell.addView(focusMark, LinearLayout.LayoutParams(dp(3), dp(20)).apply { marginEnd = dp(7) })
        cell.addView(icon, LinearLayout.LayoutParams(dp(20), dp(20)))
        cell.addView(label, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        cell.addView(stateTv, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        itemRoots[index] = cell
        itemFocusBars[index] = focusMark
        itemIcons[index] = icon
        itemTitles[index] = label
        itemValues[index] = stateTv
        DialogFocus.stripNativeFocus(cell)
        return cell
    }

    private fun sliderRow(index: Int, state: ItemState): View {
        val slot = index - ControlCenterGridPolicy.BRIGHTNESS
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            minimumHeight = dp(44)
            setPadding(dp(8), dp(7), dp(16), dp(5))
            setOnClickListener {
                selectedIndex = index
                activateItem(index)
            }
        }
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(iconRes(ControlCenterGridPolicy.ITEM_KEYS[index]))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val label = TextView(activity).apply {
            text = state.label
            textSize = UiTypography.ROW_SP
            typeface = FontManager.current
            setTextColor(inkColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val value = TextView(activity).apply {
            text = state.stateText
            textSize = UiTypography.ROW_SP
            typeface = FontManager.current
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
            setTextColor(secondary)
        }
        val focusMark = focusBar()
        top.addView(focusMark, LinearLayout.LayoutParams(dp(3), dp(20)).apply { marginEnd = dp(7) })
        top.addView(icon, LinearLayout.LayoutParams(dp(20), dp(20)))
        top.addView(label, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        top.addView(value, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })

        val bar = Md2SlimBar(activity)
        val hint = TextView(activity).apply {
            text = activity.getString(R.string.gui_s_049)
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current
            setTextColor(secondary)
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
        }
        row.addView(top, LinearLayout.LayoutParams(-1, -2))
        row.addView(bar, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(6); marginStart = dp(10) })
        row.addView(hint, LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(10) })

        itemRoots[index] = row
        itemIcons[index] = icon
        itemTitles[index] = label
        itemValues[index] = value
        itemFocusBars[index] = focusMark
        sliderBars[slot] = bar
        sliderHints[slot] = hint
        DialogFocus.stripNativeFocus(row)
        return row
    }

    private fun linkRow(index: Int, state: ItemState): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(8), dp(8), dp(16), dp(8))
            setOnClickListener {
                selectedIndex = index
                activateItem(index)
            }
        }
        val icon = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(iconRes(ControlCenterGridPolicy.ITEM_KEYS[index]))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val label = TextView(activity).apply {
            text = state.label
            textSize = UiTypography.ROW_SP
            typeface = FontManager.current
            setTextColor(inkColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val value = TextView(activity).apply {
            text = state.stateText
            textSize = UiTypography.VALUE_SP
            typeface = FontManager.current
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
            setTextColor(secondary)
        }
        val focusMark = focusBar()
        row.addView(focusMark, LinearLayout.LayoutParams(dp(3), dp(20)).apply { marginEnd = dp(7) })
        row.addView(icon, LinearLayout.LayoutParams(dp(20), dp(20)))
        row.addView(label, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        row.addView(value, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        itemRoots[index] = row
        itemIcons[index] = icon
        itemTitles[index] = label
        itemValues[index] = value
        itemFocusBars[index] = focusMark
        DialogFocus.stripNativeFocus(row)
        return row
    }

    private fun buildContent() {
        val initial = readStates()
        content.removeAllViews()

        // Pure single-column list: each toggle is one full-width row.
        val grid = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for (idx in 0 until ControlCenterGridPolicy.GRID_COUNT / ControlCenterGridPolicy.COLUMNS) {
            grid.addView(gridCell(idx, initial[idx]), LinearLayout.LayoutParams(-1, -2))
        }
        content.addView(grid, LinearLayout.LayoutParams(-1, -2))

        // Full-width sliders.
        val sliders = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for (idx in ControlCenterGridPolicy.BRIGHTNESS..ControlCenterGridPolicy.VOLUME) {
            sliders.addView(sliderRow(idx, initial[idx]), LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = if (idx == ControlCenterGridPolicy.BRIGHTNESS) 0 else dp(4)
            })
        }
        content.addView(sliders, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        // Full-width system settings rows.
        val links = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for (idx in ControlCenterGridPolicy.SOUND_SETTINGS..ControlCenterGridPolicy.NETWORK_SETTINGS) {
            links.addView(linkRow(idx, initial[idx]), LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = if (idx == ControlCenterGridPolicy.SOUND_SETTINGS) 0 else dp(2)
            })
        }
        content.addView(links, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        // No tutorial footer: the pure list fits the viewport and should never "page jump".
    }

    fun show() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val innerBg = if (followBackdrop) android.graphics.Color.TRANSPARENT else surfaceColor
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(innerBg)
        }
        // Single flat 22sp MD2 title on the recalibrated 18dp optical left axis:
        // row outer pad 8dp + focus bar 3dp + gap 7dp = 18dp (reclaiming 14dp on 320dp width).
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.gui_s_047)
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(inkColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(18), dp(10), dp(16), dp(4))
            setBackgroundColor(innerBg)
        })

        content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(innerBg)
            DialogFocus.blockDescendantFocus(this)
        }
        scroll = ControlCenterCueScrollView(activity, inkColor).apply {
            isFillViewport = false
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(innerBg)
            addView(content, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val soft = SoftkeyBarView(activity, prefs).apply {
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.setOnDismissListener { onDismissCallback?.invoke() }
        dialog.returnHomeAction = { requestClose() }
        dialog.configureFullscreenWindow(surfaceColor)
        dialog.bindSoftkeyBar(soft)
        FullscreenDialogChrome.bindSoftkeyTaps(dialog, soft)

        // Custom softkey bars take layout space; the OEM-native bottom bar overlays the content,
        // so only that path needs the extra reserved bottom padding.
        val oemNative = runCatching {
            OemSoftkeyBridge.effectiveEngine(activity, SoftkeyConfig(prefs), dialog.window) == SoftkeyBarEngine.OEM_NATIVE
        }.getOrDefault(false)
        val bottomInset = if (oemNative) {
            runCatching { OemSoftkeyBridge.systemNavBarHeightPx(activity) }.getOrNull()?.takeIf { it > 0 } ?: dp(64)
        } else 0
        content.setPadding(0, dp(4), 0, bottomInset + dp(12))

        buildContent()
        dialog.syncSoftkeys(SoftkeyScene.CONTROL_CENTER, SoftkeyBarView.defaultLabels(activity, SoftkeyScene.CONTROL_CENTER))
        refreshAll()
        PanelMotion.apply(dialog, prefs)
        dialog.show()
    }
}

/**
 * ScrollView with a thin, always-visible scroll-position cue (2dp rail + 4dp thumb) so the
 * 320dp Control Centre makes it obvious when "媒體音量" / more rows continue below the fold.
 * The Android scrollbar is disabled in the caller; this custom cue is drawn after content,
 * follows the same ink polarity as the rows and never consumes layout width.
 */
private class ControlCenterCueScrollView(
    context: Context,
    private val ink: Int
) : ScrollView(context) {
    private val density = resources.displayMetrics.density
    private fun dp(n: Int): Float = n * density
    private val railPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trackRect = RectF()
    private val thumbRect = RectF()

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        drawScrollCue(canvas)
    }

    private fun drawScrollCue(canvas: Canvas) {
        val child = getChildAt(0) ?: return
        val viewport = height
        val content = child.height
        val maxScroll = (content - viewport).coerceAtLeast(0)
        if (maxScroll <= 0 || content <= 0) return
        val progress = (scrollY.toFloat() / maxScroll).coerceIn(0f, 1f)
        val thumbFraction = (viewport.toFloat() / content).coerceIn(0.18f, 1f)
        val rail = 2f * density
        val thumb = 4f * density
        val top = dp(10)
        val bottom = (viewport - dp(10)).coerceAtLeast(top + thumb)
        val trackH = (bottom - top).coerceAtLeast(1f)
        val thumbH = (trackH * thumbFraction).coerceAtLeast(dp(22)).coerceAtMost(trackH)
        val thumbTop = top + (trackH - thumbH) * progress
        val cx = width - 3.5f * density
        trackRect.set(cx - rail * 0.5f, top, cx + rail * 0.5f, bottom)
        thumbRect.set(cx - thumb * 0.5f, thumbTop, cx + thumb * 0.5f, thumbTop + thumbH)
        railPaint.color = ColorUtils.setAlphaComponent(ink, 46)
        canvas.drawRoundRect(trackRect, rail, rail, railPaint)
        thumbPaint.color = ColorUtils.setAlphaComponent(ink, 170)
        canvas.drawRoundRect(thumbRect, thumb, thumb, thumbPaint)
    }
}
