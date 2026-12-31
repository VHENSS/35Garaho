package zes.grh.garaho

import zes.grh.R

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import kotlin.math.roundToInt

/**
 * Unified Full-Screen Keypad Permissions & System Diagnostics Screen (Restrained MD2).
 *
 * Single consolidated screen replacing the duplicate "System Diagnostics" and
 * "Permissions & Authorization Diagnostics Center" entries. Clean flat surface (or unified
 * Follow-Home backdrop), 22sp neutral ink title on the 16dp keyline, divider-free section headers,
 * tabular status readouts, zero card boxes/pills, and touch-wired [SoftkeyBarView].
 */
internal class GarahoPermissionsScreen(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    private val widgetSummaryProvider: () -> String
) {
    private data class PermRow(
        val group: String,
        val title: String,
        val status: String,
        val granted: Boolean,
        val purpose: String,
        val action: () -> Unit
    )

    private val d = activity.resources.displayMetrics.density
    private val prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
    private fun dp(n: Int) = (n * d).roundToInt()

    private val sysNight: Boolean = (activity.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val tokens = InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val pageSurface: Int = tokens.surface
    private val pageInk: Int = tokens.ink
    private val secondaryInk: Int = tokens.secondaryInk
    private val pageAccent: Int = tokens.accent
    private val warnColor: Int = DialogFocus.ensureContrast(0xFFD97706.toInt(), pageSurface, 3.5)

    private var rows: List<PermRow> = emptyList()
    private var selIdx = 0

    private lateinit var listBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var softkeyBar: SoftkeyBarView
    private val rowViews = ArrayList<LinearLayout>()
    private val titleViews = ArrayList<TextView>()

    private fun isDefaultHome(): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val res = activity.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return res?.activityInfo?.packageName == activity.packageName
    }

    private fun isMediaListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(activity.contentResolver, "enabled_notification_listeners").orEmpty()
        return flat.contains(activity.packageName)
    }

    private fun hasPerm(p: String): Boolean =
        ContextCompat.checkSelfPermission(activity, p) == PackageManager.PERMISSION_GRANTED

    private fun openAppInfo() {
        runCatching {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")))
        }
    }

    private fun buildRows(): List<PermRow> {
        val gHome = activity.getString(R.string.gui_s_140)
        val gRun = activity.getString(R.string.gui_s_141)
        val gSpec = activity.getString(R.string.gui_s_142)
        val gNorm = activity.getString(R.string.gui_s_143)

        val isHome = isDefaultHome()
        val calOk = hasPerm(Manifest.permission.READ_CALENDAR)
        val locOk = hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)
        val btOk = if (Build.VERSION.SDK_INT >= 31) hasPerm(Manifest.permission.BLUETOOTH_CONNECT) else true
        val wsOk = if (Build.VERSION.SDK_INT >= 23) Settings.System.canWrite(activity) else true
        val dndOk = if (Build.VERSION.SDK_INT >= 23) {
            (activity.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.isNotificationPolicyAccessGranted == true
        } else true
        val mediaOk = isMediaListenerEnabled()

        val okTxt = activity.getString(R.string.gui_s_152)
        val noTxt = activity.getString(R.string.gui_s_159)
        val autoTxt = activity.getString(R.string.gui_s_146)

        return listOf(
            PermRow(gHome, activity.getString(R.string.gui_s_150),
                if (isHome) activity.getString(R.string.gui_s_149) else activity.getString(R.string.gui_s_158), isHome,
                activity.getString(R.string.gui_s_153)) {
                runCatching { activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }.onFailure { openAppInfo() }
            },
            PermRow(gHome, activity.getString(R.string.gui_s_144),
                widgetSummaryProvider(), true,
                activity.getString(R.string.gui_d_device_api_info, Build.VERSION.SDK_INT, Build.MANUFACTURER, Build.MODEL)) {
                openAppInfo()
            },
            PermRow(gRun, activity.getString(R.string.gui_s_167),
                if (calOk) okTxt else noTxt, calOk,
                activity.getString(R.string.gui_s_166)) {
                ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.READ_CALENDAR), 9101)
            },
            PermRow(gRun, activity.getString(R.string.gui_s_148),
                if (locOk) okTxt else noTxt, locOk,
                activity.getString(R.string.gui_s_164)) {
                ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 9102)
            },
            PermRow(gRun, activity.getString(R.string.gui_s_147),
                if (btOk) okTxt else noTxt, btOk,
                activity.getString(R.string.gui_s_163)) {
                if (Build.VERSION.SDK_INT >= 31) {
                    ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 9103)
                } else openAppInfo()
            },
            PermRow(gSpec, activity.getString(R.string.gui_s_157),
                if (wsOk) okTxt else noTxt, wsOk,
                activity.getString(R.string.gui_s_162)) {
                if (Build.VERSION.SDK_INT >= 23) {
                    runCatching { activity.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${activity.packageName}"))) }
                } else openAppInfo()
            },
            PermRow(gSpec, activity.getString(R.string.gui_s_151),
                if (dndOk) okTxt else noTxt, dndOk,
                activity.getString(R.string.gui_s_161)) {
                if (Build.VERSION.SDK_INT >= 23) {
                    runCatching { activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                } else openAppInfo()
            },
            PermRow(gSpec, activity.getString(R.string.gui_s_156),
                if (mediaOk) okTxt else noTxt, mediaOk,
                activity.getString(R.string.gui_s_165)) {
                runCatching { activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }.onFailure { openAppInfo() }
            },
            PermRow(gNorm, activity.getString(R.string.gui_s_154),
                autoTxt, true,
                activity.getString(R.string.gui_s_168)) { openAppInfo() },
            PermRow(gNorm, activity.getString(R.string.gui_s_145),
                autoTxt, true,
                activity.getString(R.string.gui_s_169)) { openAppInfo() }
        )
    }

    private val dialog: KeypadDialog = KeypadDialog(activity, keyConfig, prefs).apply {
        onFocusGained = { rebuild() }
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                when (key) {
                    GarahoKey.DPAD_UP -> {
                        if (rows.isNotEmpty()) { selIdx = (selIdx - 1 + rows.size) % rows.size; updateHighlight() }
                        return true
                    }
                    GarahoKey.DPAD_DOWN -> {
                        if (rows.isNotEmpty()) { selIdx = (selIdx + 1) % rows.size; updateHighlight() }
                        return true
                    }
                    else -> return false
                }
            }
            override fun onShortPress(key: GarahoKey): Boolean {
                when (key) {
                    GarahoKey.OK -> { rows.getOrNull(selIdx)?.action?.invoke(); return true }
                    GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_LEFT_TOP -> { rebuild(); return true }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> { dismiss(); return true }
                    else -> return false
                }
            }
        }
    }

    private fun rebuild() {
        rows = buildRows()
        selIdx = selIdx.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
        listBox.removeAllViews()
        rowViews.clear()
        titleViews.clear()
        var lastGroup = ""
        for (i in rows.indices) {
            val r = rows[i]
            if (r.group != lastGroup) {
                val firstGroup = lastGroup.isEmpty()
                lastGroup = r.group
                listBox.addView(TextView(activity).apply {
                    text = r.group
                    textSize = UiTypography.SECTION_SP
                    letterSpacing = UiTypography.SECTION_TRACKING
                    setTextColor(pageAccent)
                    typeface = UiTypography.headingFace()
                    setPadding(dp(16), if (firstGroup) dp(6) else dp(18), dp(16), dp(4))
                })
            }
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(10), dp(16), dp(10))
                setOnClickListener { selIdx = i; updateHighlight(); r.action() }
                DialogFocus.stripNativeFocus(this)
                if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            }
            val top = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titleTv = TextView(activity).apply {
                text = r.title
                textSize = UiTypography.ROW_SP
                setTextColor(pageInk)
                typeface = FontManager.current
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            top.addView(titleTv, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
            top.addView(TextView(activity).apply {
                text = r.status
                textSize = UiTypography.VALUE_SP
                fontFeatureSettings = UiTypography.TABULAR_FEATURES
                // Granted is the normal state (neutral ink); reserve warnColor for missing grants.
                setTextColor(if (r.granted) secondaryInk else warnColor)
                typeface = FontManager.current
                maxLines = 1
            })
            row.addView(top, LinearLayout.LayoutParams(-1, -2))
            row.addView(TextView(activity).apply {
                text = r.purpose
                textSize = UiTypography.CAPTION_SP
                setTextColor(secondaryInk)
                typeface = FontManager.current
                setPadding(0, dp(3), 0, 0)
                setLineSpacing(0f, 1.12f)
            }, LinearLayout.LayoutParams(-1, -2))
            rowViews.add(row)
            titleViews.add(titleTv)
            listBox.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        updateHighlight()
    }

    private fun updateHighlight() {
        for (i in rowViews.indices) {
            val focused = i == selIdx
            Md2RowFocus.apply(rowViews[i], focused, pageSurface, pageAccent, d)
            titleViews.getOrNull(i)?.typeface = if (focused) {
                Typeface.create(FontManager.current ?: Typeface.DEFAULT, Typeface.BOLD)
            } else FontManager.current
        }
        rowViews.getOrNull(selIdx)?.let { v ->
            scroll.post {
                if (v.top < scroll.scrollY) scroll.smoothScrollTo(0, v.top)
                else if (v.bottom > scroll.scrollY + scroll.height) {
                    scroll.smoothScrollTo(0, (v.bottom - scroll.height).coerceAtLeast(0))
                }
            }
        }
    }

    fun show() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (tokens.followHome) Color.TRANSPARENT else pageSurface)
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(FullscreenDialogChrome.title(activity, activity.getString(R.string.gui_s_160), pageInk, ::dp),
            LinearLayout.LayoutParams(-1, -2))
        listBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(12))
            DialogFocus.blockDescendantFocus(this)
        }
        scroll = ScrollView(activity).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(listBox, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        softkeyBar = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = tokens.followHome
            applyTheme(pageSurface, pageInk, pageAccent)
        }
        root.addView(softkeyBar, LinearLayout.LayoutParams(-1, -2))
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(pageSurface)
        dialog.bindSoftkeyBar(softkeyBar)
        FullscreenDialogChrome.bindSoftkeyTaps(dialog, softkeyBar)
        dialog.syncSoftkeys(SoftkeyScene.SETTINGS, SoftkeyLabels(
            leftBottom = activity.getString(R.string.gui_s_066),
            center = activity.getString(R.string.gui_s_023),
            rightBottom = activity.getString(R.string.gui_s_004)
        ))
        rebuild()
        PanelMotion.applyInstant(dialog)
        dialog.show()
    }
}
