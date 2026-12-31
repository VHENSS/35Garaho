package zes.grh.core.anim;

import android.content.SharedPreferences;
import android.view.animation.Interpolator;
import zes.grh.compat.Compat;
import zes.grh.compat.CubicBezier;

/**
 * Persisted animation configuration.
 * Coordinates are persisted in thousandths so JSON imports never alter numeric types.
 * Open and close styles are completely independent ({@code openStyle} x {@code closeStyle} = 36 combinations)
 * and migrate smoothly from legacy numeric preferences, removed presets, or older backup archives.
 */
public final class MotionSpec {
    public static final int BASE_DURATION_MS = 350;
    public static final int DEFAULT_MASK_DURATION_MS = 220;
    public static final int MAX_MASK_DURATION_MS = 1000;
    /** Sentinel value (0) meaning Transition Mask color follows the active launcher theme surface. */
    public static final int FOLLOW_THEME_COLOR = 0;
    /** 0 = Smart current-page follow (fall back to center shrink off-page); 1 = Force turn to tile's desktop page. */
    public static final int FOLLOW_SMART = 0;
    public static final int FOLLOW_FORCE = 1;

    public static final int[][] PRESETS = new int[][]{
        new int[]{0, 0, 1000, 1000},
        new int[]{200, 850, 250, 1000},
        new int[]{220, 740, 180, 1000},
        new int[]{200, 1120, 320, 1000},
        new int[]{400, 0, 1000, 1000},
        new int[]{240, 1160, 260, 1000},
        new int[]{120, 820, 160, 1000},
        new int[]{300, 620, 220, 1000},
        new int[]{580, 60, 140, 1000}
    };

    public int duration;
    /** Independent Close / Return-to-Home duration (ms); inherits {@link #duration} when upgrading from older prefs. */
    public int closeDuration;
    public int radius;

    public MotionStyle openStyle;
    public MotionStyle closeStyle;

    /** Per-transition override used by the drawer / non-home smart return routing. */
    public MotionStyle forceCloseStyle = null;

    public int followMode;
    public boolean unlocked;

    // Independent master switches (portable backup keys; keep stable).
    public boolean openEnabled;
    public boolean closeEnabled;

    // Independent Transition Surface Mask (Layer A) settings — strictly decoupled from Tile/Icon Motion (Layer B).
    // Fresh-install defaults: ON for both open & close so FLIPPING_TILE visibly shows mask + icon out of the box.
    public boolean openMaskEnabled;
    public boolean closeMaskEnabled;
    public boolean showIconOnOpenMask;
    public boolean showIconOnCloseMask;
    public int maskDurationMs;
    /** Rendered size of the icon on the transition mask, in dp (32..128, default 64). */
    public int maskIconSizeDp;
    /** Explicit ARGB Transition Mask color, or {@link #FOLLOW_THEME_COLOR} (0) to follow the active launcher theme. */
    public int transitionMaskColor;

    /** When true, window corner radius stays constant at {@link #radius} all the way to full screen (no collapse to 0). */
    public boolean keepConstantCornerRadius;

    /**
     * When true, applies a smooth home-screen dark background dim scrim synchronized with App Drawer
     * open/close transitions. Preference key kept stable ({@code motion.drawerLayeredAnimEnabled}) for backup compatibility.
     */
    public boolean drawerDimEnabled;

    // Independent per-tile icon fade switches (applicable on icon-following styles).
    public boolean openTileFade;
    public boolean closeTileFade;

    // When true, the user's cubic Bezier curve from the visual editor overrides each style's
    // built-in default easing curve. When false, each style plays with its signature curve.
    public boolean customCurve;

    // Drag/resize and layout edit transitions read this switch on the desktop grid.
    public boolean editEnabled;
    public int entrance;

    public int preset;
    public final float[] points = new float[4];

    private static int value(SharedPreferences prefs, String key, int def, int max) {
        return Compat.clamp(prefs.getInt("motion." + key, def), 0, max);
    }

