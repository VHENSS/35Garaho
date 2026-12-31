package zes.grh.widget.controls

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.*
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.*
import zes.grh.R
import zes.grh.core.Localization
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.garaho.UiTypography
import zes.grh.core.theme.ThemePolarity
import zes.grh.garaho.FactoryDefaults
import zes.grh.garaho.Md2ConfirmPage
import zes.grh.ui.launcher.Home
import zes.grh.ui.settings.DialogCorners
import zes.grh.ui.settings.Reset
import zes.grh.ui.settings.SettingsHistory
import zes.grh.widget.WidgetFonts
import zes.grh.widget.WidgetParts
import zes.grh.widget.clock.ClockDialogStyle
import zes.grh.widget.clock.ClockListDialog
import kotlin.math.*

class Controls(
    val activity: Activity, val prefs: SharedPreferences, val invalidate: () -> Unit
) {
    private val audio = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val stream = AudioManager.STREAM_MUSIC
    private val resolver = activity.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val playback = Playback(activity, audio, scope, invalidate)
    internal val playbackRef: Playback get() = playback
    private val glyphs = intArrayOf(R.drawable.ic_brightness_down, R.drawable.ic_brightness_up,
        R.drawable.ic_volume_down, R.drawable.ic_volume_up, R.drawable.ic_volume_mute, R.drawable.ic_music)
        .map { requireNotNull(activity.getDrawable(it)).mutate() }.toTypedArray()
    private val lastColors = IntArray(glyphs.size)
    private val coverRect = RectF()
    private val transform = Matrix()
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textLocale = Localization.textLocale(activity) }
    private var muted = false
    private var running = false
    private var radius = 0f
    private var buttonMask = ControlsLayout.ALL
    private var activeButtons = ControlsLayout.ordered(ControlsLayout.ALL)
    private var controlsLayout = ControlsLayout.ROW
    private var settingsEditor: SettingsEditor? = null
    private var tileW = 0f
    private var tileH = 0f

    private companion object {
        /** Index of the music-note placeholder glyph in [glyphs]. */
        const val MUSIC_GLYPH = 5

        /** Default album-cover rounding (percent of the cover side); square by default. */
        const val DEFAULT_COVER_RADIUS = FactoryDefaults.MUSIC_COVER_RADIUS_PCT
    }

    private fun radius() {
        radius = prefs.getInt("controls.coverRadius", DEFAULT_COVER_RADIUS).coerceIn(0, 50) / 100f
    }

    /** Visible functions and arrangement of the 4×2 brightness & volume widget. */
    private fun readControls() {
        buttonMask = ControlsLayout.mask(prefs.getString(CONTROLS_BUTTONS_KEY, null))
        activeButtons = ControlsLayout.ordered(buttonMask)
        controlsLayout = ControlsLayout.layoutOf(prefs.getInt(CONTROLS_LAYOUT_KEY, ControlsLayout.ROW))
    }
    init { readControls(); radius() }

    private val prefChanges = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "controls.coverRadius" ||
            key == CONTROLS_BUTTONS_KEY || key == CONTROLS_LAYOUT_KEY ||
            key == null || key.startsWith("widgets.part.music.") || key.startsWith("widgets.part.controls.")) {
            radius()
            readControls()
            invalidate()
        }
    }

    private fun readVolume() {
        val value = runCatching {
            audio.getStreamVolume(stream) == 0 || (Build.VERSION.SDK_INT >= 23 && audio.isStreamMute(stream))
        }.getOrDefault(false)
        if (muted != value) {
            muted = value
            invalidate()
        }
    }
    private val outputChanges = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { if (running) readVolume() }
    }

    fun start() {
        if (running) return
        running = true
        radius()
        readControls()
        readVolume()
        prefs.registerOnSharedPreferenceChangeListener(prefChanges)
        runCatching { resolver.registerContentObserver(Settings.System.CONTENT_URI, true, outputChanges) }
        playback.start()
    }

    fun stop() {
        if (!running) return
        running = false
        prefs.unregisterOnSharedPreferenceChangeListener(prefChanges)
        runCatching { resolver.unregisterContentObserver(outputChanges) }
        playback.stop()
        brush.shader = null
    }

    fun destroy() {
        stop()
        settingsEditor?.close()
        settingsEditor = null
        scope.cancel()
    }

    private fun symbol(c: Canvas, index: Int, x: Float, y: Float, side: Float, color: Int) {
        val d = glyphs[index]
        if (lastColors[index] != color) {
            lastColors[index] = color
            d.setTint(color)
        }
        val l = (x - side * .5f).roundToInt()
        val t = (y - side * .5f).roundToInt()
        val s = side.roundToInt().coerceAtLeast(1)
        d.setBounds(l,t,l+s,t+s)
        d.draw(c)
    }

    private fun artwork(c: Canvas, cx: Float, cy: Float, side: Float, ink: Int) {
        artwork(c, cx, cy, side, ink, tileW, tileH)
    }

    private fun artwork(c: Canvas, cx: Float, cy: Float, side: Float, ink: Int, frameW: Float, frameH: Float) {
        val ax = alignedX("music", "cover", cx, side, frameW)
        if (!WidgetParts.begin(c, prefs, "music", "cover", ax, cy, frameW, frameH)) return
        val left = ax - side * .5f
        val top = cy - side * .5f
        coverRect.set(left,top,left+side,top+side)
        val image = playback.cover
        val shader = playback.texture
        val curve = radius * side
        if (image == null || shader == null) {
            brush.color = ColorUtils.setAlphaComponent(ink, 16)
            c.drawRoundRect(coverRect, curve, curve, brush)
            symbol(c, MUSIC_GLYPH, ax, cy, side * .49f, ColorUtils.setAlphaComponent(ink, 164))
        } else {
            val scale = side / min(image.width, image.height)
            transform.setScale(scale,scale)
            transform.postTranslate(ax-image.width*scale/2, cy-image.height*scale/2)
            shader.setLocalMatrix(transform)
            brush.color = Color.WHITE
            brush.shader = shader
            c.drawRoundRect(coverRect,curve,curve,brush)
            brush.shader = null
        }
        c.restore()
    }

    /**
     * Draws one single-line music label, ellipsizing (never shrinking or wrapping) to the
     * available width and centring it vertically on [centerY].
     */
    private fun musicLine(c: Canvas, text: String, left: Float, right: Float, centerY: Float, size: Float,
                          align: Paint.Align, face: Typeface, color: Int) {
        val width = right - left
        if (text.isEmpty() || width <= 0f || size <= 0f) return
        labelPaint.typeface = face
        labelPaint.textSize = size
        labelPaint.color = color
        labelPaint.textAlign = align
        val shown = if (labelPaint.measureText(text) <= width) text
            else TextUtils.ellipsize(text, labelPaint, width, TextUtils.TruncateAt.END).toString()
        val baseline = centerY - (labelPaint.ascent() + labelPaint.descent()) * .5f
        val x = when (align) {
            Paint.Align.LEFT -> left
            Paint.Align.RIGHT -> right
            else -> (left + right) * .5f
        }
        c.drawText(shown, x, baseline, labelPaint)
    }

    /**
     * The button-free Home music tile: square cover, bold song title and a secondary artist
     * line, every element on a single line with ellipsis. Nothing here is a playback control;
     * a tap anywhere on the tile opens the dedicated Music Control page (see [click]).
     */
    private fun drawMusic(c: Canvas, w: Float, h: Float, ink: Int, font: Typeface) {
        val captionFont = WidgetFonts.resolve(prefs, "music", "caption", font)
        val title = playback.currentTitle.trim()
        val artist = playback.currentArtist.trim()
        val titleText = title.ifEmpty { artist.ifEmpty { activity.getString(R.string.ctrl_idle) } }
        val artistText = if (title.isNotEmpty()) artist else ""
        val hasArtist = artistText.isNotEmpty()
        val captionTextSize = WidgetParts.textSize(prefs, "music", "caption")
        val frame = MusicLayout.frame(w, h, hasArtist, captionTextSize.toFloat())
        artwork(c, frame.coverCx, frame.coverCy, frame.coverSide, ink)
        val mode = WidgetParts.align(prefs, "music", "caption")
        val align = when (mode) {
            1 -> Paint.Align.LEFT
            2 -> Paint.Align.CENTER
            3 -> Paint.Align.RIGHT
            else -> if (frame.titleCentered) Paint.Align.CENTER else Paint.Align.LEFT
        }
        val left = if (mode == 0) frame.textLeft else w * .06f
        val right = if (mode == 0) frame.textRight else w * .94f
        val anchorX = (left + right) * .5f
        if (!WidgetParts.begin(c, prefs, "music", "caption", anchorX, frame.blockCenterY, w, h)) return
        musicLine(c, titleText, left, right, frame.titleCenterY, frame.titleSize, align,
            Typeface.create(captionFont, Typeface.BOLD), ink)
        if (hasArtist) {
            musicLine(c, artistText, left, right, frame.artistCenterY, frame.artistSize, align,
                captionFont, ColorUtils.setAlphaComponent(ink, 178))
        }
        c.restore()
    }

    private fun alignedX(widget: String, part: String, x: Float, side: Float, w: Float): Float =
        when (WidgetParts.align(prefs, widget, part)) {
            1 -> w * .06f + side * .5f
            2 -> w * .5f
            3 -> w * .94f - side * .5f
            else -> x
        }

    private fun controlPart(id: Int): String = when (id) {
        0 -> "bright_down"
        1 -> "bright_up"
        2 -> "vol_down"
        3 -> "vol_up"
        else -> "mute"
    }

    fun draw(type: String, c: Canvas, w: Float, h: Float, expanded: Boolean, ink: Int, accent: Int, font: Typeface) {
        if (w <= 0 || h <= 0) return
        tileW = w
        tileH = h
        if (type == "controls") {
            val layout = controlsLayout
            val active = activeButtons
            val n = active.size
            val side = ControlsLayout.side(w, h, layout)
            for (p in 0 until n) {
                val id = active[p]
                val cx = ControlsLayout.x(p, n, layout, w)
                val cy = ControlsLayout.y(p, n, layout, h)
                val part = controlPart(id)
                val ax = alignedX("controls", part, cx, side, w)
                if (!WidgetParts.begin(c, prefs, "controls", part, ax, cy, w, h)) continue
                if (id == 4 && muted) {
                    brush.color = ColorUtils.setAlphaComponent(accent, 34)
                    c.drawCircle(ax, cy, side * .76f, brush)
                }
                symbol(c, id, ax, cy, side, if (id == 4 && muted) accent else ink)
                c.restore()
            }
            return
        }
        if (type != "music") return
        drawMusic(c, w, h, ink, font)
    }

    fun click(type: String, x: Float, y: Float, expanded: Boolean) {
        runCatching {
            when (type) {
                "music" -> {
                    // Never a transport key: the Home tap/keypad path opens the dedicated
                    // Music Control page; when hosted elsewhere fall back to the player.
                    val home = activity as? Home
                    if (home != null && !home.isFinishing && !home.isDestroyed) {
                        home.garaho.openMusicControlScreen()
                    } else if (!playback.openPlayer()) settings()
                }
                "controls" -> {
                    val active = activeButtons
                    val pos = ControlsLayout.hit(x, y, active.size, controlsLayout)
                    if (pos >= 0) when (active[pos]) {
                        0 -> adjustBrightness(-16)
                        1 -> adjustBrightness(16)
                        2 -> changeVolume(AudioManager.ADJUST_LOWER)
                        3 -> changeVolume(AudioManager.ADJUST_RAISE)
                        else -> changeVolume(AudioManager.ADJUST_SAME)
                    }
                }
                else -> Unit
            }
        }.onFailure { unavailable() }
    }

    private fun changeVolume(direction: Int) {
        if (audio.isVolumeFixed) {
            Toast.makeText(activity, R.string.ctrl_fixed, Toast.LENGTH_SHORT).show()
            return
        }
        if (direction != AudioManager.ADJUST_SAME) {
            audio.adjustStreamVolume(stream,direction,AudioManager.FLAG_SHOW_UI)
        } else {
            val current = audio.getStreamVolume(stream)
            val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
            val last = prefs.getInt("controls.lastVolume", max/3).coerceIn(1,max)
            if (current > 0) prefs.edit().putInt("controls.lastVolume", current).apply()
            if (Build.VERSION.SDK_INT >= 23) {
                if (audio.isStreamMute(stream) || current == 0) {
                    audio.adjustStreamVolume(stream,AudioManager.ADJUST_UNMUTE,AudioManager.FLAG_SHOW_UI)
                    if (audio.getStreamVolume(stream) == 0) audio.setStreamVolume(stream,last,AudioManager.FLAG_SHOW_UI)
                } else audio.adjustStreamVolume(stream,AudioManager.ADJUST_MUTE,AudioManager.FLAG_SHOW_UI)
            } else audio.setStreamVolume(stream,if (current == 0) last else 0,AudioManager.FLAG_SHOW_UI)
        }
        readVolume()
    }

    private fun canAdjust(): Boolean = if (Build.VERSION.SDK_INT >= 23) Settings.System.canWrite(activity)
        else ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun adjustBrightness(delta: Int) {
        if (!canAdjust()) { settings(); return }
        val automatic = Settings.System.getInt(resolver,Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        fun applyLevel() {
            runCatching {
                val level = Settings.System.getInt(resolver,Settings.System.SCREEN_BRIGHTNESS,128)
                if (automatic) check(Settings.System.putInt(resolver,Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL))
                check(Settings.System.putInt(resolver,Settings.System.SCREEN_BRIGHTNESS,(level+delta).coerceIn(8,255)))
            }.onFailure { unavailable() }
        }
        if (!automatic) { applyLevel(); return }
        // Refined borderless MD2 confirmation page in place of the stock platform dialog:
        // full-screen, keypad + touch, Cancel is the safe default. Only Confirm turns auto
        // brightness off and applies this step; Back / hang-up / Cancel leave it untouched.
        // Md2ConfirmPage is a full-screen Follow-Home KeypadDialog and resolves the shared
        // internal backdrop tokens internally for readable contrast in Follow mode.
        Md2ConfirmPage.show(
            activity = activity,
            prefs = prefs,
            keyConfig = KeyConfig(prefs),
            title = activity.getString(R.string.ctrl_brightness),
            message = activity.getString(R.string.ctrl_auto),
            cancelLabel = activity.getString(R.string.gui_dlg_cancel),
            confirmLabel = activity.getString(R.string.gui_dlg_confirm)
        ) { applyLevel() }
    }

    private fun unavailable() {
        Toast.makeText(activity,R.string.ctrl_denied,Toast.LENGTH_SHORT).show()
    }

    private fun navigate(primary: Intent, fallback: String) {
        runCatching { activity.startActivity(primary) }.recoverCatching {
            activity.startActivity(Intent(fallback))
        }.onFailure { unavailable() }
    }

    fun settings() {
        if (activity.isFinishing || activity.isDestroyed) return
        val home = activity as? Home ?: return
        if (settingsEditor?.isShowing == true) return
        // The widget may not be started yet (its preference listener is inactive), so read the
        // persisted cover radius and button/layout state again immediately before the editor
        // builds its first frame. This is the same re-read the old Panel flow did on open.
        radius()
        readControls()
        val editor = SettingsEditor(home)
        settingsEditor = editor
        editor.show()
    }

    /**
     * Keypad-first full-screen editor for "Music & device controls".
     *
     * The single-column list is fixed by [ControlsSettingsModel]: album-cover corner radius
     * (live sample), media access, brightness access, layout (live), the five button toggles and
     * reset. D-pad Up/Down selects, Left/Right adjusts or cycles, OK opens the keypad pickers /
     * the system permission screens, the top softkeys step values and the bottom softkeys are
     * Cancel / Save. Back and the global hang-up path cancel the draft like the old Panel did.
     *
     * Every former Panel control is still present with the exact same preference keys:
     *  - `controls.coverRadius` 0..50 (default [ControlsSettingsModel.RADIUS_DEFAULT]) with a
     *    live album-cover sample drawn through [artwork];
     *  - media notification-listener access status + its system-settings intent;
     *  - WRITE_SETTINGS / "modify system settings" status + its system-settings intent;
     *  - `controls.controlsLayout` ROW/GRID/COMPACT with a live 4x2 controls sample;
     *  - the five `controls.buttons` toggles, keeping at least one visible and showing the
     *    original "at least one button must stay visible" toast;
     *  - `Reset.Group.MEDIA` reset behind the same confirmation question.
     *
     * Edits are applied immediately (live widget + preview) and are committed with Save. The
     * former draft Panel restored its pre-open snapshot on Back / hang-up / Cancel; that is kept
     * via [openedPrefs] / [restoreDraft]. Touch still works: rows are clickable, the list
     * scrolls and the header Save is tappable.
     */
    private inner class SettingsEditor(private val home: Home) {
        private val d = activity.resources.displayMetrics.density
        private fun dp(n: Int): Int = (n * d).roundToInt()
        private val font: Typeface get() = FontManager.current

        private val systemNight = (activity.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        private val uiTokens = zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(prefs, systemNight)
        private val surface = uiTokens.surface
        private val ink = uiTokens.ink
        private val dark = uiTokens.dark
        private val accent = uiTokens.accent
        private val focusPalette = DialogFocus.palette(surface, accent, ink, dark)
        private val accentText = uiTokens.accent
        private val secondaryText = uiTokens.secondaryInk
        private val dimText = uiTokens.mutedInk
        private val focusCorner = min(DialogCorners.radiusPx(prefs, d), dp(40) * 0.5f)
        // Only the preview canvas keeps a subtle border/fill; the surrounding page is flat.
        private val cardBorder = DialogFocus.blend(surface, ink, if (dark) 0.18f else 0.12f)
        private val style = ClockDialogStyle(activity, prefs, surface, ink, accent, dark)
        private val keyConfig = KeyConfig(prefs)

        private val rowViews = arrayOfNulls<ControlsSettingsRowView>(ControlsSettingsModel.ROW_COUNT)
        private val protectedPrefKeys = setOf(
            SettingsHistory.KEY, "tiles", "tilesAll", "hidden", "removedAll",
            "pendingWidgetId", "pendingBindWidgetId", "pendingBindProvider", "pendingConfigureWidgetId"
        )
        private val openedPrefs = HashMap<String, Any?>()
        private var mainIndex = 0
        private var draftDone = false

        private lateinit var root: LinearLayout
        private lateinit var titleView: TextView
        private lateinit var statusView: TextView
        private lateinit var saveView: TextView
        private lateinit var hintView: TextView
        private lateinit var scrollView: ScrollView
        private lateinit var mainBox: LinearLayout
        private lateinit var previewBoard: PreviewBoard
        private lateinit var previewSummary: TextView
        private lateinit var softBar: SoftkeyBarView

        private val dialog = object : KeypadDialog(activity, keyConfig, prefs) {
            override fun onBackPressed() { cancelAndClose() }
        }

        private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (!dialog.isShowing) return@OnSharedPreferenceChangeListener
            if (key == null || key == "controls.coverRadius" ||
                key == CONTROLS_BUTTONS_KEY || key == CONTROLS_LAYOUT_KEY) refreshUi()
        }

        init {
            dialog.setCanceledOnTouchOutside(false)
            dialog.keyController.listener = object : HardwareKeyController.Listener {
                override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean =
                    handleRepeat(key, repeatCount)

                override fun onShortPress(key: GarahoKey): Boolean = handleShort(key)
            }
            dialog.returnHomeAction = { cancelAndClose() }
            dialog.onFocusGained = { onFocusReturned() }
            dialog.setOnDismissListener { handleDismiss() }
        }

        val isShowing: Boolean get() = dialog.isShowing

        fun show() {
            if (dialog.isShowing) return
            snapshotDraft()
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            buildUi()
            dialog.setContentView(root)
            dialog.configureFullscreenWindow(surface)
            dialog.bindSoftkeyBar(softBar)
            zes.grh.garaho.FullscreenDialogChrome.bindSoftkeyTaps(dialog, softBar)
            prefs.registerOnSharedPreferenceChangeListener(prefListener)
            refreshUi()
            zes.grh.garaho.PanelMotion.applyInstant(dialog)
            home.showDialogKeepingBars(dialog)
            dialog.keyController.barrier()
        }

        fun close() {
            if (dialog.isShowing) dialog.dismiss()
        }

        // ------------------------------------------------------------ draft snapshot

        @Suppress("UNCHECKED_CAST")
        private fun snapshotDraft() {
            openedPrefs.clear()
            for ((key, value) in prefs.all) {
                if (key in protectedPrefKeys) continue
                openedPrefs[key] = if (value is Set<*>) HashSet(value as Set<String>) else value
            }
        }

        /**
         * Mirrors the old Panel.restoreDraft(): remove every non-protected key that did not
         * exist before the editor opened and put the pre-open values back. The live widget
         * fields and Home are refreshed immediately so Cancel/Back/hang-up really rolls back
         * the preview.
         */
        @Suppress("UNCHECKED_CAST")
        private fun restoreDraft() {
            if (draftDone) return
            draftDone = true
            if (activity.isFinishing || activity.isDestroyed) return
            val editor = prefs.edit()
            for (key in prefs.all.keys) {
                if (key !in protectedPrefKeys && key !in openedPrefs) editor.remove(key)
            }
            for ((key, value) in openedPrefs) {
                if (key in protectedPrefKeys) continue
                when (value) {
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Set<*> -> editor.putStringSet(key, value as Set<String>)
                }
            }
            editor.apply()
            radius()
            readControls()
            if (::previewBoard.isInitialized) previewBoard.invalidate()
            invalidate()
            home.refresh()
            home.changed()
        }

        /** Save commits the live edits exactly like the old Panel header Save button. */
        private fun saveAndClose() {
            if (draftDone) return
            draftDone = true
            SettingsHistory.record(home, openedPrefs)
            dialog.dismiss()
        }

        /** Back / Cancel / hang-up: dismiss without committing; [handleDismiss] restores. */
        private fun cancelAndClose() {
            if (dialog.isShowing) dialog.dismiss()
        }

        private fun handleDismiss() {
            runCatching { prefs.unregisterOnSharedPreferenceChangeListener(prefListener) }
            dialog.keyController.barrier()
            if (!draftDone) restoreDraft()
            if (settingsEditor === this) settingsEditor = null
        }

        // ------------------------------------------------------------ view construction

        private fun buildUi() {
            root = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(surface)
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }

            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(6))
            }
            titleView = TextView(activity).apply {
                text = activity.getString(R.string.ctrl_settings)
                textSize = UiTypography.PAGE_TITLE_SP
                setTextColor(ink)
                typeface = UiTypography.headingFace()
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            statusView = TextView(activity).apply {
                textSize = UiTypography.HINT_SP
                typeface = font
                setTextColor(accentText)
                gravity = Gravity.END
                setPadding(dp(8), 0, 0, 0)
            }
            saveView = TextView(activity).apply {
                text = activity.getString(R.string.z_save)
                textSize = UiTypography.VALUE_SP
                setTypeface(font, Typeface.BOLD)
                setTextColor(accentText)
                setPadding(dp(10), dp(2), 0, dp(2))
                setOnClickListener { saveAndClose() }
                DialogFocus.stripNativeFocus(this)
            }
            val titleRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
                addView(statusView, LinearLayout.LayoutParams(-2, -2))
                addView(saveView, LinearLayout.LayoutParams(-2, -2))
            }
            hintView = TextView(activity).apply {
                visibility = View.GONE
            }
            header.addView(titleRow, LinearLayout.LayoutParams(-1, -2))
            root.addView(header, LinearLayout.LayoutParams(-1, -2))

            root.addView(buildPreviewCard(), LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(0, dp(2), 0, dp(6))
            })

            mainBox = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(2), 0, dp(16))
                DialogFocus.blockDescendantFocus(this)
            }
            buildRows()
            scrollView = ScrollView(activity).apply {
                isVerticalScrollBarEnabled = true
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                addView(mainBox, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

            softBar = SoftkeyBarView(activity, prefs).apply { applyTheme(surface, ink, accent) }
            root.addView(softBar, LinearLayout.LayoutParams(-1, -2))
        }

        private fun buildPreviewCard(): View {
            // Flat Settings-style preview section: no rounded card, fill, border or shadow.
            // The live PreviewBoard canvas is kept because it is the only WYSIWYG controls sample.
            val section = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(6), dp(16), dp(8))
                DialogFocus.blockDescendantFocus(this)
            }
            section.addView(TextView(activity).apply {
                text = activity.getString(R.string.garaho_font_editor_section_preview)
                textSize = UiTypography.SECTION_SP
                typeface = UiTypography.headingFace()
                setTextColor(accentText)
                setPadding(0, 0, 0, dp(3))
            }, LinearLayout.LayoutParams(-1, -2))
            previewBoard = PreviewBoard()
            section.addView(previewBoard, LinearLayout.LayoutParams(-1, dp(76)))
            previewSummary = TextView(activity).apply {
                textSize = UiTypography.HINT_SP
                typeface = font
                setTextColor(secondaryText)
                setPadding(0, dp(5), 0, 0)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            section.addView(previewSummary, LinearLayout.LayoutParams(-1, -2))
            return section
        }

        private fun buildRows() {
            addRow(ControlsSettingsModel.ROW_RADIUS)
            addRow(ControlsSettingsModel.ROW_MEDIA)
            addNote(activity.getString(R.string.ctrl_media_info))
            addRow(ControlsSettingsModel.ROW_BRIGHTNESS)
            addNote(activity.getString(R.string.ctrl_brightness_info))
            addSection(activity.getString(R.string.ctrl_level_layout))
            addNote(activity.getString(R.string.ctrl_level_layout_hint))
            addRow(ControlsSettingsModel.ROW_LAYOUT)
            addSection(activity.getString(R.string.ctrl_level_buttons))
            addNote(activity.getString(R.string.ctrl_level_buttons_hint))
            for (i in 0 until ControlsSettingsModel.ROW_BUTTON_COUNT) {
                addRow(ControlsSettingsModel.rowForButton(i))
            }
            addRow(ControlsSettingsModel.ROW_RESET)
        }

        private fun addSection(text: String) {
            mainBox.addView(TextView(activity).apply {
                this.text = text
                textSize = UiTypography.SECTION_SP
                typeface = UiTypography.headingFace()
                letterSpacing = UiTypography.SECTION_TRACKING
                setTextColor(accentText)
                setPadding(dp(16), dp(22), dp(16), dp(4))
            }, LinearLayout.LayoutParams(-1, -2))
        }

        private fun addNote(text: String) {
            mainBox.addView(TextView(activity).apply {
                this.text = text
                textSize = UiTypography.HINT_SP
                typeface = font
                setTextColor(dimText)
                setPadding(dp(32), 0, dp(16), dp(8))
                setLineSpacing(0f, 1.1f)
            }, LinearLayout.LayoutParams(-1, -2))
        }

        private fun addRow(index: Int) {
            val marker = TextView(activity).apply {
                textSize = UiTypography.VALUE_SP
                typeface = font
                gravity = Gravity.CENTER
                setTextColor(focusPalette.indicator)
            }
            val title = TextView(activity).apply {
                textSize = UiTypography.ROW_SP
                typeface = font
                setTextColor(ink)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            }
            val value = TextView(activity).apply {
                textSize = UiTypography.VALUE_SP
                typeface = font
                setTextColor(secondaryText)
                gravity = Gravity.END
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), 0, 0, 0)
                maxWidth = dp(150)
            }
            val arrow = TextView(activity).apply {
                text = "›"
                textSize = UiTypography.ROW_SP
                typeface = font
                setTextColor(dimText)
                setPadding(dp(4), 0, 0, 0)
            }
            val rowRoot = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(8), dp(16), dp(8))
                minimumHeight = dp(46)
                setOnClickListener {
                    if (index in 0 until ControlsSettingsModel.ROW_COUNT) {
                        mainIndex = index
                        refreshUi()
                        scrollToSelected(false)
                        activateMain()
                    }
                }
                DialogFocus.stripNativeFocus(this)
            }
            rowRoot.addView(marker, LinearLayout.LayoutParams(dp(16), -2))
            rowRoot.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            rowRoot.addView(value, LinearLayout.LayoutParams(-2, -2))
            rowRoot.addView(arrow, LinearLayout.LayoutParams(-2, -2))
            rowViews[index] = ControlsSettingsRowView(rowRoot, marker, title, value, arrow)
            mainBox.addView(rowRoot, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(2)
            })
        }

        /** Live album-cover + 4x2 controls sample; drawn through the real widget paths. */
        private inner class PreviewBoard : View(activity) {
            private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
            private val clip = Path()
            private val tile = RectF()

            override fun onDraw(c: Canvas) {
                super.onDraw(c)
                val w = width.toFloat()
                val h = height.toFloat()
                if (w <= 0f || h <= 0f) return

                // Album cover sample through the real artwork() path so the 0..50% radius is
                // exactly what the Home music tile shows (including the placeholder glyph).
                val coverSide = min(w * 0.34f, h)
                artwork(c, coverSide * 0.5f, h * 0.5f, coverSide * 0.94f, ink, coverSide, h)

                // 4x2 "controls" sample through the real draw("controls") path, so layout and
                // button-mask changes are previewed with the same glyphs/positions as Home.
                val x0 = coverSide + dp(10).toFloat()
                val availW = (w - x0).coerceAtLeast(1f)
                val tw = min(availW, h * 2f)
                val th = tw / 2f
                val left = x0 + (availW - tw) * 0.5f
                val top = (h - th) * 0.5f
                tile.set(left, top, left + tw, top + th)
                val corner = min(dp(8).toFloat(), th * 0.2f)
                cardPaint.color = DialogFocus.blend(surface, ink, if (dark) 0.12f else 0.05f)
                c.drawRoundRect(tile, corner, corner, cardPaint)
                borderPaint.strokeWidth = max(1f, d)
                borderPaint.color = cardBorder
                c.drawRoundRect(tile, corner, corner, borderPaint)
                clip.reset()
                clip.addRoundRect(tile, corner, corner, Path.Direction.CW)
                val saved = c.save()
                c.clipPath(clip)
                c.translate(left, top)
                draw("controls", c, tw, th, false, ink, accent, font)
                c.restoreToCount(saved)
            }
        }

        // ------------------------------------------------------------ row text / state

        private fun currentRadius(): Int =
            prefs.getInt("controls.coverRadius", ControlsSettingsModel.RADIUS_DEFAULT)
                .coerceIn(ControlsSettingsModel.RADIUS_MIN, ControlsSettingsModel.RADIUS_MAX)

        /**
         * True when the notification listener is allowed: either Playback can already read
         * media sessions, or the system listener list contains our [MediaAccess] component.
         * The second branch updates immediately after returning from the settings screen.
         */
        private fun mediaAccessAllowed(): Boolean {
            if (playback.readable) return true
            return runCatching {
                val enabled = Settings.Secure.getString(resolver, "enabled_notification_listeners")
                    ?: return@runCatching false
                val component = ComponentName(activity, MediaAccess::class.java).flattenToString()
                enabled.split(':').any { it == component }
            }.getOrDefault(false)
        }

        private fun rowTitle(row: Int): String = when (row) {
            ControlsSettingsModel.ROW_RADIUS -> activity.getString(R.string.ctrl_album_radius)
            ControlsSettingsModel.ROW_MEDIA -> activity.getString(R.string.ctrl_media)
            ControlsSettingsModel.ROW_BRIGHTNESS -> activity.getString(R.string.ctrl_brightness)
            ControlsSettingsModel.ROW_LAYOUT -> activity.getString(R.string.ctrl_level_layout)
            ControlsSettingsModel.ROW_RESET -> activity.getString(R.string.reset_default)
            else -> {
                val button = ControlsSettingsModel.buttonIndex(row)
                if (button in 0 until ControlsSettingsModel.ROW_BUTTON_COUNT) {
                    activity.getString(ControlsSettingsModel.buttonLabelRes(button))
                } else ""
            }
        }

        private fun rowValue(row: Int): String = when (row) {
            ControlsSettingsModel.ROW_RADIUS -> ControlsSettingsModel.radiusText(currentRadius())
            ControlsSettingsModel.ROW_MEDIA ->
                activity.getString(if (mediaAccessAllowed()) R.string.ctrl_enabled else R.string.perm_status_denied)
            ControlsSettingsModel.ROW_BRIGHTNESS ->
                activity.getString(if (canAdjust()) R.string.ctrl_enabled else R.string.perm_status_denied)
            ControlsSettingsModel.ROW_LAYOUT ->
                activity.getString(ControlsSettingsModel.layoutLabelRes(controlsLayout))
            ControlsSettingsModel.ROW_RESET -> ""
            else -> {
                val button = ControlsSettingsModel.buttonIndex(row)
                val on = button >= 0 && (buttonMask and (1 shl button)) != 0
                activity.getString(if (on) R.string.ce_on else R.string.ce_off)
            }
        }

        private fun rowArrow(row: Int): String = when (row) {
            ControlsSettingsModel.ROW_RADIUS, ControlsSettingsModel.ROW_MEDIA,
            ControlsSettingsModel.ROW_BRIGHTNESS, ControlsSettingsModel.ROW_LAYOUT,
            ControlsSettingsModel.ROW_RESET -> "›"
            else -> ""
        }

        private fun canAdjustRow(row: Int): Boolean = row == ControlsSettingsModel.ROW_RADIUS ||
            row == ControlsSettingsModel.ROW_LAYOUT || ControlsSettingsModel.buttonIndex(row) >= 0

        private fun refreshUi() {
            if (!::root.isInitialized) return
            // Always re-read the persisted state before painting: this is the single source of
            // truth for the button mask, the layout and the cover radius after any change or
            // when returning from a system settings screen.
            radius()
            readControls()
            titleView.text = activity.getString(R.string.ctrl_settings)
            hintView.text = activity.getString(R.string.garaho_font_editor_hint)
            statusView.text = activity.getString(
                R.string.garaho_font_editor_position, mainIndex + 1, ControlsSettingsModel.ROW_COUNT
            )
            for (i in 0 until ControlsSettingsModel.ROW_COUNT) {
                val view = rowViews[i] ?: continue
                val focused = i == mainIndex
                DialogFocus.applyRow(view.root, focused, focusPalette, focusCorner, d)
                view.marker.text = ""
                view.marker.visibility = View.GONE
                view.title.text = rowTitle(i)
                view.title.setTextColor(ink)
                view.title.setTypeface(font, if (focused) Typeface.BOLD else Typeface.NORMAL)
                view.value.text = rowValue(i)
                view.value.setTextColor(if (focused) accentText else secondaryText)
                view.value.setTypeface(font, if (focused) Typeface.BOLD else Typeface.NORMAL)
                view.value.visibility = if (view.value.text.isEmpty()) View.GONE else View.VISIBLE
                view.arrow.text = rowArrow(i)
                view.arrow.setTextColor(if (focused) accentText else dimText)
                view.arrow.visibility = if (view.arrow.text.isEmpty()) View.GONE else View.VISIBLE
            }
            previewSummary.text = ControlsSettingsModel.radiusText(currentRadius()) + "  ·  " +
                activity.getString(ControlsSettingsModel.layoutLabelRes(controlsLayout)) + "  ·  " +
                activeButtons.size + "/" + ControlsSettingsModel.ROW_BUTTON_COUNT
            previewBoard.invalidate()
            syncSoftkeys()
        }

        private fun syncSoftkeys() {
            if (!::softBar.isInitialized) return
            val adjustable = canAdjustRow(mainIndex)
            dialog.syncSoftkeys(
                SoftkeyScene.SETTINGS,
                SoftkeyLabels(
                    leftTop = if (adjustable) "−" else "",
                    leftBottom = activity.getString(R.string.z_cancel),
                    center = activity.getString(R.string.garaho_font_editor_key_select),
                    rightTop = if (adjustable) "+" else "",
                    rightBottom = activity.getString(R.string.z_save)
                )
            )
        }

        // ------------------------------------------------------------ edits

        /** Applies one radius step live: writes the pref, re-reads radius() and redraws. */
        private fun applyRadius(value: Int) {
            val next = value.coerceIn(ControlsSettingsModel.RADIUS_MIN, ControlsSettingsModel.RADIUS_MAX)
            if (next == currentRadius()) return
            prefs.edit().putInt("controls.coverRadius", next).apply()
            radius()
            previewBoard.invalidate()
            refreshUi()
            invalidate()
        }

        /** Applies a layout live; [controlsLayout] and the widgets are updated like before. */
        private fun applyLayout(layout: Int) {
            val next = ControlsLayout.layoutOf(layout)
            if (next == controlsLayout) return
            prefs.edit().putInt(CONTROLS_LAYOUT_KEY, next).apply()
            controlsLayout = next
            previewBoard.invalidate()
            refreshUi()
            invalidate()
        }

        /**
         * Toggles one `controls.buttons` bit with the original at-least-one-visible guard and
         * toast. The bitmask, [activeButtons] and the CSV preference are updated exactly as
         * the old touch toggle rows did.
         */
        private fun toggleButton(button: Int) {
            if (button !in 0 until ControlsSettingsModel.ROW_BUTTON_COUNT) return
            if (ControlsSettingsModel.isLastVisible(buttonMask, button)) {
                Toast.makeText(activity, R.string.ctrl_level_keep_one, Toast.LENGTH_SHORT).show()
                return
            }
            val next = ControlsSettingsModel.toggleMask(buttonMask, button)
            buttonMask = next
            activeButtons = ControlsLayout.ordered(next)
            prefs.edit().putString(CONTROLS_BUTTONS_KEY, ControlsLayout.encode(next)).apply()
            previewBoard.invalidate()
            refreshUi()
            invalidate()
        }

        private fun adjust(direction: Int, repeatCount: Int) {
            when (mainIndex) {
                ControlsSettingsModel.ROW_RADIUS -> {
                    val next = ControlsSettingsModel.radiusStep(currentRadius(), direction, repeatCount)
                    if (next != currentRadius()) applyRadius(next)
                }
                ControlsSettingsModel.ROW_LAYOUT -> if (repeatCount == 0) {
                    applyLayout(ControlsSettingsModel.layoutStep(controlsLayout, direction))
                }
                ControlsSettingsModel.ROW_MEDIA, ControlsSettingsModel.ROW_BRIGHTNESS,
                ControlsSettingsModel.ROW_RESET -> Unit
                else -> if (repeatCount == 0) {
                    val button = ControlsSettingsModel.buttonIndex(mainIndex)
                    if (button >= 0) toggleButton(button)
                }
            }
        }

        // ------------------------------------------------------------ pickers / system screens

        private fun openRadiusPicker() {
            val presets = ControlsSettingsModel.RADIUS_PRESETS
            val current = currentRadius()
            val labels = presets.map { value ->
                val label = when {
                    value <= ControlsSettingsModel.RADIUS_MIN ->
                        "$value% (${activity.getString(R.string.gui_s_381)})"
                    value >= ControlsSettingsModel.RADIUS_MAX ->
                        "$value% (${activity.getString(R.string.gui_s_347)})"
                    else -> "$value%"
                }
                (if (value == current) "✓  " else "     ") + label
            }
            ClockListDialog(
                style, keyConfig,
                activity.getString(R.string.ctrl_album_radius),
                labels,
                ControlsSettingsModel.nearestRadiusPreset(current)
            ) { index -> applyRadius(presets[index]) }.show()
            dialog.keyController.barrier()
        }

        private fun openLayoutPicker() {
            val options = intArrayOf(ControlsLayout.ROW, ControlsLayout.GRID, ControlsLayout.COMPACT)
            val current = ControlsLayout.layoutOf(controlsLayout)
            val labels = options.map { layout ->
                (if (layout == current) "✓  " else "     ") +
                    activity.getString(ControlsSettingsModel.layoutLabelRes(layout))
            }
            ClockListDialog(
                style, keyConfig,
                activity.getString(R.string.ctrl_level_layout),
                labels,
                current
            ) { index -> applyLayout(options[index]) }.show()
            dialog.keyController.barrier()
        }

        /** Media access information row: opens the notification-listener settings intent. */
        private fun openMediaAccess() {
            val action = if (Build.VERSION.SDK_INT >= 22) Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
                else "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"
            navigate(Intent(action), Settings.ACTION_SECURITY_SETTINGS)
        }

        /** Brightness access row: WRITE_SETTINGS page on Android 6+, display settings below. */
        private fun openBrightnessAccess() {
            val target = if (Build.VERSION.SDK_INT >= 23) {
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.fromParts("package", activity.packageName, null))
            } else Intent(Settings.ACTION_DISPLAY_SETTINGS)
            navigate(target, Settings.ACTION_DISPLAY_SETTINGS)
        }

        /**
         * Mirrors Reset.confirm(Group.MEDIA) with a keypad list instead of a touch AlertDialog:
         * same title (`ctrl_settings`), same `reset_question`, same Cancel / Restore defaults
         * buttons. On confirm it removes exactly the keys Reset.matches(Group.MEDIA) owns, then
         * closes and recreates Home (the exact legacy reset path).
         */
        private fun openResetConfirm() {
            ClockListDialog(
                style, keyConfig,
                activity.getString(R.string.ctrl_settings),
                listOf(activity.getString(R.string.z_cancel), activity.getString(R.string.reset_default)),
                0,
                message = activity.getString(R.string.reset_question)
            ) { index ->
                if (index == 1) performReset()
            }.show()
            dialog.keyController.barrier()
        }

        private fun performReset() {
            draftDone = true
            val editor = prefs.edit()
            for (key in prefs.all.keys) if (Reset.matches(Reset.Group.MEDIA, key)) editor.remove(key)
            editor.apply()
            radius()
            readControls()
            invalidate()
            dialog.dismiss()
            home.recreate()
        }

        // ------------------------------------------------------------ hardware keys

        private fun handleRepeat(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
            GarahoKey.DPAD_UP -> { moveRow(-1); true }
            GarahoKey.DPAD_DOWN -> { moveRow(1); true }
            GarahoKey.DPAD_LEFT -> { adjust(-1, repeatCount); true }
            GarahoKey.DPAD_RIGHT -> { adjust(1, repeatCount); true }
            else -> false
        }

        private fun handleShort(key: GarahoKey): Boolean = when (key) {
            GarahoKey.OK -> { activateMain(); true }
            GarahoKey.BACK -> { cancelAndClose(); true }
            GarahoKey.SOFT_LEFT_BOTTOM -> { cancelAndClose(); true }
            GarahoKey.SOFT_RIGHT_BOTTOM -> { saveAndClose(); true }
            GarahoKey.SOFT_LEFT_TOP -> { adjust(-1, 0); true }
            GarahoKey.SOFT_RIGHT_TOP -> { adjust(1, 0); true }
            else -> {
                if (key.isDigit) {
                    val row = if (key.digitValue == 0) ControlsSettingsModel.ROW_COUNT - 1
                        else key.digitValue - 1
                    if (row in 0 until ControlsSettingsModel.ROW_COUNT) {
                        mainIndex = row
                        refreshUi()
                        scrollToSelected(true)
                    }
                    true
                } else false
            }
        }

        private fun moveRow(delta: Int) {
            val next = ControlsSettingsModel.moveSelection(mainIndex, delta)
            if (next == mainIndex) return
            mainIndex = next
            refreshUi()
            scrollToSelected(true)
        }

        private fun activateMain() {
            when (mainIndex) {
                ControlsSettingsModel.ROW_RADIUS -> openRadiusPicker()
                ControlsSettingsModel.ROW_MEDIA -> openMediaAccess()
                ControlsSettingsModel.ROW_BRIGHTNESS -> openBrightnessAccess()
                ControlsSettingsModel.ROW_LAYOUT -> openLayoutPicker()
                ControlsSettingsModel.ROW_RESET -> openResetConfirm()
                else -> {
                    val button = ControlsSettingsModel.buttonIndex(mainIndex)
                    if (button >= 0) toggleButton(button)
                }
            }
        }

        private fun onFocusReturned() {
            if (!dialog.isShowing) return
            refreshUi()
            scrollToSelected(false)
        }

        // ------------------------------------------------------------ scrolling

        private fun topInBox(view: View): Int {
            var total = 0
            var current: View? = view
            while (current != null && current !== mainBox) {
                total += current.top
                current = current.parent as? View
            }
            return total
        }

        private fun scrollToSelected(smooth: Boolean) {
            val target = rowViews.getOrNull(mainIndex)?.root ?: return
            if (!::scrollView.isInitialized) return
            scrollView.post {
                if (!::scrollView.isInitialized || target.parent == null) return@post
                val viewport = scrollView.height
                if (viewport <= 0) return@post
                val top = topInBox(target)
                val bottom = top + target.height
                val current = scrollView.scrollY
                val destination = when {
                    top < current + dp(2) -> (top - dp(4)).coerceAtLeast(0)
                    bottom > current + viewport - dp(2) -> (bottom - viewport + dp(6)).coerceAtLeast(0)
                    else -> -1
                }
                if (destination >= 0) {
                    if (smooth) scrollView.smoothScrollTo(0, destination)
                    else scrollView.scrollTo(0, destination)
                }
            }
        }
    }
}

