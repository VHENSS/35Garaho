package zes.grh.widget.controls

import android.app.Activity
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import kotlinx.coroutines.*
import zes.grh.R
import zes.grh.core.icon.sampled
import kotlin.math.max
import kotlin.math.roundToInt

/** Identifies the component allowed to query media sessions. No notification callbacks. */
class MediaAccess : NotificationListenerService()

internal class Playback(
    private val activity: Activity, private val audio: AudioManager,
    private val scope: CoroutineScope, private val invalidate: () -> Unit
) {
    private val manager = activity.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val identity = ComponentName(activity, MediaAccess::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var active = false
    private var listenerRegistered = false
    private var artwork: Job? = null
    private var query: Job? = null
    var readable = false
        private set
    var playing = false
        private set
    var album = activity.getString(R.string.ctrl_enable_media)
        private set
    private var fallbackLabel = album
    private var songTitle = ""
    private var artistName = ""
    private var albumName = ""
    private var showTitle = true
    private var showArtist = false
    private var showAlbum = false
    var cover: Bitmap? = null
        private set
    val currentTitle: String get() = songTitle
    val currentArtist: String get() = artistName
    fun toggle() = transport(1)
    fun previous() = transport(0)
    fun next() = transport(2)
    var texture: BitmapShader? = null
        private set

    private val state = object : MediaController.Callback() {
        override fun onSessionDestroyed() { if (active) discover() }
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (active) {
                playing = isPlaying(state)
                invalidate()
            }
        }
        override fun onMetadataChanged(metadata: MediaMetadata?) { if (active) display(metadata) }
    }
    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        if (active) discover(list.orEmpty())
    }

    private fun isPlaying(state: PlaybackState?) = when (state?.state) {
        PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING,
        PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING -> true
        else -> false
    }

    /** Choose which metadata fields make up the single-line music caption. */
    fun configureText(title: Boolean, artist: Boolean, albumWanted: Boolean) {
        if (showTitle == title && showArtist == artist && showAlbum == albumWanted) return
        showTitle = title
        showArtist = artist
        showAlbum = albumWanted
        rebuildLabel()
        invalidate()
    }

    private fun rebuildLabel() {
        val parts = ArrayList<String>(3)
        if (showTitle && songTitle.isNotEmpty()) parts.add(songTitle)
        if (showArtist && artistName.isNotEmpty()) parts.add(artistName)
        if (showAlbum && albumName.isNotEmpty()) parts.add(albumName)
        val text = when {
            parts.isNotEmpty() -> parts.joinToString(" · ")
            songTitle.isNotEmpty() -> songTitle
            artistName.isNotEmpty() -> artistName
            albumName.isNotEmpty() -> albumName
            else -> fallbackLabel
        }
        album = text.take(512)
    }

    fun start() {
        if (active) return
        active = true
        listenerRegistered = runCatching {
            manager.addOnActiveSessionsChangedListener(listener, identity, handler)
        }.isSuccess
        discover()
    }

    private fun discover(list: List<MediaController>? = null) {
        query?.cancel()
        query = scope.launch {
            val choice = withContext(Dispatchers.IO) {
                runCatching {
                    val sessions = list ?: manager.getActiveSessions(identity)
                    val current = sessions.firstOrNull { isPlaying(it.playbackState) } ?: sessions.firstOrNull()
                    Triple(current, current?.playbackState, current?.metadata)
                }.getOrNull()
            }
            readable = choice != null
            controller?.unregisterCallback(state)
            val selected = choice?.first
            controller = selected
            selected?.registerCallback(state, handler)
            playing = isPlaying(choice?.second)
            display(choice?.third)
        }
    }

    private fun display(meta: MediaMetadata?) {
        artwork?.cancel()
        cover = null
        texture = null
        val fallback = if (readable) R.string.ctrl_idle else R.string.ctrl_enable_media
        fallbackLabel = activity.getString(fallback)
        songTitle = ""
        artistName = ""
        albumName = ""
        rebuildLabel()
        invalidate()
        if (meta == null) return
        songTitle = runCatching {
            sequenceOf(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                .mapNotNull { meta.getString(it)?.trim() }.firstOrNull { it.isNotEmpty() }
        }.getOrNull().orEmpty().take(256)
        artistName = runCatching {
            sequenceOf(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                .mapNotNull { meta.getString(it)?.trim() }.firstOrNull { it.isNotEmpty() }
        }.getOrNull().orEmpty().take(256)
        albumName = runCatching { meta.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim() }
            .getOrNull().orEmpty().take(256)
        rebuildLabel()
        invalidate()
        artwork = scope.launch {
            val image = withContext(Dispatchers.IO) { runCatching { artwork(meta) }.getOrNull() }
            cover = image
            texture = image?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            invalidate()
        }
    }

    private fun artwork(meta: MediaMetadata): Bitmap? {
        val original = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (original != null && !original.isRecycled) {
            val scale = (512f / max(original.width, original.height)).coerceAtMost(1f)
            return Bitmap.createScaledBitmap(original, (original.width * scale).roundToInt().coerceAtLeast(1),
                (original.height * scale).roundToInt().coerceAtLeast(1), true)
        }
        val raw = meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: meta.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            ?: return null
        val uri = Uri.parse(raw)
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        return sampled(512) { activity.contentResolver.openInputStream(uri) }
    }

    fun transport(index: Int) {
        val current = controller
        val action = when (index) {
            0 -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
            2 -> PlaybackState.ACTION_SKIP_TO_NEXT
            else -> if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
        }
        if (current != null && runCatching {
                val available = current.playbackState?.actions ?: 0L
                if (available and action == 0L) false else {
                    val commands = current.transportControls
                    when (index) {
                        0 -> commands.skipToPrevious()
                        2 -> commands.skipToNext()
                        else -> if (playing) commands.pause() else commands.play()
                    }
                    true
                }
            }.getOrDefault(false)) return
        val key = when (index) {
            0 -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            2 -> KeyEvent.KEYCODE_MEDIA_NEXT
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        for (actionCode in KeyEvent.ACTION_DOWN..KeyEvent.ACTION_UP) {
            val event = KeyEvent(actionCode, key)
            if (current == null || !current.dispatchMediaButtonEvent(event)) audio.dispatchMediaKeyEvent(event)
        }
    }

    fun openPlayer(): Boolean = runCatching {
        val intent = controller?.sessionActivity ?: return@runCatching false
        intent.send()
        true
    }.getOrDefault(false)

    fun stop() {
        active = false
        query?.cancel()
        artwork?.cancel()
        if (listenerRegistered) runCatching { manager.removeOnActiveSessionsChangedListener(listener) }
        listenerRegistered = false
        controller?.unregisterCallback(state)
        controller = null
        cover = null
        texture = null
    }
}