    public MotionSpec(SharedPreferences prefs) {
        int rawDur = value(prefs, "duration", BASE_DURATION_MS, 2000);
        this.duration = rawDur < 100 ? 100 : rawDur;
        this.closeDuration = SettingsRepository.closeDuration(prefs, this.duration);
        this.radius = value(prefs, "radius", 22, 48);

        MotionStyle parsedOpen = MotionStyle.fromNameOrNull(prefs.getString("motion.openStyle", null));
        if (parsedOpen != null) {
            this.openStyle = parsedOpen;
        } else if (prefs.contains("motion.open")) {
            this.openStyle = MotionStyle.fromLegacyOpen(prefs.getInt("motion.open", 5));
        } else {
            this.openStyle = MotionStyle.DEFAULT;
        }

        MotionStyle parsedClose = MotionStyle.fromNameOrNull(prefs.getString("motion.closeStyle", null));
        if (parsedClose != null) {
            this.closeStyle = parsedClose;
        } else if (prefs.contains("motion.close") || prefs.contains("motion.follow")) {
            this.closeStyle = MotionStyle.fromLegacyClose(
                prefs.getInt("motion.close", 0),
                prefs.getBoolean("motion.follow", true)
            );
        } else {
            this.closeStyle = MotionStyle.DEFAULT;
        }

        this.followMode = value(prefs, "followMode", FOLLOW_SMART, FOLLOW_FORCE);
        this.unlocked = prefs.getBoolean("motion.unlock", true);
        this.openEnabled = prefs.getBoolean("motion.openEnabled", true);
        this.closeEnabled = prefs.getBoolean("motion.closeEnabled", true);

        this.openMaskEnabled = SettingsRepository.maskEnabled(prefs, true);
        this.closeMaskEnabled = SettingsRepository.maskEnabled(prefs, false);
        this.showIconOnOpenMask = SettingsRepository.showIconOnOpenMask(prefs);
        this.showIconOnCloseMask = SettingsRepository.showIconOnCloseMask(prefs);
        this.maskDurationMs = value(prefs, "maskDurationMs", DEFAULT_MASK_DURATION_MS, MAX_MASK_DURATION_MS);
        this.maskIconSizeDp = Compat.clamp(prefs.getInt("motion.maskIconSizeDp", 64), 32, 128);
        this.transitionMaskColor = prefs.getInt("motion.maskColor", FOLLOW_THEME_COLOR);
        this.keepConstantCornerRadius = prefs.getBoolean("motion.keepConstantCornerRadius", false);
        this.drawerDimEnabled = prefs.getBoolean("motion.drawerLayeredAnimEnabled", false);

        this.openTileFade = prefs.getBoolean("motion.openTileFade", true);
        this.closeTileFade = prefs.getBoolean("motion.closeTileFade", true);
        this.customCurve = prefs.getBoolean("motion.customCurve", false);
        this.editEnabled = prefs.getBoolean("motion.editEnabled", true);
        this.entrance = value(prefs, "entrance", 0, 2);

        // Storage id 5 was historically used for a custom curve. Map any imported custom curve
        // onto the nearest keypad-friendly preset so no Bezier curve editor is needed.
        int id = value(prefs, "preset", 2, PRESETS.length);
        if (id == 5) {
            this.preset = closestPreset(
                value(prefs, "p0", PRESETS[2][0], 1000),
                value(prefs, "p1", PRESETS[2][1], 1300),
                value(prefs, "p2", PRESETS[2][2], 1000),
                value(prefs, "p3", PRESETS[2][3], 1300)
            );
        } else if (id >= 6 && id <= PRESETS.length) {
            this.preset = id - 1;
        } else {
            this.preset = id;
        }
        this.preset = Compat.clamp(this.preset, 0, PRESETS.length - 1);

        int[] activePreset = PRESETS[this.preset];
        for (int i = 0; i < 4; i++) {
            this.points[i] = activePreset[i] / 1000f;
        }
    }