/** Views of one focusable row in the keypad Controls settings editor. */
private class ControlsSettingsRowView(
    val root: LinearLayout,
    val marker: TextView,
    val title: TextView,
    val value: TextView,
    val arrow: TextView
)

/**
 * Pure row / selection model for the keypad Controls settings editor.
 *
 * The editor shows one focusable row per setting in the fixed order below (section headers and
 * notes are not focusable). Keeping the mapping Android-free lets JVM unit tests lock the
 * 0..lastIndex wrap, the 0..50 cover-radius range, the three layouts and the at-least-one-button
 * guard without an emulator.
 */
internal object ControlsSettingsModel {
    const val ROW_RADIUS = 0
    const val ROW_MEDIA = 1
    const val ROW_BRIGHTNESS = 2
    const val ROW_LAYOUT = 3
    const val ROW_BUTTON_FIRST = 4
    const val ROW_BUTTON_COUNT = ControlsLayout.COUNT
    const val ROW_RESET = ROW_BUTTON_FIRST + ROW_BUTTON_COUNT
    const val ROW_COUNT = ROW_RESET + 1

    const val RADIUS_MIN = 0
    const val RADIUS_MAX = 50
    const val RADIUS_DEFAULT = FactoryDefaults.MUSIC_COVER_RADIUS_PCT

