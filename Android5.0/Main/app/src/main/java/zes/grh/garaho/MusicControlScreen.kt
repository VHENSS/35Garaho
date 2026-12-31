package zes.grh.garaho

import android.app.Activity
import android.content.Context
import android.graphics.Outline
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import zes.grh.R
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.FontManager
import zes.grh.widget.controls.MediaAccess
import zes.grh.widget.controls.Playback
import kotlin.math.roundToInt

/**
 * Dedicated full-screen Music Control page, recomposed for the 320dp × 569dp KYF42 viewport.
 *
 * Strict single-screen, zero-scroll composition (no ScrollView at all):
 *   22sp page title → adaptive 136–164dp cover → 2-line track title / artist / state →
 *   slim 4dp progress track + tabular elapsed/total → one horizontal Prev / Play-Pause / Next
 *   row (the centre play plate carries the accent tonal focus) → volume readout + key hint.
 *
 * Keypad mapping is unchanged: Left/Right short = previous/next, Left/Right hold = seek,
 * OK = play/pause, Up/Down = media volume, left softkey = open player, right softkey = options
 * (multi-session switcher), Back = close (playback keeps running).
 */
internal class MusicControlScreen(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val playback: Playback,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    private val seekStepMs: Long = 5000L,
    private val originRect: android.graphics.RectF? = null,
    private val onDismissCallback: (() -> Unit)? = null
) {
    private val d = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).roundToInt()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var controllers: List<MediaController> = emptyList()
    private var activeSessionIdx: Int = 0
    private var seeking: Boolean = false
    private var seekPreviewPosMs: Long = 0L
    private var seekDir: Int = 0

    private lateinit var artFrame: FrameLayout
    private lateinit var artView: ImageView
    private lateinit var artFallback: ImageView
    private lateinit var titleTv: TextView
    private lateinit var subTv: TextView
    private lateinit var stateTv: TextView
    private lateinit var elapsedTv: TextView
    private lateinit var durationTv: TextView
    private lateinit var progressBar: Md2SlimBar
    private lateinit var playBtn: ImageView
    private lateinit var volTv: TextView

    private val prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
    private val followBackdrop = zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(prefs)
    private val closeGuard = MusicAnimationPolicy.CloseGuard()
    private val secondary = if (followBackdrop) {
        androidx.core.graphics.ColorUtils.setAlphaComponent(inkColor, 214)
    } else Md2PanelStyle.mutedInk(surfaceColor, inkColor, 0.62f)
    private val dark = Md2PanelStyle.dark(surfaceColor)

    private val ticker = object : Runnable {
        override fun run() {
            if (!dialog.isShowing || closeGuard.closing) return
            refreshUi()
            val playing = currentController()?.playbackState?.state == PlaybackState.STATE_PLAYING
            if (playing && !seeking) {
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    private val seekRepeater = object : Runnable {
        override fun run() {
            if (!seeking || !dialog.isShowing || closeGuard.closing) return
            val dur = currentDurationMs()
            seekPreviewPosMs = (seekPreviewPosMs + seekDir * seekStepMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
            refreshUi()
            mainHandler.postDelayed(this, 220L)
        }
    }

    private fun audioManager(): AudioManager? =
        activity.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private fun refreshSessions() {
        controllers = runCatching {
            val mgr = activity.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            val comp = android.content.ComponentName(activity, MediaAccess::class.java)
            mgr?.getActiveSessions(comp).orEmpty()
        }.getOrDefault(emptyList())
        if (activeSessionIdx >= controllers.size) activeSessionIdx = 0
    }

    private fun currentController(): MediaController? = controllers.getOrNull(activeSessionIdx)

    private fun currentDurationMs(): Long =
        currentController()?.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L

    private fun currentPositionMs(): Long {
        val st = currentController()?.playbackState ?: return 0L
        var pos = st.position
        if (st.state == PlaybackState.STATE_PLAYING && st.lastPositionUpdateTime > 0L) {
            val delta = (SystemClock.elapsedRealtime() - st.lastPositionUpdateTime).coerceAtLeast(0L)
            pos += (delta * st.playbackSpeed).toLong()
        }
        val dur = currentDurationMs()
        return if (dur > 0L) pos.coerceIn(0L, dur) else pos.coerceAtLeast(0L)
    }

    private val dialog: KeypadDialog = KeypadDialog(activity, keyConfig).apply {
        keyController.repeatableKeys = setOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN)
        keyController.longPressableKeys = setOf(GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT)
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                if (closeGuard.closing) return true
                when (key) {
                    GarahoKey.DPAD_UP -> { stepVolume(1); return true }
                    GarahoKey.DPAD_DOWN -> { stepVolume(-1); return true }
                    else -> return false
                }
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                if (closeGuard.closing) return true
                when (key) {
                    GarahoKey.OK -> { togglePlayPause(); return true }
                    GarahoKey.DPAD_LEFT -> { skipPrevious(); return true }
                    GarahoKey.DPAD_RIGHT -> { skipNext(); return true }
                    GarahoKey.BACK -> { requestClose(); return true }
                    GarahoKey.SOFT_LEFT_TOP -> { refreshSessions(); refreshUi(); return true }
                    GarahoKey.SOFT_LEFT_BOTTOM -> { openPlayer(); return true }
                    GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> { openOptionsMenu(); return true }
                    else -> return false
                }
            }

            override fun onLongPress(key: GarahoKey): Boolean {
                if (closeGuard.closing) return true
                if (key == GarahoKey.DPAD_LEFT || key == GarahoKey.DPAD_RIGHT) {
                    if (supportsAction(PlaybackState.ACTION_SEEK_TO)) {
                        seeking = true
                        seekDir = if (key == GarahoKey.DPAD_RIGHT) 1 else -1
                        seekPreviewPosMs = currentPositionMs()
                        mainHandler.removeCallbacks(seekRepeater)
                        seekRepeater.run()
                    }
                    return true
                }
                return false
            }

            override fun onLongRelease(key: GarahoKey) {
                if ((key == GarahoKey.DPAD_LEFT || key == GarahoKey.DPAD_RIGHT) && seeking) {
                    seeking = false
                    mainHandler.removeCallbacks(seekRepeater)
                    runCatching { currentController()?.transportControls?.seekTo(seekPreviewPosMs) }
                    refreshUi()
                    scheduleTickerIfPlaying()
                }
            }
        }
    }

    // Music Control is a main panel: default route follows the shared panel open/close pair.
    private val transitions = DetailTransitions(activity, dialog, prefs, "music", originRect, mainPanel = true)

    /** Keep playback alive. Only the detail window is dismissed. */
    private fun requestClose() {
        if (!closeGuard.beginClose()) return
        seeking = false
        mainHandler.removeCallbacksAndMessages(null)
        transitions.close()
    }

    private fun supportsAction(flag: Long): Boolean {
        val st = currentController()?.playbackState ?: return false
        return (st.actions and flag) != 0L
    }

    private fun stepVolume(dir: Int) {
        val am = audioManager() ?: return
        val maxV = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (cur + dir).coerceIn(0, maxV), AudioManager.FLAG_SHOW_UI)
        refreshUi()
    }

    private fun togglePlayPause() {
        val ctl = currentController()
        if (ctl != null) {
            val playing = ctl.playbackState?.state == PlaybackState.STATE_PLAYING
            runCatching {
                if (playing) ctl.transportControls.pause() else ctl.transportControls.play()
            }
        } else {
            playback.toggle()
        }
        mainHandler.postDelayed({ refreshSessions(); refreshUi(); scheduleTickerIfPlaying() }, 180L)
    }

    private fun skipPrevious() {
        val ctl = currentController()
        if (ctl != null) runCatching { ctl.transportControls.skipToPrevious() }
        else playback.previous()
        mainHandler.postDelayed({ refreshSessions(); refreshUi() }, 200L)
    }

    private fun skipNext() {
        val ctl = currentController()
        if (ctl != null) runCatching { ctl.transportControls.skipToNext() }
        else playback.next()
        mainHandler.postDelayed({ refreshSessions(); refreshUi() }, 200L)
    }

    private fun openPlayer() {
        val ctl = currentController()
        val launched = runCatching {
            val pi = ctl?.sessionActivity
            if (pi != null) { pi.send(); true } else false
        }.getOrDefault(false)
        if (!launched) playback.openPlayer()
    }

    private fun openOptionsMenu() {
        refreshSessions()
        val menu = ContextMenuDialog(
            activity = activity,
            keyConfig = keyConfig,
            title = activity.getString(R.string.gui_s_387),
            icon = null,
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor
        )
        menu.add(activity.getString(R.string.gui_s_389)) { openPlayer() }
        if (controllers.size > 1) {
            for (i in controllers.indices) {
                val pkg = controllers[i].packageName
                val mark = if (i == activeSessionIdx) "✓ " else ""
                menu.add("${mark}${activity.getString(R.string.gui_s_394)}: $pkg") {
                    activeSessionIdx = i
                    refreshUi()
                }
            }
        }
        menu.add(activity.getString(R.string.gui_s_392)) { requestClose() }
        menu.show()
    }

    private fun scheduleTickerIfPlaying() {
        mainHandler.removeCallbacks(ticker)
        if (currentController()?.playbackState?.state == PlaybackState.STATE_PLAYING && !seeking) {
            mainHandler.postDelayed(ticker, 1000L)
        }
    }

    private fun fmtTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60L
        val s = totalSec % 60L
        return String.format(java.util.Locale.US, "%d:%02d", m, s)
    }

    private fun refreshUi() {
        val ctl = currentController()
        val meta = ctl?.metadata
        val title = meta?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)
            ?: playback.currentTitle.ifEmpty { activity.getString(R.string.gui_s_388) }
        val artist = meta?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: playback.currentArtist
        val album = meta?.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val art = meta?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
            ?: playback.cover

        if (art != null) {
            artView.setImageBitmap(art)
            artView.visibility = View.VISIBLE
            artFallback.visibility = View.INVISIBLE
        } else {
            artView.setImageDrawable(null)
            artView.visibility = View.INVISIBLE
            artFallback.visibility = View.VISIBLE
        }
        titleTv.text = title
        subTv.text = listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ")

        val playing = ctl?.playbackState?.state == PlaybackState.STATE_PLAYING || playback.playing
        val seekCap = if (ctl != null && !supportsAction(PlaybackState.ACTION_SEEK_TO)) {
            activity.getString(R.string.gui_s_386)
        } else ""
        stateTv.text = when {
            seeking -> "${activity.getString(R.string.gui_s_393)} ${fmtTime(seekPreviewPosMs)}"
            playing -> "${activity.getString(R.string.gui_s_391)}$seekCap"
            else -> "${activity.getString(R.string.gui_s_390)}$seekCap"
        }
        stateTv.setTextColor(if (seeking || playing) accentColor else secondary)

        val dur = currentDurationMs()
        val pos = if (seeking) seekPreviewPosMs else currentPositionMs()
        elapsedTv.text = fmtTime(pos)
        durationTv.text = fmtTime(dur)
        progressBar.fraction = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f

        playBtn.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        playBtn.setColorFilter(Md2PanelStyle.accentOnTone(surfaceColor, accentColor, strong = true))

        val am = audioManager()
        val maxV = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        val curV = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        volTv.text = "${activity.getString(R.string.gui_s_396)} ${ControlCenterGridPolicy.percent(curV, maxV)}%"
    }

    private fun coverRadiusPx(): Float =
        (SettingsModel.musicCoverRadius(prefs) * d).coerceAtLeast(0f)

    fun show() {
        refreshSessions()
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val innerBg = if (followBackdrop) android.graphics.Color.TRANSPARENT else surfaceColor
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(innerBg)
        }

        // Compact 22sp page title shares the Settings page-headline scale.
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.z_music)
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(inkColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(8), dp(16), dp(2))
            setBackgroundColor(innerBg)
        })

        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(4), dp(16), dp(6))
            setBackgroundColor(innerBg)
        }

        val screenHdp = (activity.resources.displayMetrics.heightPixels / d).roundToInt()
        val coverDp = MusicControlLayoutPolicy.coverDp(screenHdp)
        val coverPx = dp(coverDp)
        val coverRadius = coverRadiusPx()
        val coverClip = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height,
                    coverRadius.coerceAtMost(minOf(view.width, view.height) * 0.5f))
            }
        }

        artFrame = FrameLayout(activity).apply {
            setBackgroundColor(Md2PanelStyle.neutralTone(surfaceColor))
            if (coverRadius > 0f) {
                outlineProvider = coverClip
                clipToOutline = true
            }
        }
        artView = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.INVISIBLE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        artFallback = ImageView(activity).apply {
            setImageResource(R.drawable.ic_music)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setColorFilter(secondary)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        artFrame.addView(artView, FrameLayout.LayoutParams(-1, -1))
        artFrame.addView(artFallback, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER))
        body.addView(artFrame, LinearLayout.LayoutParams(coverPx, coverPx).apply { topMargin = dp(2) })

        titleTv = TextView(activity).apply {
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(inkColor)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.04f)
        }
        body.addView(titleTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        subTv = TextView(activity).apply {
            textSize = UiTypography.VALUE_SP
            typeface = FontManager.current
            setTextColor(secondary)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(1), 0, 0)
        }
        body.addView(subTv, LinearLayout.LayoutParams(-1, -2))

        stateTv = TextView(activity).apply {
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current
            setTextColor(secondary)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(1), 0, 0)
        }
        body.addView(stateTv, LinearLayout.LayoutParams(-1, -2))

        progressBar = Md2SlimBar(activity).apply {
            trackColor = if (dark) 0xFF3A3D42.toInt() else 0xFFDADCE0.toInt()
            fillColor = accentColor
        }
        body.addView(progressBar, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(6) })

        val times = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        elapsedTv = TextView(activity).apply {
            textSize = UiTypography.VALUE_SP
            typeface = FontManager.current
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(inkColor)
            gravity = Gravity.START
            maxLines = 1
        }
        durationTv = TextView(activity).apply {
            textSize = UiTypography.VALUE_SP
            typeface = FontManager.current
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(secondary)
            gravity = Gravity.END
            maxLines = 1
        }
        times.addView(elapsedTv, LinearLayout.LayoutParams(0, -2, 1f))
        times.addView(durationTv, LinearLayout.LayoutParams(-2, -2))
        body.addView(times, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })

        // Flexible spacer: keeps the transport controls anchored near the softkey bar and absorbs
        // the remaining height so the composition always fits without scrolling.
        body.addView(View(activity), LinearLayout.LayoutParams(-1, 0, 1f))

        // One horizontal transport row: Prev | Play-Pause (accent tonal focus plate) | Next.
        val transport = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 0)
        }
        val tileCorner = dp(Md2PanelStyle.TILE_CORNER_DP.toInt()).toFloat()
        val prevSlot = FrameLayout(activity).apply {
            setBackground(Md2PanelStyle.fill(Md2PanelStyle.neutralTone(surfaceColor), tileCorner))
            addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_previous)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                contentDescription = activity.getString(R.string.gui_s_433)
                setColorFilter(inkColor)
            }, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        }
        val playSlot = FrameLayout(activity).apply {
            setBackground(Md2PanelStyle.fill(Md2PanelStyle.focusTone(surfaceColor, accentColor, strong = true), tileCorner))
            playBtn = ImageView(activity).apply {
                setImageResource(R.drawable.ic_play)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                contentDescription = activity.getString(R.string.gui_s_027)
            }
            addView(playBtn, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        }
        val nextSlot = FrameLayout(activity).apply {
            setBackground(Md2PanelStyle.fill(Md2PanelStyle.neutralTone(surfaceColor), tileCorner))
            addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_next)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                contentDescription = activity.getString(R.string.gui_s_428)
                setColorFilter(inkColor)
            }, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        }
        transport.addView(prevSlot, LinearLayout.LayoutParams(dp(60), dp(44)))
        transport.addView(playSlot, LinearLayout.LayoutParams(dp(72), dp(52)).apply {
            marginStart = dp(12); marginEnd = dp(12)
        })
        transport.addView(nextSlot, LinearLayout.LayoutParams(dp(60), dp(44)))
        body.addView(transport, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        volTv = TextView(activity).apply {
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(secondary)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        body.addView(volTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        val hintTv = TextView(activity).apply {
            text = activity.getString(R.string.gui_s_395)
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current
            setTextColor(secondary)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        body.addView(hintTv, LinearLayout.LayoutParams(-1, -2))

        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        val soft = SoftkeyBarView(activity, prefs).apply {
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.setOnDismissListener {
            closeGuard.complete()
            mainHandler.removeCallbacksAndMessages(null)
            controllers = emptyList()
            artView.setImageDrawable(null)
            onDismissCallback?.invoke()
        }
        dialog.returnHomeAction = { this@MusicControlScreen.requestClose() }
        dialog.configureFullscreenWindow(surfaceColor)
        dialog.bindSoftkeyBar(soft)
        FullscreenDialogChrome.bindSoftkeyTaps(dialog, soft)
        dialog.syncSoftkeys(SoftkeyScene.MUSIC, SoftkeyBarView.defaultLabels(activity, SoftkeyScene.MUSIC))
        refreshUi()
        transitions.show(root)
        scheduleTickerIfPlaying()
    }
}
