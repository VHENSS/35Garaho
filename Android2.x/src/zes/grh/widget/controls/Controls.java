package zes.grh.widget.controls;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextPaint;
import android.view.View;
import android.view.Window;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.TextView;
import android.widget.Toast;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.settings.Panel;
import zes.grh.ui.settings.Reset;
import zes.grh.widget.WidgetFonts;
import zes.grh.widget.WidgetParts;

/**
 * Full 1:1 music playback & system brightness/volume/mute controls widget tile and settings sheet.
 * Pure API 14-19 implementation using Playback legacy polyfill and MusicLayout/ControlsLayout.
 */
public final class Controls {

    private static final String ELLIPSIS = "\u2026";
    private static final String ACTION_NOTIFICATION_LISTENER_SETTINGS =
        "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS";

    private static final int[] GLYPH_IDS = new int[]{
        R.drawable.ic_brightness_down,
        R.drawable.ic_brightness_up,
        R.drawable.ic_volume_down,
        R.drawable.ic_volume_up,
        R.drawable.ic_volume_mute,
        R.drawable.ic_previous,
        R.drawable.ic_play,
        R.drawable.ic_next,
        R.drawable.ic_pause,
        R.drawable.ic_music
    };

    public final Activity activity;
    public final SharedPreferences prefs;
    public final Runnable invalidate;