    /** Keypad picker presets shared with the sub-grid music cover-radius picker. */
    val RADIUS_PRESETS: IntArray = intArrayOf(0, 6, 12, 18, 25, 35, 50)

    /** Wraps Up/Down through every focusable row (0..lastIndex) in both directions. */
    fun moveSelection(index: Int, delta: Int, count: Int = ROW_COUNT): Int =
        if (count <= 0) 0 else ((index.coerceIn(0, count - 1) + delta) % count + count) % count

    /** Canonical button index (0..4) for a button row, or -1 for a non-toggle row. */
    fun buttonIndex(row: Int): Int =
        if (row in ROW_BUTTON_FIRST until ROW_RESET) row - ROW_BUTTON_FIRST else -1

    fun rowForButton(index: Int): Int =
        if (index in 0 until ROW_BUTTON_COUNT) ROW_BUTTON_FIRST + index else -1

    /**
     * One Left/Right radius step. A held key accelerates (1 → 2 → 5 → 10) but the result is
     * always clamped to 0..50 so `controls.coverRadius` can never leave its legacy range.
     */
    fun radiusStep(current: Int, delta: Int, repeatCount: Int = 0): Int {
        val step = when {
            repeatCount >= 10 -> 10
            repeatCount >= 5 -> 5
            repeatCount >= 2 -> 2
            else -> 1
        }
        return (current.coerceIn(RADIUS_MIN, RADIUS_MAX) + delta * step)
            .coerceIn(RADIUS_MIN, RADIUS_MAX)
    }

