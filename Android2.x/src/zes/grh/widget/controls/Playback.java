package zes.grh.widget.controls;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Shader;
import android.media.AudioManager;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.KeyEvent;
import java.io.InputStream;
import java.util.ArrayList;
import zes.grh.R;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.Compat;
import zes.grh.core.icon.IconStore;

/**
 * Legacy media playback polyfill (API 4-19):
 * Listens to classic Android media player metadata/playstate broadcasts, resolves album art
 * from MediaStore when albumId is supplied, and dispatches ACTION_MEDIA_BUTTON KeyEvents
 * for previous / play-pause / next transport controls.
 */
public final class Playback {
    private static final Uri ALBUM_ART_URI = Uri.parse("content://media/external/audio/albumart");

    private static final String[] META_ACTIONS = new String[]{
        "com.android.music.metachanged",
        "com.android.music.playstatechanged",
        "com.android.music.playbackcomplete",
        "com.android.music.queuechanged",
        "com.htc.music.metachanged",
        "com.htc.music.playstatechanged",
        "com.miui.player.metachanged",
        "com.miui.player.playstatechanged",
        "com.sec.android.app.music.metachanged",
        "com.sec.android.app.music.playstatechanged",
        "com.sonyericsson.music.metachanged",
        "com.sonyericsson.music.playbackcontrol.ACTION_TRACK_STARTED",
        "com.spotify.music.metadatachanged",
        "com.spotify.music.playbackstatechanged",
        "fm.last.android.metachanged",
        "com.nullsoft.winamp.metachanged",
        "com.amazon.mp3.metachanged",
        "com.rdio.android.metachanged",
        "com.andrew.apollo.metachanged"
    };

    private final Activity activity;
    private final AudioManager audio;
    private final Runnable invalidate;

    private boolean active = false;
    private boolean receiverRegistered = false;
    private AsyncPool.Task artworkTask;