    public MotionStyle effectiveCloseStyle() {
        return forceCloseStyle != null ? forceCloseStyle : closeStyle;
    }

    /** Convenience index accessor mapped directly to {@link MotionStyle#id}. */
    public int getOpening() {
        return openStyle.id;
    }

    public void setOpening(int value) {
        openStyle = MotionStyle.fromId(value);
    }

    public int getClosing() {
        return closeStyle.id;
    }

    public void setClosing(int value) {
        closeStyle = MotionStyle.fromId(value);
    }

    public boolean isDrawerLayeredAnimEnabled() {
        return drawerDimEnabled;
    }

    public void setDrawerLayeredAnimEnabled(boolean value) {
        drawerDimEnabled = value;
    }

    public boolean isAnyMaskEnabled() {
        return openMaskEnabled || closeMaskEnabled;
    }

    public boolean isMaskEnabled() {
        return openMaskEnabled || closeMaskEnabled;
    }

    public void setMaskEnabled(boolean value) {
        openMaskEnabled = value;
        closeMaskEnabled = value;
    }

    public boolean isOverlay() {
        return openMaskEnabled;
    }

    public void setOverlay(boolean value) {
        openMaskEnabled = value;
    }

    public boolean isCloseOverlay() {
        return closeMaskEnabled;
    }

    public void setCloseOverlay(boolean value) {
        closeMaskEnabled = value;
    }

    /** True whenever the chosen return style performs icon-following to the source tile. */
    public boolean isCloseFollowsIcon() {
        return closeStyle.followsIcon;
    }

    /** Effective open duration (ms) for active openStyle. */
    public long openDurationMs() {
        return openDurationMs(openStyle);
    }

    /** Effective open duration (ms), preserving each style's native tempo scaled by user open duration. */
    public long openDurationMs(MotionStyle style) {
        float scale = (float) duration / (float) BASE_DURATION_MS;
        return (long) Compat.clamp(Math.round(style.defaultOpenMs * scale), 80, 3600);
    }

    /** Effective close duration (ms) for active effectiveCloseStyle. */
    public long closeDurationMs() {
        return closeDurationMs(effectiveCloseStyle());
    }

    /** Effective close duration (ms), preserving each style's native tempo scaled by user close duration. */
    public long closeDurationMs(MotionStyle style) {
        float scale = (float) closeDuration / (float) BASE_DURATION_MS;
        return (long) Compat.clamp(Math.round(style.defaultCloseMs * scale), 80, 3600);
    }

    /** User-edited cubic Bezier curve (also used by unlock entrance and whenever {@link #customCurve} is ON). */
    public Interpolator interpolator() {
        float y1 = Compat.clamp(points[1], 0f, 1.3f);
        float y2 = Compat.clamp(points[3], 0f, 1.3f);
        float x1 = Compat.clamp(points[0], y1 == 0f ? 0f : 0.005f, 0.995f);
        float x2 = Compat.clamp(points[2], 0.005f, y2 == 1f ? 1f : 0.995f);
        try {
            return CubicBezier.create(x1, y1, x2, y2);
        } catch (Throwable t) {
            return CubicBezier.create(0.22f, 0.74f, 0.18f, 1.0f);
        }
    }

    /** Bounded cubic Bezier for closing transitions (preserves user rhythm without reverse bounce). */
    public Interpolator closingInterpolator() {
        float y1 = Compat.clamp(points[1], 0f, 1f);
        float y2 = Compat.clamp(points[3], 0f, 1f);
        float x1 = Compat.clamp(points[0], y1 == 0f ? 0f : 0.005f, 0.995f);
        float x2 = Compat.clamp(points[2], 0.005f, y2 == 1f ? 1f : 0.995f);
        try {
            return CubicBezier.create(x1, y1, x2, y2);
        } catch (Throwable t) {
            return CubicBezier.create(0.22f, 0.74f, 0.18f, 1.0f);
        }
    }