    /** Index of the preset closest to [value] (used to pre-select the radius picker). */
    fun nearestRadiusPreset(value: Int): Int {
        val v = value.coerceIn(RADIUS_MIN, RADIUS_MAX)
        return RADIUS_PRESETS.indices.minByOrNull { abs(RADIUS_PRESETS[it] - v) } ?: 0
    }

    /** Cycles ROW(0) → GRID(1) → COMPACT(2) in either direction, wrapping at the ends. */
    fun layoutStep(current: Int, delta: Int): Int {
        val count = 3
        return ((ControlsLayout.layoutOf(current) + delta) % count + count) % count
    }

    /**
     * Returns the button bitmask after flipping [index]. The mask is returned unchanged when
     * the flip would hide the last visible button (the caller then shows the legacy toast).
     */
    fun toggleMask(mask: Int, index: Int): Int {
        if (index !in 0 until ROW_BUTTON_COUNT) return mask
        val bit = 1 shl index
        val next = if (mask and bit != 0) mask and bit.inv() else mask or bit
        return if (next == 0) mask else next
    }

    /** True when flipping [index] would hide the last visible button. */
    fun isLastVisible(mask: Int, index: Int): Boolean {
        if (index !in 0 until ROW_BUTTON_COUNT) return false
        val bit = 1 shl index
        return (mask and bit) != 0 && (mask and bit.inv()) == 0
    }

    fun layoutLabelRes(layout: Int): Int = when (ControlsLayout.layoutOf(layout)) {
        ControlsLayout.GRID -> R.string.ctrl_level_layout_grid
        ControlsLayout.COMPACT -> R.string.ctrl_level_layout_compact
        else -> R.string.ctrl_level_layout_row
    }

    fun buttonLabelRes(index: Int): Int = when (index) {
        0 -> R.string.ctrl_level_bright_down
        1 -> R.string.ctrl_level_bright_up
        2 -> R.string.ctrl_level_volume_down
        3 -> R.string.ctrl_level_volume_up
        else -> R.string.ctrl_level_mute
    }

    fun radiusText(value: Int): String = "${value.coerceIn(RADIUS_MIN, RADIUS_MAX)}%"

    /** Labels used by the 0..50 picker: 0% is Square and 50% is Circle. */
    fun presetRadiusText(value: Int): String = when {
        value <= RADIUS_MIN -> "0%"
        value >= RADIUS_MAX -> "50%"
        else -> "${value.coerceIn(RADIUS_MIN, RADIUS_MAX)}%"
    }
}