    private boolean readable = true;
    private boolean playing = false;
    private String album;
    private String fallbackLabel;
    private String songTitle = "";
    private String artistName = "";
    private String albumName = "";
    private boolean showTitle = true;
    private boolean showArtist = false;
    private boolean showAlbum = false;
    private Bitmap cover;
    private BitmapShader texture;
    private long lastAlbumId = -1L;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!active || intent == null) return;
            handleBroadcast(intent);
        }
    };

    public Playback(Activity activity, AudioManager audio, Runnable invalidate) {
        this.activity = activity;
        this.audio = audio;
        this.invalidate = invalidate;
        this.fallbackLabel = activity.getString(R.string.ctrl_idle);
        this.album = this.fallbackLabel;
    }

    public boolean isReadable() { return readable; }
    public boolean isPlaying() { return playing; }
    public String getAlbum() { return album; }
    public Bitmap getCover() { return cover; }
    public BitmapShader getTexture() { return texture; }

    /** Choose which metadata fields make up the single-line music caption. */
    public void configureText(boolean title, boolean artist, boolean albumWanted) {
        if (showTitle == title && showArtist == artist && showAlbum == albumWanted) return;
        showTitle = title;
        showArtist = artist;
        showAlbum = albumWanted;
        rebuildLabel();
        if (invalidate != null) invalidate.run();
    }

    private void rebuildLabel() {
        ArrayList<String> parts = new ArrayList<String>(3);
        if (showTitle && songTitle.length() > 0) parts.add(songTitle);
        if (showArtist && artistName.length() > 0) parts.add(artistName);
        if (showAlbum && albumName.length() > 0) parts.add(albumName);
        String text;
        if (!parts.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) sb.append(" \u00b7 ");
                sb.append(parts.get(i));
            }
            text = sb.toString();
        } else if (songTitle.length() > 0) {
            text = songTitle;
        } else if (artistName.length() > 0) {
            text = artistName;
        } else if (albumName.length() > 0) {
            text = albumName;
        } else {
            text = fallbackLabel;
        }
        album = text.length() > 512 ? text.substring(0, 512) : text;
    }

    public void start() {
        if (active) return;
        active = true;
        readable = true;
        try {
            playing = audio != null && audio.isMusicActive();
        } catch (Throwable ignored) {
            playing = false;
        }
        fallbackLabel = activity.getString(R.string.ctrl_idle);
        rebuildLabel();
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter();
            for (int i = 0; i < META_ACTIONS.length; i++) {
                filter.addAction(META_ACTIONS[i]);
            }
            try {
                activity.registerReceiver(receiver, filter);
                receiverRegistered = true;
            } catch (Throwable ignored) {}
        }
        if (invalidate != null) invalidate.run();
    }

    private void handleBroadcast(Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        readable = true;
        if (action.endsWith("playbackcomplete")) {
            playing = false;
        } else if (intent.hasExtra("playing")) {
            playing = intent.getBooleanExtra("playing", playing);
        } else if (intent.hasExtra("playstate")) {
            playing = intent.getBooleanExtra("playstate", playing);
        } else if (intent.hasExtra("isplaying")) {
            playing = intent.getBooleanExtra("isplaying", playing);
        } else {
            try {
                if (audio != null) playing = audio.isMusicActive();
            } catch (Throwable ignored) {}
        }

        String t = safeExtra(intent, "track");
        if (t.length() == 0) t = safeExtra(intent, "title");
        String ar = safeExtra(intent, "artist");
        String al = safeExtra(intent, "album");
        if (t.length() > 0 || ar.length() > 0 || al.length() > 0) {
            songTitle = cap(t, 256);
            artistName = cap(ar, 256);
            albumName = cap(al, 256);
        }
        rebuildLabel();
        if (invalidate != null) invalidate.run();

        long albumId = intent.getLongExtra("albumId", intent.getLongExtra("album_id", -1L));
        if (albumId > 0L && albumId != lastAlbumId) {
            lastAlbumId = albumId;
            loadAlbumArt(albumId);
        }
    }

    private void loadAlbumArt(final long albumId) {
        if (artworkTask != null) {
            artworkTask.cancel();
            artworkTask = null;
        }
        final int capPx = Compat.LOW_RAM ? 192 : 512;
        artworkTask = AsyncPool.ioToMain(new AsyncPool.Producer<Bitmap>() {
            @Override
            public Bitmap run() {
                try {
                    final Uri uri = ContentUris.withAppendedId(ALBUM_ART_URI, albumId);
                    return IconStore.sampled(capPx, new IconStore.StreamOpener() {
                        @Override
                        public InputStream open() throws Exception {
                            return activity.getContentResolver().openInputStream(uri);
                        }
                    });
                } catch (Throwable t) {
                    return null;
                }
            }
        }, new AsyncPool.Consumer<Bitmap>() {
            @Override
            public void accept(Bitmap image) {
                if (!active) return;
                cover = image;
                texture = image != null ? new BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) : null;
                if (invalidate != null) invalidate.run();
            }
        });
    }

    public void transport(int index) {
        int key;
        if (index == 0) {
            key = KeyEvent.KEYCODE_MEDIA_PREVIOUS;
        } else if (index == 2) {
            key = KeyEvent.KEYCODE_MEDIA_NEXT;
        } else {
            key = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
            playing = !playing;
        }
        long now = SystemClock.uptimeMillis();
        sendMediaButton(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0));
        sendMediaButton(new KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0));
        if (invalidate != null) invalidate.run();
    }

    private void sendMediaButton(KeyEvent event) {
        try {
            Intent down = new Intent(Intent.ACTION_MEDIA_BUTTON);
            down.putExtra(Intent.EXTRA_KEY_EVENT, event);
            activity.sendOrderedBroadcast(down, null);
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    public boolean openPlayer() {
        try {
            Intent i = new Intent(MediaStore.INTENT_ACTION_MUSIC_PLAYER);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
            return true;
        } catch (Throwable ignored) {}
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory("android.intent.category.APP_MUSIC");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
            return true;
        } catch (Throwable ignored) {}
        return false;
    }

    public void stop() {
        active = false;
        if (artworkTask != null) {
            artworkTask.cancel();
            artworkTask = null;
        }
        if (receiverRegistered) {
            try { activity.unregisterReceiver(receiver); } catch (Throwable ignored) {}
            receiverRegistered = false;
        }
        cover = null;
        texture = null;
    }

    private static String safeExtra(Intent intent, String key) {
        try {
            String s = intent.getStringExtra(key);
            return s == null ? "" : s.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String cap(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
