package zes.grh.garaho

import zes.grh.R

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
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
import zes.grh.ui.launcher.App
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Full-screen keypad-operated Hidden Apps Manager (Restrained MD2).
 *
 * Visual & Functional Guarantees:
 *  - Neutral ink 22sp page title at 16dp optical keyline (never accent-blue title).
 *  - Crisp custom-drawn [Md2CheckboxView] (`18dp`, `2dp` radius, zero ASCII `[●]`/`[ ]`).
 *  - Restrained MD2 row focus (`8%` tinted inset + `2.5dp` left `UiAccent` bar, zero pill/stroke).
 *  - Clean touch-wired [SoftkeyBarView] with concise non-colliding `320dp` labels.
 *  - Atomic persistence via [onCommit] -> [zes.grh.ui.launcher.Desktop.setHiddenApps] ->
 *    [zes.grh.ui.launcher.HiddenAppsStore] (Single Source of Truth shared with App Drawer).
 */
class HiddenAppsDialog(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val allApps: List<App>,
    private val hiddenIds: MutableSet<String>,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    private val onCommit: (Set<String>) -> Unit
) {
    private val prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
    private val d = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).roundToInt()

    private val sysNight: Boolean = (activity.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val tokens = InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val pageSurface: Int = tokens.surface
    private val pageInk: Int = tokens.ink
    private val secondaryInk: Int = tokens.secondaryInk
    private val pageAccent: Int = tokens.accent

    private val sorted = allApps.sortedWith(compareByDescending<App> { it.id in hiddenIds }.thenBy { it.key })
    private val working = HashSet(hiddenIds)
    private val rowViews = mutableListOf<LinearLayout>()
    private val labelViews = mutableListOf<TextView>()
    private val statusViews = mutableListOf<TextView>()
    private val checkboxViews = mutableListOf<Md2CheckboxView>()
    private val iconViews = mutableListOf<ImageView>()
    private var selected = 0
    private var committed = false
    private lateinit var scroll: ScrollView
    private lateinit var countTv: TextView
    private val iconExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "garaho-hidden-icons").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    private val dialog = KeypadDialog(activity, keyConfig, prefs).apply {
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                when (key) {
                    GarahoKey.DPAD_UP -> { move(-1); return true }
                    GarahoKey.DPAD_DOWN -> { move(1); return true }
                    GarahoKey.DPAD_LEFT -> { move(-6); return true }
                    GarahoKey.DPAD_RIGHT -> { move(6); return true }
                    else -> return false
                }
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                when (key) {
                    GarahoKey.OK -> { toggleCurrent(); return true }
                    GarahoKey.SOFT_LEFT_TOP -> {
                        dismiss()
                        return true
                    }
                    GarahoKey.SOFT_LEFT_BOTTOM -> {
                        working.clear()
                        refreshRows()
                        return true
                    }
                    GarahoKey.SOFT_RIGHT_TOP, GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                        commitAndDismiss()
                        return true
                    }
                    else -> return false
                }
            }
        }
        setOnDismissListener {
            iconExecutor.shutdownNow()
        }
    }

    private fun commitAndDismiss() {
        if (committed) return
        committed = true
        val snapshot = HashSet(working)
        hiddenIds.clear()
        hiddenIds.addAll(snapshot)
        onCommit(snapshot)
        if (dialog.isShowing) dialog.dismiss()
    }

    private fun move(delta: Int) {
        if (sorted.isEmpty()) return
        selected = (selected + delta).coerceIn(0, sorted.lastIndex)
        refreshRows()
    }

    private fun toggleCurrent() {
        val app = sorted.getOrNull(selected) ?: return
        if (!working.add(app.id)) working.remove(app.id)
        refreshRows()
    }

    private fun refreshRows() {
        countTv.text = activity.getString(R.string.gui_d_hidden_count, working.size)
        for (i in rowViews.indices) {
            val app = sorted[i]
            val isHidden = app.id in working
            val isSel = i == selected
            val row = rowViews[i]
            Md2RowFocus.apply(row, isSel, pageSurface, pageAccent, d)
            labelViews[i].setTextColor(pageInk)
            labelViews[i].typeface = if (isSel) Typeface.create(FontManager.current ?: Typeface.DEFAULT, Typeface.BOLD)
            else FontManager.current
            val st = statusViews[i]
            if (isHidden) {
                st.visibility = View.VISIBLE
                st.text = activity.getString(R.string.gui_s_324).trim().removePrefix("（").removeSuffix("）").removePrefix("(").removeSuffix(")")
                // Keep the hidden-state label neutral since the checkbox already indicates state.
                st.setTextColor(secondaryInk)
            } else {
                st.visibility = View.GONE
            }
            checkboxViews[i].checked = isHidden
        }
        val cur = rowViews.getOrNull(selected) ?: return
        scroll.post {
            val top = cur.top
            val bot = cur.bottom
            if (top < scroll.scrollY) scroll.smoothScrollTo(0, top)
            else if (bot > scroll.scrollY + scroll.height) scroll.smoothScrollTo(0, (bot - scroll.height).coerceAtLeast(0))
        }
    }

    private fun loadIconsAsync() {
        val pm = activity.packageManager
        val apps = sorted
        iconExecutor.execute {
            for (i in apps.indices) {
                if (Thread.currentThread().isInterrupted) return@execute
                val drawable: Drawable? = runCatching { pm.getActivityIcon(apps[i].component) }.getOrNull()
                if (drawable != null) {
                    mainHandler.post {
                        if (dialog.isShowing) {
                            iconViews.getOrNull(i)?.setImageDrawable(drawable)
                        }
                    }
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

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(8))
        }
        header.addView(TextView(activity).apply {
            text = activity.getString(R.string.gui_s_325)
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(pageInk)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        countTv = TextView(activity).apply {
            textSize = UiTypography.VALUE_SP
            typeface = FontManager.current
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(secondaryInk)
            setPadding(0, dp(3), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(countTv)
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(12))
            DialogFocus.blockDescendantFocus(this)
        }
        rowViews.clear()
        labelViews.clear()
        statusViews.clear()
        checkboxViews.clear()
        iconViews.clear()

        for (i in sorted.indices) {
            val app = sorted[i]
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(50)
                setPadding(dp(16), dp(9), dp(16), dp(9))
                setOnClickListener {
                    selected = i
                    toggleCurrent()
                }
                DialogFocus.stripNativeFocus(this)
                if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            }

            val iconView = ImageView(activity).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                DialogFocus.stripNativeFocus(this)
            }
            val label = TextView(activity).apply {
                text = app.name
                textSize = UiTypography.ROW_SP
                typeface = FontManager.current
                setTextColor(pageInk)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                DialogFocus.stripNativeFocus(this)
            }
            val status = TextView(activity).apply {
                textSize = UiTypography.CAPTION_SP
                typeface = FontManager.current
                setTextColor(pageAccent)
                maxLines = 1
                visibility = View.GONE
                setPadding(dp(8), 0, dp(8), 0)
                DialogFocus.stripNativeFocus(this)
            }
            val checkbox = Md2CheckboxView(activity).apply {
                applyColors(pageAccent, pageInk)
                checked = app.id in working
            }

            row.addView(iconView, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) })
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(status, LinearLayout.LayoutParams(-2, -2))
            row.addView(checkbox, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(4) })

            rowViews.add(row)
            labelViews.add(label)
            statusViews.add(status)
            checkboxViews.add(checkbox)
            iconViews.add(iconView)
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
        }

        scroll = ScrollView(activity).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(list, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val soft = SoftkeyBarView(activity, prefs).apply {
            applyTheme(pageSurface, pageInk, pageAccent)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(pageSurface)
        dialog.bindSoftkeyBar(soft)
        FullscreenDialogChrome.bindSoftkeyTaps(dialog, soft)
        dialog.syncSoftkeys(
            SoftkeyScene.MENU,
            SoftkeyLabels(
                leftTop = activity.getString(R.string.gui_s_006),
                leftBottom = activity.getString(R.string.gui_s_327),
                center = activity.getString(R.string.gui_s_326),
                rightTop = activity.getString(R.string.gui_s_032),
                rightBottom = activity.getString(R.string.gui_s_004)
            )
        )
        refreshRows()
        PanelMotion.applyInstant(dialog)
        dialog.show()
        loadIconsAsync()
    }
}