    private final AudioManager audio;
    private final int stream = AudioManager.STREAM_MUSIC;
    private final ContentResolver resolver;
    private final Playback playback;
    private final Drawable[] glyphs;
    private final int[] lastColors;
    private final boolean[] hasColor;
    private final RectF coverRect = new RectF();
    private final Matrix transform = new Matrix();
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private float lastWidth = 0f;
    private String fullTitle = "";
    private int shownCount = 0;
    private float shownWidth = 0f;
    private float requestedSize = 0f;
    private boolean muted = false;
    private boolean running = false;
    private float radius = 0f;
    private int compactLayout = MusicLayout.CLASSIC;
    private int expandedLayout = MusicLayout.CLASSIC;
    private int buttonMask = ControlsLayout.ALL;
    private int[] activeButtons = ControlsLayout.ordered(ControlsLayout.ALL);
    private int controlsLayout = ControlsLayout.ROW;
    private Panel popup = null;
    private float tileW = 0f;
    private float tileH = 0f;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefChanges =
        new SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override
            public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                if (key == null
                    || "controls.coverRadius".equals(key)
                    || MusicLayout.MUSIC_LAYOUT_KEY.equals(key)
                    || MusicLayout.MUSIC_LAYOUT_4X2_KEY.equals(key)
                    || MusicLayout.MUSIC_LAYOUT_4X4_KEY.equals(key)
                    || ControlsLayout.CONTROLS_BUTTONS_KEY.equals(key)
                    || ControlsLayout.CONTROLS_LAYOUT_KEY.equals(key)
                    || "controls.showTitle".equals(key)
                    || "controls.showArtist".equals(key)
                    || "controls.showAlbum".equals(key)
                    || key.startsWith("widgets.part.music.")
                    || key.startsWith("widgets.part.controls.")) {
                    readRadius();
                    readLayouts();
                    readControls();
                    readMusicText();
                    notifyInvalidate();
                }
            }
        };

    private final ContentObserver outputChanges = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            if (running) readVolume();
        }
    };

    public Controls(Activity activity, SharedPreferences prefs, Runnable invalidate) {
        this.activity = activity;
        this.prefs = prefs;
        this.invalidate = invalidate;
        this.audio = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
        this.resolver = activity.getContentResolver();
        this.playback = new Playback(activity, this.audio, invalidate);
        this.title.setTextAlign(Paint.Align.CENTER);
        this.glyphs = new Drawable[GLYPH_IDS.length];
        this.lastColors = new int[GLYPH_IDS.length];
        this.hasColor = new boolean[GLYPH_IDS.length];
        for (int i = 0; i < GLYPH_IDS.length; i++) {
            Drawable d = Compat.getDrawable(activity, GLYPH_IDS[i]);
            glyphs[i] = d != null ? d.mutate() : null;
        }
        readLayouts();
        readControls();
    }

    private void notifyInvalidate() {
        if (invalidate != null) invalidate.run();
    }

    private void readRadius() {
        radius = Compat.clamp(prefs.getInt("controls.coverRadius", 0), 0, 50) / 100f;
    }

    /** Per-size layouts; the earlier single MUSIC_LAYOUT_KEY preference is the fallback. */
    private void readLayouts() {
        int legacy = prefs.getInt(MusicLayout.MUSIC_LAYOUT_KEY, MusicLayout.CLASSIC);
        compactLayout = MusicLayout.resolve(prefs.getInt(MusicLayout.MUSIC_LAYOUT_4X2_KEY, MusicLayout.UNSET), legacy);
        expandedLayout = MusicLayout.resolve(prefs.getInt(MusicLayout.MUSIC_LAYOUT_4X4_KEY, MusicLayout.UNSET), legacy);
    }

    /** Visible functions and arrangement of the 4x2 brightness & volume widget. */
    private void readControls() {
        buttonMask = ControlsLayout.mask(prefs.getString(ControlsLayout.CONTROLS_BUTTONS_KEY, null));
        activeButtons = ControlsLayout.ordered(buttonMask);
        controlsLayout = ControlsLayout.layoutOf(prefs.getInt(ControlsLayout.CONTROLS_LAYOUT_KEY, ControlsLayout.ROW));
    }

    private void readMusicText() {
        playback.configureText(
            prefs.getBoolean("controls.showTitle", true),
            prefs.getBoolean("controls.showArtist", false),
            prefs.getBoolean("controls.showAlbum", false)
        );
    }

    private void readVolume() {
        boolean value = false;
        try {
            if (audio != null) {
                value = audio.getStreamVolume(stream) == 0;
            }
        } catch (Throwable ignored) {
            value = false;
        }
        if (muted != value) {
            muted = value;
            notifyInvalidate();
        }
    }

    public void start() {
        if (running) return;
        running = true;
        readRadius();
        readLayouts();
        readControls();
        readMusicText();
        readVolume();
        prefs.registerOnSharedPreferenceChangeListener(prefChanges);
        try {
            resolver.registerContentObserver(Settings.System.CONTENT_URI, true, outputChanges);
        } catch (Throwable ignored) {}
        playback.start();
    }

    public void stop() {
        if (!running) return;
        running = false;
        prefs.unregisterOnSharedPreferenceChangeListener(prefChanges);
        try {
            resolver.unregisterContentObserver(outputChanges);
        } catch (Throwable ignored) {}
        playback.stop();
        brush.setShader(null);
    }

    public void destroy() {
        stop();
        if (popup != null) {
            try { popup.dismiss(); } catch (Throwable ignored) {}
            popup = null;
        }
    }

    private void symbol(Canvas c, int index, float x, float y, float side, int color) {
        if (index < 0 || index >= glyphs.length) return;
        Drawable d = glyphs[index];
        if (d == null) return;
        if (!hasColor[index] || lastColors[index] != color) {
            hasColor[index] = true;
            lastColors[index] = color;
            Compat.setTint(d, color);
        }
        int l = Math.round(x - side * 0.5f);
        int t = Math.round(y - side * 0.5f);
        int s = Math.max(1, Math.round(side));
        d.setBounds(l, t, l + s, t + s);
        d.draw(c);
    }

    private void artwork(Canvas c, float cx, float cy, float side, int ink) {
        artwork(c, cx, cy, side, ink, tileW, tileH);
    }

    private void artwork(Canvas c, float cx, float cy, float side, int ink, float frameW, float frameH) {
        float ax = alignedX("music", "cover", cx, side, frameW);
        if (!WidgetParts.begin(c, prefs, "music", "cover", ax, cy, frameW, frameH)) return;
        float left = ax - side * 0.5f;
        float top = cy - side * 0.5f;
        coverRect.set(left, top, left + side, top + side);
        Bitmap image = playback.getCover();
        BitmapShader shader = playback.getTexture();
        float curve = radius * side;
        if (image == null || image.isRecycled() || shader == null) {
            brush.setColor(ColorMath.setAlphaComponent(ink, 16));
            c.drawRoundRect(coverRect, curve, curve, brush);
            symbol(c, 9, ax, cy, side * 0.49f, ColorMath.setAlphaComponent(ink, 164));
        } else {
            int bw = image.getWidth();
            int bh = image.getHeight();
            float scale = side / Math.max(1, Math.min(bw, bh));
            transform.setScale(scale, scale);
            transform.postTranslate(ax - bw * scale * 0.5f, cy - bh * scale * 0.5f);
            shader.setLocalMatrix(transform);
            brush.setColor(Color.WHITE);
            brush.setShader(shader);
            c.drawRoundRect(coverRect, curve, curve, brush);
            brush.setShader(null);
        }
        c.restore();
    }

    /** Draws the single-line album label, ellipsizing only when its text/size/width changes. */
    private void caption(Canvas c, String rawText, float x, float centerY, float size, float width,
                         Paint.Align align, Typeface font, int ink) {
        String text = rawText != null ? rawText : "";
        float presetLeft;
        if (align == Paint.Align.LEFT) presetLeft = x;
        else if (align == Paint.Align.RIGHT) presetLeft = x - width;
        else presetLeft = x - width * 0.5f;
        float presetRight = presetLeft + width;

        int mode = WidgetParts.align(prefs, "music", "caption");
        Paint.Align chosenAlign;
        if (mode == 1) chosenAlign = Paint.Align.LEFT;
        else if (mode == 2) chosenAlign = Paint.Align.CENTER;
        else if (mode == 3) chosenAlign = Paint.Align.RIGHT;
        else chosenAlign = align;

        boolean keepPreset = mode == 0 || (mode == 1 && align == Paint.Align.LEFT);
        float regionLeft = keepPreset ? presetLeft : tileW * 0.06f;
        float regionRight = keepPreset ? presetRight : tileW * 0.94f;
        float fitWidth = regionRight - regionLeft;

        if (!text.equals(fullTitle) || fitWidth != lastWidth || size != requestedSize
            || font != title.getTypeface() || chosenAlign != title.getTextAlign()) {
            title.setTypeface(font);
            title.setTextSize(size);
            title.setTextAlign(chosenAlign);
            fullTitle = text;
            lastWidth = fitWidth;
            requestedSize = size;
            float full = title.measureText(text);
            if (full > fitWidth && full > 0f) {
                title.setTextSize(size * Compat.clamp(fitWidth / full, 0.72f, 1f));
            }
            shownWidth = title.measureText(text);
            shownCount = text.length();
            if (shownWidth > fitWidth + 0.1f) {
                float dots = title.measureText(ELLIPSIS);
                shownCount = title.breakText(text, true, Math.max(0f, fitWidth - dots), null);
                if (shownCount > 0 && Character.isHighSurrogate(text.charAt(shownCount - 1))) {
                    shownCount--;
                }
                shownWidth = title.measureText(text, 0, shownCount) + dots;
            }
        }
        title.setColor(ink);
        float drawX;
        if (chosenAlign == Paint.Align.LEFT) drawX = regionLeft;
        else if (chosenAlign == Paint.Align.RIGHT) drawX = regionRight;
        else drawX = (regionLeft + regionRight) * 0.5f;

        float visible = shownWidth;
        float anchorX;
        if (chosenAlign == Paint.Align.LEFT) anchorX = drawX + visible * 0.5f;
        else if (chosenAlign == Paint.Align.RIGHT) anchorX = drawX - visible * 0.5f;
        else anchorX = drawX;

        if (!WidgetParts.begin(c, prefs, "music", "caption", anchorX, centerY, tileW, tileH)) return;
        float baseline = centerY - (title.ascent() + title.descent()) * 0.5f;
        if (shownCount == text.length()) {
            c.drawText(text, drawX, baseline, title);
        } else {
            title.setTextAlign(Paint.Align.LEFT);
            float left = anchorX - visible * 0.5f;
            if (shownCount > 0) c.drawText(text, 0, shownCount, left, baseline, title);
            c.drawText(ELLIPSIS, left + title.measureText(text, 0, shownCount), baseline, title);
            title.setTextAlign(chosenAlign);
        }
        c.restore();
    }

    private void transport(Canvas c, float left, float middle, float right, float y,
                           float button, int accent, int ink) {
        partSymbol(c, "prev", 5, left, y, button, ink);
        partSymbol(c, "play", playback.isPlaying() ? 8 : 6, middle, y, button * 1.12f, accent);
        partSymbol(c, "next", 7, right, y, button, ink);
    }

    private float alignedX(String widget, String part, float x, float side, float w) {
        int align = WidgetParts.align(prefs, widget, part);
        if (align == 1) return w * 0.06f + side * 0.5f;
        if (align == 2) return w * 0.5f;
        if (align == 3) return w * 0.94f - side * 0.5f;
        return x;
    }

    private void partSymbol(Canvas c, String part, int index, float x, float y, float side, int color) {
        float ax = alignedX("music", part, x, side, tileW);
        if (!WidgetParts.begin(c, prefs, "music", part, ax, y, tileW, tileH)) return;
        symbol(c, index, ax, y, side, color);
        c.restore();
    }

    private static String controlPart(int id) {
        switch (id) {
            case 0: return "bright_down";
            case 1: return "bright_up";
            case 2: return "vol_down";
            case 3: return "vol_up";
            default: return "mute";
        }
    }

    /** Split layout: a cover on the left and the title/keys on the right (see MusicLayout). */
    private void drawSplit(Canvas c, float w, float h, boolean expanded, int ink, int accent, Typeface font) {
        if (expanded) {
            float side = MusicLayout.Expanded.artSide(w, h);
            artwork(c, MusicLayout.Expanded.artCx(w, h), h * 0.5f, side, ink);
            caption(c, playback.getAlbum(), w * MusicLayout.Expanded.PANEL_LEFT, h * MusicLayout.Expanded.TITLE_Y,
                MusicLayout.Expanded.titleSize(w, h), w * MusicLayout.Expanded.PANEL_WIDTH,
                Paint.Align.LEFT, font, ink);
            float button = MusicLayout.Expanded.keySide(w, h);
            transport(c, w * MusicLayout.Expanded.keyX(0), w * MusicLayout.Expanded.keyX(1),
                w * MusicLayout.Expanded.keyX(2), h * MusicLayout.Expanded.CONTROL_Y, button, accent, ink);
            return;
        }
        float side = MusicLayout.Compact.artSide(w, h);
        artwork(c, MusicLayout.Compact.artCx(w, h), h * 0.5f, side, ink);
        caption(c, playback.getAlbum(), MusicLayout.Compact.titleLeft(w, h), h * 0.5f,
            MusicLayout.Compact.titleSize(w, h), MusicLayout.Compact.titleWidth(w, h),
            Paint.Align.LEFT, font, ink);
        float button = MusicLayout.Compact.keySide(w, h);
        transport(c, w * MusicLayout.Compact.keyX(0), w * MusicLayout.Compact.keyX(1),
            w * MusicLayout.Compact.keyX(2), h * 0.5f, button, accent, ink);
    }

    public void draw(String type, Canvas c, float w, float h, boolean expanded, int ink, int accent, Typeface font) {
        if (w <= 0f || h <= 0f) return;
        tileW = w;
        tileH = h;
        if ("controls".equals(type)) {
            int layout = controlsLayout;
            int[] active = activeButtons;
            int n = active.length;
            float side = ControlsLayout.side(w, h, layout);
            for (int p = 0; p < n; p++) {
                int id = active[p];
                float cx = ControlsLayout.x(p, n, layout, w);
                float cy = ControlsLayout.y(p, n, layout, h);
                String part = controlPart(id);
                float ax = alignedX("controls", part, cx, side, w);
                if (!WidgetParts.begin(c, prefs, "controls", part, ax, cy, w, h)) continue;
                if (id == 4 && muted) {
                    brush.setColor(ColorMath.setAlphaComponent(accent, 34));
                    c.drawCircle(ax, cy, side * 0.76f, brush);
                }
                symbol(c, id, ax, cy, side, (id == 4 && muted) ? accent : ink);
                c.restore();
            }
            return;
        }
        if (!"music".equals(type)) return;
        Typeface captionFont = WidgetFonts.resolve(prefs, "music", "caption", font);
        int layout = expanded ? expandedLayout : compactLayout;
        if (layout == MusicLayout.SPLIT) {
            drawSplit(c, w, h, expanded, ink, accent, captionFont);
            return;
        }
        if (expanded) {
            artwork(c, w * 0.5f, h * 0.322f, Math.min(w * 0.79f, h * 0.535f), ink);
        }
        float size = Math.min(w * 0.083f, h * (expanded ? 0.079f : 0.177f));
        float width = w * 0.89f;
        caption(c, playback.getAlbum(), w * 0.5f, h * (expanded ? 0.693f : 0.265f), size, width,
            Paint.Align.CENTER, captionFont, ink);
        float y = h * (expanded ? 0.862f : 0.687f);
        float button = Math.min(w * 0.123f, h * (expanded ? 0.14f : 0.259f));
        transport(c, w * 0.21f, w * 0.5f, w * 0.79f, y, button, accent, ink);
    }

    public void click(String type, float x, float y, boolean expanded) {
        try {
            if ("music".equals(type)) {
                int layout = expanded ? expandedLayout : compactLayout;
                int zone = MusicLayout.hit(x, y, expanded, layout);
                if (zone == MusicLayout.OPEN) {
                    if (!playback.openPlayer()) settings();
                } else {
                    playback.transport(zone);
                }
            } else if ("controls".equals(type)) {
                int[] active = activeButtons;
                int pos = ControlsLayout.hit(x, y, active.length, controlsLayout);
                if (pos >= 0) {
                    switch (active[pos]) {
                        case 0: adjustBrightness(-16); break;
                        case 1: adjustBrightness(16); break;
                        case 2: changeVolume(AudioManager.ADJUST_LOWER); break;
                        case 3: changeVolume(AudioManager.ADJUST_RAISE); break;
                        default: changeVolume(AudioManager.ADJUST_SAME); break;
                    }
                }
            }
        } catch (Throwable ignored) {
            unavailable();
        }
    }

    private void changeVolume(int direction) {
        if (audio == null) {
            unavailable();
            return;
        }
        if (direction != AudioManager.ADJUST_SAME) {
            audio.adjustStreamVolume(stream, direction, AudioManager.FLAG_SHOW_UI);
        } else {
            int current = audio.getStreamVolume(stream);
            int max = Math.max(1, audio.getStreamMaxVolume(stream));
            int last = Compat.clamp(prefs.getInt("controls.lastVolume", max / 3), 1, max);
            if (current > 0) {
                Compat.applyPrefs(prefs.edit().putInt("controls.lastVolume", current));
            }
            audio.setStreamVolume(stream, current == 0 ? last : 0, AudioManager.FLAG_SHOW_UI);
        }
        readVolume();
    }

    private boolean canAdjust() {
        try {
            return activity.checkCallingOrSelfPermission(Manifest.permission.WRITE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void applyBrightnessLevel(int delta, boolean automatic) {
        try {
            int level = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128);
            if (automatic) {
                if (!Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)) {
                    throw new IllegalStateException("Cannot switch brightness mode");
                }
            }
            if (!Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS,
                Compat.clamp(level + delta, 8, 255))) {
                throw new IllegalStateException("Cannot set brightness");
            }
        } catch (Throwable ignored) {
            unavailable();
        }
    }

    private void adjustBrightness(final int delta) {
        if (!canAdjust()) {
            settings();
            return;
        }
        final boolean automatic = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
        if (!automatic) {
            applyBrightnessLevel(delta, false);
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(activity)
            .setMessage(R.string.ctrl_auto)
            .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int which) {
                    applyBrightnessLevel(delta, true);
                }
            })
            .setNegativeButton(android.R.string.cancel, null)
            .create();
        CompatDialogChrome.show(dialog);
        Window w = dialog.getWindow();
        if (w != null) {
            View decor = w.getDecorView();
            if (decor != null) FontManager.bind(decor);
        }
    }

    private void unavailable() {
        Toast.makeText(activity, R.string.ctrl_denied, Toast.LENGTH_SHORT).show();
    }

    private void navigate(Intent primary, String fallback) {
        try {
            activity.startActivity(primary);
        } catch (Throwable t1) {
            try {
                activity.startActivity(new Intent(fallback));
            } catch (Throwable t2) {
                unavailable();
            }
        }
    }

    private String statusText(int id, boolean granted) {
        String base = activity.getString(id);
        return granted ? (base + "   \u00b7   " + activity.getString(R.string.ctrl_enabled)) : base;
    }

    private static int levelButtonLabel(int index) {
        switch (index) {
            case 0: return R.string.ctrl_level_bright_down;
            case 1: return R.string.ctrl_level_bright_up;
            case 2: return R.string.ctrl_level_volume_down;
            case 3: return R.string.ctrl_level_volume_up;
            default: return R.string.ctrl_level_mute;
        }
    }

    public void settings() {
        if (Compat.isActivityGone(activity)) return;
        if (!(activity instanceof Home)) return;
        Home home = (Home) activity;
        if (popup != null) {
            try { popup.dismiss(); } catch (Throwable ignored) {}
        }
        final Panel panel = new Panel(home, activity.getString(R.string.ctrl_settings));
        popup = panel;
        panel.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                if (popup == panel) popup = null;
            }
        });

        final View sample = new View(activity) {
            @Override
            protected void onDraw(Canvas canvas) {
                artwork(canvas, getWidth() * 0.5f, getHeight() * 0.5f, getHeight() * 0.94f,
                    panel.ink, getWidth(), getHeight());
            }
        };
        panel.column().addView(sample, -1, panel.dp(105));
        panel.slider(activity.getString(R.string.ctrl_album_radius), "controls.coverRadius", 0, 0, 50, "%",
            new Runnable() {
                @Override
                public void run() {
                    readRadius();
                    sample.invalidate();
                    notifyInvalidate();
                }
            });

        panel.section(activity.getString(R.string.ctrl_music_text));
        panel.note(activity.getString(R.string.ctrl_music_text_hint));
        Runnable onMusicTextChange = new Runnable() {
            @Override
            public void run() {
                readMusicText();
                notifyInvalidate();
            }
        };
        panel.toggle(R.string.ctrl_music_text_title, "controls.showTitle", true, onMusicTextChange);
        panel.toggle(R.string.ctrl_music_text_artist, "controls.showArtist", false, onMusicTextChange);
        panel.toggle(R.string.ctrl_music_text_album, "controls.showAlbum", false, onMusicTextChange);

        panel.section(activity.getString(R.string.ctrl_layout));
        panel.note(activity.getString(R.string.ctrl_layout_memory));
        panel.note(activity.getString(R.string.ctrl_layout_size));
        final TextView[] sizeLabels = new TextView[2];
        final TextView[] layoutLabels = new TextView[2];
        final TextView[] layoutForHolder = new TextView[1];
        final boolean[] editExpanded = new boolean[]{false};
        final Runnable paintLayout = new Runnable() {
            @Override
            public void run() {
                boolean exp = editExpanded[0];
                if (sizeLabels[0] != null) {
                    sizeLabels[0].setText((exp ? "" : "\u2713    ") + activity.getString(R.string.ctrl_layout_4x2));
                }
                if (sizeLabels[1] != null) {
                    sizeLabels[1].setText((exp ? "\u2713    " : "") + activity.getString(R.string.ctrl_layout_4x4));
                }
                if (layoutForHolder[0] != null) {
                    layoutForHolder[0].setText(activity.getString(
                        R.string.ctrl_layout_for,
                        activity.getString(exp ? R.string.ctrl_layout_4x4 : R.string.ctrl_layout_4x2)
                    ));
                }
                int current = exp ? expandedLayout : compactLayout;
                if (layoutLabels[0] != null) {
                    layoutLabels[0].setText(
                        (current == MusicLayout.CLASSIC ? "\u2713    " : "")
                            + activity.getString(R.string.ctrl_layout_classic)
                    );
                }
                if (layoutLabels[1] != null) {
                    layoutLabels[1].setText(
                        (current == MusicLayout.SPLIT ? "\u2713    " : "")
                            + activity.getString(R.string.ctrl_layout_split)
                    );
                }
            }
        };
        for (int i = 0; i <= 1; i++) {
            final int sizeIdx = i;
            sizeLabels[i] = panel.row("", 0, false, new Runnable() {
                @Override
                public void run() {
                    editExpanded[0] = (sizeIdx == 1);
                    paintLayout.run();
                }
            });
        }
        layoutForHolder[0] = panel.text("", 15f);
        for (int i = 0; i <= 1; i++) {
            final int modeIdx = i;
            layoutLabels[i] = panel.row("", 0, false, new Runnable() {
                @Override
                public void run() {
                    boolean exp = editExpanded[0];
                    Compat.applyPrefs(prefs.edit().putInt(MusicLayout.musicLayoutKey(exp), modeIdx));
                    if (exp) expandedLayout = MusicLayout.mode(modeIdx);
                    else compactLayout = MusicLayout.mode(modeIdx);
                    paintLayout.run();
                    notifyInvalidate();
                }
            });
            panel.note(activity.getString(i == 0 ? R.string.ctrl_layout_classic_info : R.string.ctrl_layout_split_info));
        }
        paintLayout.run();
        panel.note(activity.getString(R.string.ctrl_layout_hint));

        panel.row(statusText(R.string.ctrl_media, playback.isReadable()), R.drawable.ic_music, true, new Runnable() {
            @Override
            public void run() {
                navigate(new Intent(ACTION_NOTIFICATION_LISTENER_SETTINGS), Settings.ACTION_SECURITY_SETTINGS);
            }
        });
        panel.note(activity.getString(R.string.ctrl_media_info));

        panel.row(statusText(R.string.ctrl_brightness, canAdjust()), R.drawable.ic_brightness_up, true, new Runnable() {
            @Override
            public void run() {
                navigate(new Intent(Settings.ACTION_DISPLAY_SETTINGS), Settings.ACTION_DISPLAY_SETTINGS);
            }
        });
        panel.note(activity.getString(R.string.ctrl_brightness_info));

        panel.section(activity.getString(R.string.ctrl_level_layout));
        panel.note(activity.getString(R.string.ctrl_level_layout_hint));
        final TextView[] levelLayoutLabels = new TextView[3];
        final Runnable paintLevelLayout = new Runnable() {
            @Override
            public void run() {
                if (levelLayoutLabels[0] != null) {
                    levelLayoutLabels[0].setText(
                        (controlsLayout == ControlsLayout.ROW ? "\u2713    " : "")
                            + activity.getString(R.string.ctrl_level_layout_row)
                    );
                }
                if (levelLayoutLabels[1] != null) {
                    levelLayoutLabels[1].setText(
                        (controlsLayout == ControlsLayout.GRID ? "\u2713    " : "")
                            + activity.getString(R.string.ctrl_level_layout_grid)
                    );
                }
                if (levelLayoutLabels[2] != null) {
                    levelLayoutLabels[2].setText(
                        (controlsLayout == ControlsLayout.COMPACT ? "\u2713    " : "")
                            + activity.getString(R.string.ctrl_level_layout_compact)
                    );
                }
            }
        };
        for (int i = 0; i <= 2; i++) {
            final int layoutIdx = i;
            levelLayoutLabels[i] = panel.row("", 0, false, new Runnable() {
                @Override
                public void run() {
                    Compat.applyPrefs(prefs.edit().putInt(ControlsLayout.CONTROLS_LAYOUT_KEY, layoutIdx));
                    controlsLayout = ControlsLayout.layoutOf(layoutIdx);
                    paintLevelLayout.run();
                    notifyInvalidate();
                }
            });
        }
        paintLevelLayout.run();

        panel.section(activity.getString(R.string.ctrl_level_buttons));
        panel.note(activity.getString(R.string.ctrl_level_buttons_hint));
        final boolean[] reverting = new boolean[]{false};
        for (int i = 0; i <= 4; i++) {
            final int btnIdx = i;
            final CheckBox cb = new CheckBox(activity);
            cb.setText(activity.getString(levelButtonLabel(i)));
            cb.setTypeface(FontManager.current);
            cb.setTextColor(panel.ink);
            cb.setTextSize(16f);
            cb.setMinHeight(panel.dp(50));
            cb.setPadding(panel.dp(10), 0, panel.dp(10), 0);
            cb.setChecked((buttonMask & (1 << i)) != 0);
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean checked) {
                    if (reverting[0]) return;
                    int bit = 1 << btnIdx;
                    int next = checked ? (buttonMask | bit) : (buttonMask & ~bit);
                    if (next == 0) {
                        reverting[0] = true;
                        Toast.makeText(activity, R.string.ctrl_level_keep_one, Toast.LENGTH_SHORT).show();
                        cb.setChecked(true);
                        reverting[0] = false;
                    } else {
                        buttonMask = next;
                        activeButtons = ControlsLayout.ordered(next);
                        Compat.applyPrefs(
                            prefs.edit().putString(ControlsLayout.CONTROLS_BUTTONS_KEY, ControlsLayout.encode(next))
                        );
                        notifyInvalidate();
                    }
                }
            });
            panel.column().addView(cb, -1, -2);
        }

        panel.row(activity.getString(R.string.reset_default), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(activity, Reset.Group.MEDIA, new Runnable() {
                    @Override
                    public void run() {
                        panel.dismiss();
                    }
                });
            }
        });
        panel.show();
    }
}
