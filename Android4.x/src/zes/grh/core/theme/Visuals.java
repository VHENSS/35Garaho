package zes.grh.core.theme;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import zes.grh.compat.LitePair;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import org.json.JSONObject;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.icon.IconStore;

/** Coordinates main-thread drawing with immutable backgrounds and icon assets prepared on IO. */
public final class Visuals {
    private static final Relief[] EMPTY_RELIEFS = new Relief[0];

    private static final Comparator<LitePair<Integer, Integer>> SIZE_COMPARATOR =
            new Comparator<LitePair<Integer, Integer>>() {
                @Override
                public int compare(LitePair<Integer, Integer> a, LitePair<Integer, Integer> b) {
                    int cmp = a.first.intValue() - b.first.intValue();
                    if (cmp != 0) return cmp;
                    return a.second.intValue() - b.second.intValue();
                }
            };

    private static final class PreparedAssets {
        final Backdrop wall;
        final Relief[] stamps;

        PreparedAssets(Backdrop wall, Relief[] stamps) {
            this.wall = wall;
            this.stamps = stamps;
        }
    }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Runnable changed;
    private final float density;
    private Material material;
    private final IconStore icons;
    private final IconShadows iconShadows;
    private VisualEditor editor;

    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stamp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF display = new RectF();
    private final RectF dest = new RectF();
    private final Matrix shaderMatrix = new Matrix();

    private Bitmap image = null;
    // Home "Auto" ink follows the sampled wallpaper brightness.
    private boolean autoInkValid = false;
    private Material autoInkMaterial = null;
    private Bitmap autoInkImage = null;
    private int autoInkValue = 0;
    /** Whether the resolved Home Auto ink needs the subtle readability shadow. */
    private boolean autoTextShadow = false;
    private Relief[] reliefs = EMPTY_RELIEFS;
    private AsyncPool.Task job = null;
    private int prepareGen = 0;
    private List<LitePair<Integer, Integer>> prepared = null;
    private boolean queued = false;
    private Boolean showingWallpaper = null;
    private boolean wallpaperReceiverRegistered = false;
    private volatile boolean active = true;