    /** Active open easing curve for active openStyle. */
    public Interpolator openCurveFor() {
        return openCurveFor(openStyle);
    }

    /** Active open easing curve for {@code style}: user curve if {@link #customCurve} is ON, else style default. */
    public Interpolator openCurveFor(MotionStyle style) {
        return customCurve ? interpolator() : style.defaultOpenInterpolator();
    }

    /** Active close easing curve for active effectiveCloseStyle. */
    public Interpolator closeCurveFor() {
        return closeCurveFor(effectiveCloseStyle());
    }

    /** Active close easing curve for {@code style}: bounded user curve if {@link #customCurve} is ON, else style default. */
    public Interpolator closeCurveFor(MotionStyle style) {
        return customCurve ? closingInterpolator() : style.defaultCloseInterpolator();
    }

    /** Maps any imported custom cubic Bezier points (thousandths) to the closest named preset. */
    public static int closestPreset(int p0, int p1, int p2, int p3) {
        int best = 2;
        long bestDist = Long.MAX_VALUE;
        for (int i = 0; i < PRESETS.length; i++) {
            int[] c = PRESETS[i];
            long d0 = (long) (p0 - c[0]);
            long d1 = (long) (p1 - c[1]);
            long d2 = (long) (p2 - c[2]);
            long d3 = (long) (p3 - c[3]);
            long dist = d0 * d0 + d1 * d1 + d2 * d2 + d3 * d3;
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return best;
    }

    public void usePreset(int index) {
        preset = Compat.clamp(index, 0, PRESETS.length - 1);
        int[] definition = PRESETS[preset];
        for (int i = 0; i < points.length; i++) {
            points[i] = definition[i] / 1000f;
        }
    }

    public void save(SharedPreferences prefs) {
        int storedPreset;
        if (preset == PRESETS.length) {
            storedPreset = 5;
        } else if (preset >= 5 && preset < PRESETS.length) {
            storedPreset = preset + 1;
        } else {
            storedPreset = preset;
        }

        SharedPreferences.Editor edit = prefs.edit()
            .putInt("motion.duration", Compat.clamp(duration, 100, 2000))
            .putInt("motion.closeDuration", Compat.clamp(closeDuration, 100, 2000))
            .putInt("motion.radius", radius)
            .putString("motion.openStyle", openStyle.name())
            .putString("motion.closeStyle", closeStyle.name())
            .putInt("motion.open", openStyle.id)
            .putInt("motion.close", closeStyle.id)
            .putBoolean("motion.follow", closeStyle.followsIcon)
            .putInt("motion.followMode", followMode)
            .putBoolean("motion.unlock", unlocked)
            .putBoolean("motion.openEnabled", openEnabled)
            .putBoolean("motion.closeEnabled", closeEnabled)
            .putInt("motion.maskDurationMs", Compat.clamp(maskDurationMs, 0, MAX_MASK_DURATION_MS))
            .putInt("motion.maskIconSizeDp", Compat.clamp(maskIconSizeDp, 32, 128))
            .putInt("motion.maskColor", transitionMaskColor)
            .putBoolean("motion.keepConstantCornerRadius", keepConstantCornerRadius)
            .putBoolean("motion.drawerLayeredAnimEnabled", drawerDimEnabled)
            .putBoolean("motion.openTileFade", openTileFade)
            .putBoolean("motion.closeTileFade", closeTileFade)
            .putBoolean("motion.customCurve", customCurve)
            .putBoolean("motion.editEnabled", editEnabled)
            .putInt("motion.entrance", entrance)
            .putInt("motion.preset", storedPreset);
        for (int i = 0; i < points.length; i++) {
            edit.putInt("motion.p" + i, Math.round(points[i] * 1000f));
        }
        SettingsRepository.writeMaskOptions(edit, this);
        Compat.applyPrefs(edit);
    }
}