    private final Runnable notifyFrameAction = new Runnable() {
        @Override
        public void run() {
            notifyFrame();
        }
    };

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            queued = false;
            if (active && !activity.isFinishing() && changed != null) {
                changed.run();
            }
        }
    };

    private final Runnable delayedColors = new Runnable() {
        @Override
        public void run() {
            if (active) refreshColors();
        }
    };

    private final BroadcastReceiver wallpaperUpdates = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!active) return;
            // The system wallpaper changed: drop Modern's cached luminance sample so the
            // Auto ink is re-resolved against the new wallpaper.
            ModernWallpaperTone.invalidate();
            autoInkValid = false;
            if (material.source == 1 && material.blur) refreshMaterials();
            scheduleColors();
        }
    };

    private final ComponentCallbacks componentChanges = new ComponentCallbacks() {
        @Override
        public void onConfigurationChanged(Configuration newConfig) {
            scheduleColors();
        }

        @Override
        public void onLowMemory() {
            trim();
        }
    };

    @SuppressWarnings("deprecation")
    public Visuals(Activity activity, SharedPreferences prefs, Runnable changed) {
        this.activity = activity;
        this.prefs = prefs;
        this.changed = changed;
        this.density = activity.getResources().getDisplayMetrics().density;
        this.material = new Material(prefs, density, activity);
        this.icons = new IconStore(activity.getApplicationContext(), prefs, notifyFrameAction);
        this.iconShadows = new IconShadows(notifyFrameAction);

        Compat.registerComponentCallbacks(activity.getApplicationContext(), componentChanges);
        // ACTION_WALLPAPER_CHANGED is API 1; system wallpapers are read through Context.getWallpaper().
        try {
            activity.registerReceiver(wallpaperUpdates, new IntentFilter(Intent.ACTION_WALLPAPER_CHANGED));
            wallpaperReceiverRegistered = true;
        } catch (Throwable ignored) {}
        syncIconShadow();
        updateWindow();
    }

    private VisualEditor getEditor() {
        if (editor == null) {
            editor = new VisualEditor(activity, prefs, this, icons);
        }
        return editor;
    }

    private void scheduleColors() {
        if (!active) return;
        // A wallpaper/config change can keep the same Material or image identity,
        // so invalidate the sampled tone and Auto ink cache explicitly.
        ModernWallpaperTone.invalidate();
        autoInkValid = false;
        if (new Material(prefs, density, activity).dark != material.dark) {
            AsyncPool.removeMain(delayedColors);
            update(false, true);
            if (editor != null) editor.colorsChanged();
            return;
        }
        if (material.palette == null) return;
        AsyncPool.removeMain(delayedColors);
        refreshColors();
        // The wallpaper event may precede the new resource overlay.
        AsyncPool.postMainDelayed(delayedColors, 650L);
    }

    private void refreshColors() {
        if (!active) return;
        Material updated = new Material(prefs, density, activity);
        if (updated.dark != material.dark) {
            // Follow-system night mode changes while the launcher is paused. Adopt the
            // new material now; the following prepare() rebuilds backdrop and reliefs.
            material = updated;
            syncIconShadow();
            updateWindow();
            prepared = null;
            if (editor != null) editor.colorsChanged();
            return;
        }
        DynamicColors old = material.palette;
        if (old == null) return;
        if (updated.palette != null && updated.palette.equals(old)) return;
        material = updated;
        syncIconShadow();
        notifyFrame();
        if (editor != null) editor.colorsChanged();
    }

    private void syncIconShadow() {
        Material m = material;
        iconShadows.configure(
                m.iconShadow,
                m.iconShadowIntensity,
                m.iconShadowOffset,
                m.iconShadowSoft,
                m.iconShadowAngle
        );
    }

    public DynamicColors getColors() { return material.palette; }
    public Material getMaterial() { return material; }
    public IconStore getIcons() { return icons; }
    public int getInk() { return material.ink; }
    public int getAccent() { return material.accent; }
    /** Opaque sheet colour for dialogs/drawer; Modern matches its resolved ink polarity. */
    public int getSurface() { return material.modern ? material.modernSurface : Material.rgb(material.face); }
    /** Modern material: transparent tiles on the wallpaper with a clean accent focus ring. */
    public boolean isModern() { return material.modern; }
    public int getTheme() { return material.theme; }
    /**
     * Resolved Home label text colour. When "theme default" Home text is selected over a
     * wallpaper, computes an auto-contrast ink from the sampled backdrop brightness so light
     * and dark wallpapers stay readable. Solid surfaces and custom Home RGB use Material rules.
     */
    public int getTextInk() {
        int mode = prefs.getInt(TextColorPolicy.KEY_HOME_MODE, TextColorPolicy.MODE_THEME_DEFAULT);
        if (TextColorPolicy.isCustom(mode) || material.palette != null || material.source == 0) {
            autoTextShadow = autoShadowForInk(material.homeTextInk);
            return material.homeTextInk;
        }
        // Glass labels sit on the frosted glass face, not the raw wallpaper image behind it.
        // Sampling an ocean photo made light Glass pick white on pale glass; use Glass face ink.
        if (material.glass) {
            int ink = material.dark ? material.ink : 0xFF22282F;
            autoTextShadow = autoShadowForInk(ink);
            autoInkValue = ink;
            autoInkMaterial = material;
            autoInkImage = image;
            autoInkValid = true;
            return ink;
        }
        // Opaque Flat tiles carry the labels; use their tile ink (Dark on light Flat) rather
        // than sampling a dark wallpaper behind white tiles. Translucent tiles follow wallpaper.
        if (material.theme == ThemePolicy.FLAT && prefs.getInt("visual.alpha", 100) >= 100
                && flatTilesAreOpaque()) {
            // Also drop any old sampled cache so a later per-tile opacity change re-samples
            // immediately instead of reusing a stale Auto ink until restart.
            autoInkValid = false;
            autoTextShadow = autoShadowForInk(material.ink);
            return material.ink;
        }
        if (autoInkValid && autoInkMaterial == material && autoInkImage == image) {
            autoTextShadow = autoShadowForInk(autoInkValue);
            return autoInkValue;
        }
        int bg = autoBackdropColor();
        int ink = bg == Integer.MIN_VALUE ? material.homeTextInk
                : LockScreenInkPolicy.chooseInk(bg, autoBackdropMask());
        autoTextShadow = autoShadowForInk(ink);
        autoInkValue = ink;
        autoInkMaterial = material;
        autoInkImage = image;
        autoInkValid = true;
        return ink;
    }

    /**
     * Auto / theme-default Home labels over a wallpaper get a subtle readability shadow
     * when the chosen ink is light; custom RGB and solid surfaces stay shadow-free.
     */
    private boolean autoShadowForInk(int ink) {
        int mode = prefs.getInt(TextColorPolicy.KEY_HOME_MODE, TextColorPolicy.MODE_THEME_DEFAULT);
        return !TextColorPolicy.isCustom(mode) && material.source != 0
                && ColorMath.calculateLuminance(ink) >= 0.4;
    }

    /** Whether Home labels currently need the subtle Auto readability shadow. */
    public boolean getTextAutoShadow() {
        getTextInk();
        return autoTextShadow;
    }

    /** Any value < 100 in a tileId->opacity JSON map. Explicit 100 entries are opaque. */
    private boolean anyOpacityBelow100(String raw) {
        if (raw == null || raw.length() == 0 || "{}".equals(raw)) return false;
        try {
            JSONObject o = new JSONObject(raw);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                int v = o.optInt(it.next(), 100);
                if (v >= 0 && v < 100) return true;
            }
            return false;
        } catch (Exception e) {
            return true; // malformed old value: stay conservative and sample the backdrop
        }
    }

    private boolean anyTileBgOpacityBelow100(String raw) {
        if (raw == null || raw.length() == 0 || "{}".equals(raw)) return false;
        try {
            JSONObject o = new JSONObject(raw);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                JSONObject child = o.optJSONObject(it.next());
                if (child != null && child.has("bgOpacity")
                        && child.optInt("bgOpacity", 100) >= 0 && child.optInt("bgOpacity", 100) < 100) return true;
            }
            return false;
        } catch (Exception e) {
            return true;
        }
    }

    /** True when no Flat tile/layer override lowers any tile below 100% opacity. */
    private boolean flatTilesAreOpaque() {
        if (prefs.getInt("tile.bgOpacity", 100) < 100) return false;
        if (anyOpacityBelow100(prefs.getString("tile.opacity", "{}"))) return false;
        return !anyTileBgOpacityBelow100(prefs.getString("tile.layerOverrides", "{}"));
    }

    /** 8x8 average of the prepared wallpaper bitmap (or a coarse system-wallpaper tone). */
    private int autoBackdropColor() {
        Bitmap bmp = (image != null && !image.isRecycled()) ? image : null;
        if (bmp != null) {
            int w = bmp.getWidth(), h = bmp.getHeight();
            if (w <= 0 || h <= 0) return Integer.MIN_VALUE;
            int[] px = new int[64];
            int i = 0;
            for (int yy = 0; yy < 8; yy++) for (int xx = 0; xx < 8; xx++) {
                int x = (int) ((xx + 0.5f) * w / 8f);
                int y = (int) ((yy + 0.5f) * h / 8f);
                if (x >= w) x = w - 1;
                if (y >= h) y = h - 1;
                px[i++] = bmp.getPixel(x, y);
            }
            return LockScreenInkPolicy.averageColor(px);
        }
        if (material.source == 1) {
            return ModernWallpaperTone.isLight(activity) ? 0xFFE7EAED : 0xFF1E2328;
        }
        if (material.source == 2) return Integer.MIN_VALUE; // bitmap not prepared yet
        return material.flatBackground;
    }

    /** The only translucent overlays Legacy background() adds over the raw source. */
    private int autoBackdropMask() {
        if (material.source == 1 && material.dark && material.palette == null) return 0x8C000000;
        if (material.source == 2 && material.wallDim > 0) return (material.wallDim * 255 / 100) << 24;
        return 0;
    }
    /** Resolved App Drawer text colour (follows Home or independent drawer RGB). */
    public int getDrawerTextInk() { return material.drawerTextInk; }
    public boolean getLabels() { return material.labels; }
    public float getIconScale() { return material.scale; }
    public float getLabelSp() { return material.labelSp; }
    public float getRadius() { return material.radius; }
    public boolean isGlass() { return material.glass; }
    public boolean isDark() { return material.dark; }
    /** Opaque solid backdrop for this theme; ignores wallpaper images and glass blur. */
    public int getFlatBackground() { return material.flatBackground; }

    private void notifyFrame() {
        if (!queued && active) {
            queued = true;
            Compat.postOnAnimation(activity.getWindow().getDecorView(), refresh);
        }
    }

    private void updateWindow() {
        boolean show = (material.source == 1);
        int flag = WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER;
        if (showingWallpaper == null || showingWallpaper.booleanValue() != show) {
            activity.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            if (show) {
                activity.getWindow().addFlags(flag);
            } else {
                activity.getWindow().clearFlags(flag);
            }
            showingWallpaper = Boolean.valueOf(show);
        }
    }

    public void prepare(final int w, final int h, List<LitePair<Integer, Integer>> sizes) {
        if (w <= 0 || h <= 0 || !active) return;
        // Also refresh on resume, including overlays changed while our process was cached.
        refreshColors();
        final Material m = material;
        // Retain the actual geometry even while flat. A theme switch can happen without a layout pass.
        LinkedHashSet<LitePair<Integer, Integer>> unique = new LinkedHashSet<LitePair<Integer, Integer>>();
        if (sizes != null) {
            for (int i = 0; i < sizes.size() && unique.size() < 8; i++) {
                LitePair<Integer, Integer> pair = sizes.get(i);
                if (pair != null && pair.first != null && pair.second != null
                        && pair.first.intValue() > 0 && pair.second.intValue() > 0) {
                    unique.add(pair);
                }
            }
        }
        final ArrayList<LitePair<Integer, Integer>> targets = new ArrayList<LitePair<Integer, Integer>>(unique);
        Collections.sort(targets, SIZE_COMPARATOR);

        if (image != null && image.isRecycled()) {
            image = null;
            brush.setShader(null);
            prepared = null;
        }
        if (w == (int) display.width() && h == (int) display.height() && targets.equals(prepared)) {
            return;
        }
        display.set(0f, 0f, (float) w, (float) h);
        prepared = targets;
        if (job != null) {
            job.cancel();
            job = null;
        }
        if (m.flat && m.source != 2) return;

        final Context appContext = activity.getApplicationContext();
        final int myGen = ++prepareGen;
        job = AsyncPool.ioToMain(
                new AsyncPool.Producer<PreparedAssets>() {
                    @Override
                    public PreparedAssets run() {
                        Backdrop built = null;
                        try {
                            built = Backdrop.create(appContext, m, w, h);
                        } catch (Throwable ignored) {}
                        Relief[] stamps;
                        if (m.flat) {
                            stamps = EMPTY_RELIEFS;
                        } else {
                            ArrayList<Relief> list = new ArrayList<Relief>(targets.size());
                            for (int i = 0; i < targets.size(); i++) {
                                if (!active || prepareGen != myGen || Thread.currentThread().isInterrupted()) {
                                    return null;
                                }
                                LitePair<Integer, Integer> sz = targets.get(i);
                                try {
                                    Relief r = Relief.create(m, sz.first.intValue(), sz.second.intValue());
                                    if (r != null) list.add(r);
                                } catch (Throwable ignored) {}
                            }
                            stamps = list.toArray(new Relief[list.size()]);
                        }
                        return new PreparedAssets(built, stamps);
                    }
                },
                new AsyncPool.Consumer<PreparedAssets>() {
                    @Override
                    public void accept(PreparedAssets result) {
                        if (!active || prepareGen != myGen || result == null) return;
                        image = (result.wall != null) ? result.wall.wall : null;
                        Bitmap blurred = (result.wall != null) ? result.wall.blurred : null;
                        if (blurred != null && !blurred.isRecycled()
                                && blurred.getWidth() > 0 && blurred.getHeight() > 0) {
                            BitmapShader shader = new BitmapShader(blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                            shaderMatrix.reset();
                            shaderMatrix.setScale(
                                    (float) w / (float) blurred.getWidth(),
                                    (float) h / (float) blurred.getHeight());
                            shader.setLocalMatrix(shaderMatrix);
                            brush.setShader(shader);
                        } else {
                            brush.setShader(null);
                        }
                        reliefs = (result.stamps != null) ? result.stamps : EMPTY_RELIEFS;
                        notifyFrame();
                    }
                });
    }

    /** Zero-allocation background pass. */
    public void background(Canvas c) {
        Material m = material;
        Bitmap wall = (image != null && !image.isRecycled()) ? image : null;
        if (wall != null) {
            c.drawBitmap(wall, null, display, stamp);
        } else if (m.source != 1) {
            c.drawColor(m.base);
        }
        if (m.source != 0 && m.palette != null) {
            c.drawColor(m.palette.wallpaperTint);
        }
        // Non-dynamic system wallpapers stay behind the window, so darken them with a
        // translucent scrim. Dynamic palettes already supply a dark wallpaperTint.
        if (m.source == 1 && m.dark && m.palette == null) {
            c.drawColor(0x8C000000);
        }
        // Optional black overlay for a custom background image (never solid/default).
        if (wall != null && m.source == 2 && m.wallDim > 0) {
            c.drawColor((m.wallDim * 255 / 100) << 24);
        }
    }

    public void tile(Canvas c, RectF rect, boolean pressed) {
        tile(c, rect, pressed, null);
    }

    /** Zero-allocation tile surface pass (Flat, Neumorphism, Glassmorphism, Dynamic). */
    public void tile(Canvas c, RectF rect, boolean pressed, Integer alphaOverride) {
        Material m = material;
        float w = rect.width();
        float h = rect.height();
        if (w <= 0f || h <= 0f) return;
        // Background opacity 0% skips fill, border, shadow, relief, and glass blur completely.
        if (alphaOverride != null && alphaOverride.intValue() <= 0) return;
        float r = m.round(w, h);
        Integer eff = alphaOverride != null ? Integer.valueOf(Compat.clamp(alphaOverride.intValue(), 0, 100)) : null;
        if (!m.flat) {
            int rw = Math.round(w);
            int rh = Math.round(h);
            Relief[] currentReliefs = reliefs;
            for (int i = 0; i < currentReliefs.length; i++) {
                Relief asset = currentReliefs[i];
                if (asset.fits(rw, rh)) {
                    if (eff != null) {
                        int old = stamp.getAlpha();
                        stamp.setAlpha(eff.intValue() * 255 / 100);
                        asset.draw(c, rect, pressed, dest, stamp);
                        stamp.setAlpha(old);
                    } else {
                        asset.draw(c, rect, pressed, dest, stamp);
                    }
                    if (!m.glass) return;
                    break;
                }
            }
        }
        if (m.glass && brush.getShader() != null) {
            int dim = (m.source == 2) ? m.wallDim : 0;
            float scaleF = (eff != null ? eff.intValue() : 100) / 100f;
            if (dim > 0 || eff != null) {
                int old = brush.getAlpha();
                brush.setAlpha(Compat.clamp(Math.round(old * ((100 - dim) / 100f) * scaleF), 0, 255));
                c.drawRoundRect(rect, r, r, brush);
                brush.setAlpha(old);
            } else {
                c.drawRoundRect(rect, r, r, brush);
            }
        }
        if (eff != null) {
            tint.setColor(ColorMath.setAlphaComponent(m.face, eff.intValue() * 255 / 100));
        } else {
            tint.setColor(m.face);
        }
        c.drawRoundRect(rect, r, r, tint);
        if (pressed) {
            int pressColor;
            if (m.palette != null) {
                pressColor = (m.accent & 0x00ffffff) | 0x0c000000;
            } else if (m.ink == Material.rgb(0xF3F5F8)) {
                pressColor = 0x20ffffff;
            } else {
                pressColor = 0x11000000;
            }
            tint.setColor(pressColor);
            c.drawRoundRect(rect, r, r, tint);
        }
    }

    public Bitmap icon(ComponentName component) { return icons.get(component); }
    public Bitmap glyphIcon(String id) { return icons.glyph(id); }
    public void editGlyph(String id) { getEditor().editGlyph(id); }

    /** Draws the cached soft silhouette behind an app icon on top of its tile. */
    public void drawIconShadow(Canvas c, Bitmap icon, RectF bounds) {
        if (!material.iconShadow) return;
        iconShadows.draw(c, icon, bounds);
    }

    /** Blocking hue-bucket classifier (call from an IO worker thread). */
    public int colorGroup(ComponentName component) { return icons.colorGroup(component); }

    public void clearIcons() { icons.clear(); }
    public void themeSettings() { themeSettings(null); }
    public void themeSettings(LinearLayout host) { getEditor().themeSettings(host); }
    public void iconSettings() { iconSettings(null); }
    public void iconSettings(LinearLayout host) { getEditor().iconSettings(host); }
    public void editIcon(ComponentName component) { getEditor().editIcon(component); }
    public void result(int code, Uri uri) { getEditor().result(code, uri); }

    private void releaseSurfaces() {
        prepareGen++;
        if (job != null) {
            job.cancel();
            job = null;
        }
        image = null;
        brush.setShader(null);
        prepared = null;
        reliefs = EMPTY_RELIEFS;
    }

    private void refreshMaterials() {
        List<LitePair<Integer, Integer>> sizes = prepared;
        releaseSurfaces();
        if (sizes != null) {
            prepare((int) display.width(), (int) display.height(), sizes);
        }
        notifyFrame();
    }

    public void update() {
        update(false, true);
    }

    public void update(boolean reloadIcons, boolean repaint) {
        material = new Material(prefs, density, activity);
        syncIconShadow();
        if (reloadIcons) clearIcons();
        updateWindow();
        if (repaint) refreshMaterials(); else notifyFrame();
    }

    public void reload() {
        update(true, true);
    }

    /** API<14 fallback invoked from Activity.onConfigurationChanged. */
    public void onConfigurationChangedCompat() {
        scheduleColors();
    }

    /** API<14 fallback invoked from Activity.onLowMemory. */
    public void onLowMemoryCompat() {
        trim();
    }

    public void trim() {
        icons.trim();
        iconShadows.clear();
        // Releasing the active backdrop while visible leaves an empty scene until resume.
        if (activity.getWindow().getDecorView().getWindowVisibility() != View.VISIBLE) {
            releaseSurfaces();
        }
    }

    public void destroy() {
        active = false;
        AsyncPool.removeMain(delayedColors);
        activity.getWindow().getDecorView().removeCallbacks(refresh);
        try {
            Compat.unregisterComponentCallbacks(activity.getApplicationContext(), componentChanges);
        } catch (Throwable ignored) {}
        if (wallpaperReceiverRegistered) {
            wallpaperReceiverRegistered = false;
            try {
                activity.unregisterReceiver(wallpaperUpdates);
            } catch (Throwable ignored) {}
        }
        icons.destroy();
        iconShadows.destroy();
        releaseSurfaces();
    }
}
