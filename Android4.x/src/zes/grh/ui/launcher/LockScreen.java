package zes.grh.ui.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.animation.Interpolator;
import java.io.File;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import zes.grh.R;
import zes.grh.compat.AnimDriver;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CubicBezier;
import zes.grh.core.anim.Fx;
import zes.grh.core.icon.IconStore;
import zes.grh.core.LockMask;
import zes.grh.core.SnapAligner;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.LockScreenInkPolicy;

/**
 * Optional in-launcher lock page. It lives above the desktop in Home.root, draws
 * its own edge-to-edge background and handles its own unlock gesture.
 *
 * {@code preview = true} is used by LockScreenSettings: it draws the same layout at a
 * smaller fixed scale, does not touch the window bars and does not intercept touches.
 */
public class LockScreen extends View {
    public interface PartMovedListener {
        void onPartMoved(String part, int dx, int dy);
    }

    public static final List<String> PARTS = Collections.unmodifiableList(
        Arrays.asList("time", "date", "hint")
    );
    public static final String FIELD_SCALE = "scale";
    public static final String FIELD_DX = "dx";
    public static final String FIELD_DY = "dy";
    public static final String FIELD_ALIGN = "align";
    public static final String FIELD_LINE = "line";
    public static final String SNAP_KEY = "lockscreen.snap";
    public static final String TIME_FORMAT_KEY = "lockscreen.timeFormat";
    public static final String DATE_FORMAT_KEY = "lockscreen.dateFormat";
    public static final String HINT_FORMAT_KEY = "lockscreen.hintFormat";
    public static final String HINT_VISIBLE_KEY = "lockscreen.hintVisible";
    /** Lock screen mask/veil: toggle, opacity 0–100 and ARGB colour. */
    public static final String MASK_ENABLED_KEY = LockMask.ENABLED_KEY;
    public static final String MASK_OPACITY_KEY = LockMask.OPACITY_KEY;
    public static final String MASK_COLOR_KEY = LockMask.COLOR_KEY;
    public static final int DEFAULT_MASK_OPACITY = LockMask.DEFAULT_OPACITY;
    public static final int DEFAULT_MASK_COLOR = LockMask.DEFAULT_COLOR;
    /** Lock screen text: font family / weight and optional custom colour (0 = follow theme). */
    public static final String FONT_FAMILY_KEY = "lockscreen.fontFamily";
    public static final String FONT_WEIGHT_KEY = "lockscreen.fontWeight";
    public static final String TEXT_COLOR_KEY = "lockscreen.textColor";
    public static final int FOLLOW_THEME_TEXT = 0;

    private static final String[] PART_FIELDS = new String[]{
        FIELD_SCALE, FIELD_DX, FIELD_DY, FIELD_ALIGN, FIELD_LINE
    };
    private static final Map<String, Map<String, String>> KEYS;

    static {
        HashMap<String, Map<String, String>> outer = new HashMap<String, Map<String, String>>();
        for (int i = 0; i < PARTS.size(); i++) {
            String part = PARTS.get(i);
            HashMap<String, String> inner = new HashMap<String, String>();
            for (int j = 0; j < PART_FIELDS.length; j++) {
                String field = PART_FIELDS[j];
                inner.put(field, "lockscreen.part." + part + "." + field);
            }
            outer.put(part, inner);
        }
        KEYS = outer;
    }

    public static String partKey(String part, String field) {
        Map<String, String> inner = KEYS.get(part);
        if (inner != null) {
            String cached = inner.get(field);
            if (cached != null) return cached;
        }
        return "lockscreen.part." + part + "." + field;
    }

    public static List<String> allLayoutKeys() {
        ArrayList<String> out = new ArrayList<String>(PARTS.size() * PART_FIELDS.length + 5);
        for (int i = 0; i < PARTS.size(); i++) {
            String part = PARTS.get(i);
            for (int j = 0; j < PART_FIELDS.length; j++) {
                out.add(partKey(part, PART_FIELDS[j]));
            }
        }
        out.add(SNAP_KEY);
        out.add(TIME_FORMAT_KEY);
        out.add(DATE_FORMAT_KEY);
        out.add(HINT_FORMAT_KEY);
        out.add(HINT_VISIBLE_KEY);
        out.add(MASK_ENABLED_KEY);
        out.add(MASK_OPACITY_KEY);
        out.add(MASK_COLOR_KEY);
        out.add(FONT_FAMILY_KEY);
        out.add(FONT_WEIGHT_KEY);
        out.add(TEXT_COLOR_KEY);
        return out;
    }

    private final Home home;
    private final boolean preview;
    private final Runnable onUnlocked;

    private final float density;
    private final float scaledDensity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int slop;

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint datePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint chargePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint scrimPaint = new Paint();
    private final Paint wallPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private Bitmap wallBitmap = null;
    private final RectF wallFrame = new RectF();
    private AsyncPool.Task wallRequest = null;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefChanges =
        new SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override
            public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                if (key == null || key.startsWith("lockscreen.") || key.startsWith("lock.")) {
                    if (key == null || "lockscreen.customWall".equals(key)) loadWall();
                    refreshTime();
                    scheduleTick();
                    invalidate();
                }
            }
        };

    private int insetLeft = 0;
    private int insetTop = 0;
    private int insetRight = 0;
    private int insetBottom = 0;
    private boolean attached = false;

    private String clockText = "";
    private String hoursText = "";
    private String minutesText = "";
    private String dateText = "";
    private List<String> timeLines = Collections.emptyList();
    private List<String> dateLines = Collections.emptyList();
    private List<String> hintLines = Collections.emptyList();
    private String lastContentKey = "";
    private List<String> editorHint = Collections.emptyList();

    private boolean charging = false;
    private int batteryPercent = 0;

    private final IntentFilter batteryFilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    private boolean batteryReceiverRegistered = false;
    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            applyBattery(intent);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refreshTime();
            scheduleTick();
        }
    };

    private boolean dragging = false;
    private float downY = 0f;
    private float lastY = 0f;
    private long lastMoveTime = 0L;
    private float rawVy = 0f;
    private boolean animating = false;
    private boolean unlocked = false;
    private float currentTranslationY = 0f;
    private AnimDriver slideAnim = null;
    private final Interpolator sheetEase = CubicBezier.create(0.18f, 0.88f, 0.22f, 1f);

    // Keypad Unlock & Wake/Flip-Open Guard
    private long wakeGuardUntilMs = 0L;
    private boolean keySawDown = false;
    private Runnable longOkTask = null;
    private long lastOkAt = 0L;
    private long starAt = 0L;

    public void armWakeGuard() {
        wakeGuardUntilMs = android.os.SystemClock.uptimeMillis() + 550L;
        keySawDown = false;
        if (longOkTask != null) { handler.removeCallbacks(longOkTask); longOkTask = null; }
        lastOkAt = 0L; starAt = 0L;
    }

    public boolean handleKeypadEvent(android.view.KeyEvent event, zes.grh.core.keypad.GarahoKey.KeyConfig kc) {
        if (preview && !editMode) return false;
        if (unlocked) return true;
        long now = android.os.SystemClock.uptimeMillis();
        if (home.p.getBoolean("garaho.lock.flipGuard", true) && now < wakeGuardUntilMs) return true;
        zes.grh.core.keypad.GarahoKey key = kc.resolveKey(event.getKeyCode(), event.getScanCode());
        int mode = home.p.getInt("garaho.lock.mode", 0);
        if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
            keySawDown = true;
            if (mode == 0 && key == zes.grh.core.keypad.GarahoKey.OK && event.getRepeatCount() == 0) {
                if (longOkTask != null) handler.removeCallbacks(longOkTask);
                longOkTask = new Runnable() { @Override public void run() { longOkTask = null; if (!unlocked) animateUnlock(); } };
                handler.postDelayed(longOkTask, kc.longPressMs);
            } else if (mode == 1 && key == zes.grh.core.keypad.GarahoKey.OK && event.getRepeatCount() == 0) {
                if (now - lastOkAt > 0 && now - lastOkAt <= 450L) { lastOkAt = 0L; animateUnlock(); }
                else lastOkAt = now;
            } else if (mode == 2) {
                if (key == zes.grh.core.keypad.GarahoKey.STAR) starAt = now;
                else if (key == zes.grh.core.keypad.GarahoKey.POUND && now - starAt > 0 && now - starAt <= 1500L) { starAt = 0L; animateUnlock(); }
            }
            return true;
        }
        if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
            if (!keySawDown) return true;
            if (key == zes.grh.core.keypad.GarahoKey.OK && longOkTask != null) {
                handler.removeCallbacks(longOkTask); longOkTask = null;
            }
            return true;
        }
        return true;
    }

    // -------- interactive per-part editing (used by the large settings preview)
    public boolean editMode = false;
    public String selectedPart = null;
    public PartMovedListener onPartMoved = null;

    private final RectF timeRect = new RectF();
    private final RectF dateRect = new RectF();
    private final RectF hintRect = new RectF();
    private final RectF editBaseRect = new RectF();
    private final RectF editCandidate = new RectF();
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean editDragging = false;
    private String editPart = null;
    private String pendingPart = null;
    private float editDownX = 0f;
    private float editDownY = 0f;
    private int editBaseDx = 0;
    private int editBaseDy = 0;
    private int editBaseDateDx = 0;
    private int editBaseDateDy = 0;
    private int lastEditDx = 0;
    private int lastEditDy = 0;
    private float guideX = Float.NaN;
    private float guideY = Float.NaN;
    private final SnapAligner snapAligner = new SnapAligner();

    // Pre-allocated scratch buffers for magnetic snap (zero touch-move allocations).
    private final float[] tmpCxs = new float[3];
    private final float[] tmpOxs = new float[3];
    private final float[] tmpCys = new float[3];
    private final float[] tmpOys = new float[3];
    private final int[] snapOut = new int[2];

    public LockScreen(Home home) {
        this(home, false, null);
    }

    public LockScreen(Home home, boolean preview) {
        this(home, preview, null);
    }

    public LockScreen(Home home, boolean preview, Runnable onUnlocked) {
        super(home);
        this.home = home;
        this.preview = preview;
        this.onUnlocked = onUnlocked;
        this.density = getResources().getDisplayMetrics().density;
        this.scaledDensity = getResources().getDisplayMetrics().scaledDensity;
        this.slop = ViewConfiguration.get(home).getScaledTouchSlop();

        this.gridPaint.setStyle(Paint.Style.STROKE);
        this.selectPaint.setStyle(Paint.Style.STROKE);
        this.guidePaint.setStyle(Paint.Style.STROKE);

        setClickable(!preview);
        setFocusable(!preview);
        if (!preview) {
            Compat.setFitsSystemWindows(this, true);
            refreshBarInsets();
        }
        refreshTime();
        refreshBatteryFromSticky();
    }

    /** Refresh fallback top status-bar inset for API 14-19 when status bar is visible on the lock screen. */
    public void refreshBarInsets() {
        if (preview) return;
        int top = 0;
        if (home.p.getBoolean("lockscreen.showStatus", false)) {
            int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (resId > 0) {
                top = getResources().getDimensionPixelSize(resId);
            }
        }
        if (top != insetTop) {
            insetTop = top;
            invalidate();
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    protected boolean fitSystemWindows(Rect insets) {
        if (!preview && insets != null) {
            insetLeft = insets.left;
            insetTop = insets.top;
            insetRight = insets.right;
            insetBottom = insets.bottom;
            invalidate();
        }
        return false;
    }

    // ---------------------------------------------------------------- data refresh

    private static boolean hasSecondsToken(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == 's' || ch == 'S') return true;
        }
        return false;
    }

    private boolean needsSeconds() {
        SharedPreferences p = home.p;
        return hasSecondsToken(p.getString(TIME_FORMAT_KEY, ""))
            || hasSecondsToken(p.getString(DATE_FORMAT_KEY, ""));
    }

    /** Format a SimpleDateFormat pattern; literal "\\n" (and real newlines) split lines. */
    private static List<String> formatLines(String pattern, Locale locale, Date now) {
        String normalized = pattern.replace("\\n", "\n");
        String[] segments = normalized.split("\n", -1);
        ArrayList<String> out = new ArrayList<String>(segments.length);
        for (int i = 0; i < segments.length; i++) {
            String segment = segments[i];
            if ((segment.length() == 0)) {
                out.add("");
            } else {
                try {
                    out.add(new SimpleDateFormat(segment, locale).format(now));
                } catch (Throwable t) {
                    return null;
                }
            }
        }
        return out;
    }

    private List<String> formatHintLines(String pattern) {
        String pct = Integer.toString(batteryPercent);
        String normalized = pattern.replace("\\n", "\n");
        String[] segments = normalized.split("\n", -1);
        ArrayList<String> out = new ArrayList<String>(segments.length);
        for (int i = 0; i < segments.length; i++) {
            out.add(segments[i]
                .replace("{p}", pct)
                .replace("%1$d", pct)
                .replace("%d", pct));
        }
        return out;
    }

    private static boolean hasNonBlank(List<String> lines) {
        if (lines == null) return false;
        for (int i = 0; i < lines.size(); i++) {
            String s = lines.get(i);
            if (s != null && s.trim().length() > 0) return true;
        }
        return false;
    }

    private static String localeKey(Locale loc) {
        if (loc == null) return "";
        return loc.getLanguage() + "_" + loc.getCountry() + "_" + loc.getVariant();
    }

    /**
     * Rebuild displayed strings on ticks, visibility, preference and battery changes.
     * The key makes live format/visibility/battery edits apply on the next frame without
     * allocating new strings on every drag frame.
     */
    private void refreshTime() {
        Date now = new Date();
        Calendar cal = Calendar.getInstance();
        cal.setTime(now);
        Locale locale = currentLocale();
        SharedPreferences p = home.p;
        int style = Compat.clamp(p.getInt("lockscreen.clockStyle", 0), 0, 1);
        String tf = safeStr(p.getString(TIME_FORMAT_KEY, ""));
        String df = safeStr(p.getString(DATE_FORMAT_KEY, ""));
        String hf = safeStr(p.getString(HINT_FORMAT_KEY, ""));
        boolean dateVisible = p.getBoolean("lockscreen.dateVisible", true);
        boolean hintVisible = p.getBoolean(HINT_VISIBLE_KEY, true);
        int seconds = needsSeconds() ? cal.get(Calendar.SECOND) : 0;
        String key = cal.get(Calendar.YEAR) + "-" + cal.get(Calendar.DAY_OF_YEAR) + "-"
            + cal.get(Calendar.HOUR_OF_DAY) + "-" + cal.get(Calendar.MINUTE) + "|" + seconds
            + "|" + localeKey(locale) + "|" + style + "|" + tf + "|" + df + "|" + hf
            + "|" + dateVisible + "|" + hintVisible + "|" + charging + "|" + batteryPercent;
        if (key.equals(lastContentKey)) return;
        lastContentKey = key;

        editorHint = Collections.singletonList(home.getString(R.string.lock_screen_charging, batteryPercent));
        int hh = cal.get(Calendar.HOUR_OF_DAY);
        int mm = cal.get(Calendar.MINUTE);
        hoursText = String.format(Locale.US, "%02d", hh);
        minutesText = String.format(Locale.US, "%02d", mm);
        clockText = hoursText + ":" + minutesText;
        try {
            dateText = DateFormat.getDateInstance(DateFormat.FULL, locale).format(now);
        } catch (Throwable t) {
            dateText = "";
        }

        List<String> builtinTime = (style == 1)
            ? Arrays.asList(hoursText, minutesText)
            : Collections.singletonList(clockText);
        List<String> customTime = null;
        if (tf.trim().length() > 0) {
            List<String> parsed = formatLines(tf, locale, now);
            if (hasNonBlank(parsed)) customTime = parsed;
        }
        timeLines = customTime != null ? customTime : builtinTime;

        List<String> builtinDate = Collections.singletonList(dateText);
        List<String> customDate = null;
        if (df.trim().length() > 0) {
            List<String> parsed = formatLines(df, locale, now);
            if (hasNonBlank(parsed)) customDate = parsed;
        }
        dateLines = !dateVisible ? Collections.<String>emptyList() : (customDate != null ? customDate : builtinDate);

        if (!hintVisible) {
            hintLines = Collections.emptyList();
        } else if (hf.trim().length() > 0) {
            List<String> parsed = formatHintLines(hf);
            hintLines = hasNonBlank(parsed) ? parsed : Collections.<String>emptyList();
        } else if (charging) {
            hintLines = Collections.singletonList(home.getString(R.string.lock_screen_charging, batteryPercent));
        } else {
            hintLines = Collections.emptyList();
        }
        invalidate();
    }

    private static String safeStr(String s) {
        return s != null ? s : "";
    }

    @SuppressWarnings("deprecation")
    private Locale currentLocale() {
        Locale loc = getResources().getConfiguration().locale;
        return loc != null ? loc : Locale.getDefault();
    }

    private void scheduleTick() {
        handler.removeCallbacks(tick);
        if (preview || !attached || getWindowVisibility() != VISIBLE) return;
        long now = System.currentTimeMillis();
        long delay = needsSeconds()
            ? (1000L - (now % 1000L) + 24L)
            : (60000L - (now % 60000L) + 60L);
        handler.postDelayed(tick, delay);
    }

    public void loadWall() {
        if (wallRequest != null) {
            wallRequest.cancel();
            wallRequest = null;
        }
        if (!home.p.getBoolean("lockscreen.customWall", false)) {
            wallBitmap = null;
            invalidate();
            return;
        }
        int dim = Math.max(getWidth(), getHeight());
        final int side = Compat.clamp(dim > 0 ? dim : getResources().getDisplayMetrics().widthPixels, 720, 2048);
        final File file = new File(home.getFilesDir(), "lock-wall.png");
        wallRequest = AsyncPool.ioToMain(
            new AsyncPool.Producer<Bitmap>() {
                @Override
                public Bitmap run() {
                    if (!file.isFile()) return null;
                    return IconStore.sampled(side, file);
                }
            },
            new AsyncPool.Consumer<Bitmap>() {
                @Override
                public void accept(Bitmap image) {
                    if (!attached) return;
                    wallBitmap = image;
                    invalidate();
                }
            }
        );
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (!attached) return;
        if (visibility == VISIBLE) refreshTime();
        scheduleTick();
    }

    private void applyBattery(Intent intent) {
        if (intent == null) return;
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        if (level >= 0 && scale > 0) {
            batteryPercent = Compat.clamp((int) (level * 100f / scale), 0, 100);
        }
        boolean nowCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
            || (status == BatteryManager.BATTERY_STATUS_FULL && plugged != 0);
        if (nowCharging != charging) {
            charging = nowCharging;
            invalidate();
        }
        refreshTime();
    }

    private void refreshBatteryFromSticky() {
        try {
            Intent intent = home.registerReceiver(null, batteryFilter);
            if (intent != null) applyBattery(intent);
        } catch (Throwable ignored) {}
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        home.p.registerOnSharedPreferenceChangeListener(prefChanges);
        loadWall();
        refreshTime();
        if (!preview) {
            try {
                home.registerReceiver(batteryReceiver, batteryFilter);
                batteryReceiverRegistered = true;
            } catch (Throwable ignored) {}
            refreshBarInsets();
            refreshTime();
            scheduleTick();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        home.p.unregisterOnSharedPreferenceChangeListener(prefChanges);
        if (wallRequest != null) {
            wallRequest.cancel();
            wallRequest = null;
        }
        wallBitmap = null;
        handler.removeCallbacks(tick);
        if (!preview && batteryReceiverRegistered) {
            batteryReceiverRegistered = false;
            try {
                home.unregisterReceiver(batteryReceiver);
            } catch (Throwable ignored) {}
        }
        if (slideAnim != null) {
            slideAnim.cancel();
            slideAnim = null;
        }
        super.onDetachedFromWindow();
    }

    // ---------------------------------------------------------------- drawing

    /** Resolve the lock-screen typeface: family 0 = global, 1 = VHENSSans weight, 2..5 system/imported. */
    private Typeface lockTypeface(SharedPreferences p) {
        int family = Compat.clamp(p.getInt(FONT_FAMILY_KEY, 0), 0, 5);
        int weight = Compat.clamp(p.getInt(FONT_WEIGHT_KEY, 2), 0, 4);
        switch (family) {
            case 1: {
                Typeface f = FontManager.bundledFor(weight);
                if (f != null) return f;
                if (FontManager.original != null) return FontManager.original;
                return FontManager.current;
            }
            case 2: return styleFor(Typeface.SANS_SERIF, weight);
            case 3: return styleFor(Typeface.SERIF, weight);
            case 4: return styleFor(Typeface.MONOSPACE, weight);
            case 5: return styleFor(FontManager.imported != null ? FontManager.imported : FontManager.current, weight);
            default: return weight == 2 ? FontManager.current : styleFor(FontManager.current, weight);
        }
    }
    private Typeface styleFor(Typeface base, int weight) {
        return Typeface.create(base, weight >= 3 ? Typeface.BOLD : Typeface.NORMAL);
    }

    private RectF rectFor(String part) {
        if ("time".equals(part)) return timeRect;
        if ("date".equals(part)) return dateRect;
        return hintRect;
    }

    private static float maxLineWidth(Paint paint, List<String> lines) {
        float maxW = 0f;
        for (int i = 0; i < lines.size(); i++) {
            float w = paint.measureText(lines.get(i));
            if (w > maxW) maxW = w;
        }
        return maxW;
    }

    private int pInt(SharedPreferences prefs, String part, String field, int def) {
        return prefs.getInt(partKey(part, field), def);
    }

    private float pScale(SharedPreferences prefs, String part) {
        return Compat.clamp(pInt(prefs, part, FIELD_SCALE, 100), 50, 200) / 100f;
    }

    private float pLine(SharedPreferences prefs, String part) {
        return Compat.clamp(pInt(prefs, part, FIELD_LINE, 100), 50, 200) / 100f;
    }

    private int pAlign(SharedPreferences prefs, String part) {
        return Compat.clamp(pInt(prefs, part, FIELD_ALIGN, 0), 0, 3);
    }

    private float pDx(SharedPreferences prefs, String part, float w) {
        return Compat.clamp(pInt(prefs, part, FIELD_DX, 0), -600, 600) / 1000f * w;
    }

    private float pDy(SharedPreferences prefs, String part, float h) {
        return Compat.clamp(pInt(prefs, part, FIELD_DY, 0), -600, 600) / 1000f * h;
    }

    /** 8x8 sampled average of a lock wallpaper for the auto-contrast ink policy. */
    private int sampleColor(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w <= 0 || h <= 0) return 0xFF6B7278;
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

    @Override
    protected void onDraw(Canvas c) {
        float w = (float) getWidth();
        float h = (float) getHeight();
        if (w <= 0f || h <= 0f) return;

        SharedPreferences prefs = home.p;
        int ink = home.getInk();
        Bitmap wall = (wallBitmap != null && !wallBitmap.isRecycled()) ? wallBitmap : null;
        boolean systemWall = (prefs.getInt("visual.theme", 0) == 3)
            ? (prefs.getInt("visual.dynamicWall", 0) == 1)
            : (prefs.getInt("visual.wall", 0) == 1);

        if (wall != null) {
            float wallScale = Math.max(w / (float) wall.getWidth(), h / (float) wall.getHeight());
            float dw = wall.getWidth() * wallScale;
            float dh = wall.getHeight() * wallScale;
            wallFrame.set((w - dw) * 0.5f, (h - dh) * 0.5f, (w + dw) * 0.5f, (h + dh) * 0.5f);
            c.drawBitmap(wall, null, wallFrame, wallPaint);
        } else if (preview) {
            c.drawColor(home.visuals.getFlatBackground());
        } else if (systemWall && dragging) {
            c.drawColor(home.visuals.getFlatBackground());
        } else {
            home.background(c);
        }

        // Configurable mask/veil. The old forced pale-white wash on light themes is gone:
        // when the mask is off, or its opacity is 0, ZERO pixels are drawn over the wallpaper.
        int maskColor = LockMask.paintColor(prefs);
        if ((maskColor >>> 24) != 0) {
            scrimPaint.setColor(maskColor);
            c.drawRect(0f, 0f, w, h, scrimPaint);
        }

        // Follow-theme auto-contrast: evaluate what the lock page actually draws (raw
        // wallpaper/solid surface + mask) rather than blindly reusing Home's Material ink.
        int customText = prefs.getInt(TEXT_COLOR_KEY, FOLLOW_THEME_TEXT);
        int textInk;
        if (customText != FOLLOW_THEME_TEXT) {
            textInk = customText;
        } else if (wall != null) {
            textInk = LockScreenInkPolicy.chooseInk(sampleColor(wall), maskColor);
        } else if (preview) {
            textInk = LockScreenInkPolicy.chooseInk(home.visuals.getFlatBackground(), maskColor);
        } else {
            textInk = LockScreenInkPolicy.chooseInkForThemeInk(ink, maskColor);
        }

        int style = Compat.clamp(prefs.getInt("lockscreen.clockStyle", 0), 0, 1);
        boolean dateVisible = prefs.getBoolean("lockscreen.dateVisible", true);
        boolean dateAbove = prefs.getBoolean("lockscreen.dateAbove", true);
        int dateAlign = Compat.clamp(prefs.getInt("lockscreen.dateAlign", 0), 0, 2);
        int heightDp = Compat.clamp(prefs.getInt("lockscreen.height", 320), 180, 640);

        // The preview has the same aspect ratio as the display, so all geometry is
        // proportional: height / real screen height is the one uniform scale.
        float scale = preview
            ? Compat.clamp(h / (float) Math.max(1, home.getResources().getDisplayMetrics().heightPixels), 0.04f, 1f)
            : 1f;
        float safeH = Math.max(1f, h - insetTop - insetBottom);
        float blockH = Math.min(heightDp * density * scale, safeH * 0.72f);
        float left = insetLeft + dp(34) * scale;
        float top = insetTop + dp(46) * scale;
        float rightPad = insetRight + dp(34) * scale;
        float maxW = Math.max(1f, w - left - rightPad);
        float safeLeft = insetLeft + dp(24) * scale;
        float safeRight = w - insetRight - dp(24) * scale;
        float contentCx = (safeLeft + safeRight) * 0.5f;

        Typeface face = lockTypeface(prefs);
        textPaint.setTypeface(face);
        datePaint.setTypeface(face);
        chargePaint.setTypeface(face);

        float timeS = pScale(prefs, "time");
        float timeL = pLine(prefs, "time");
        int timeA = pAlign(prefs, "time");
        float dateS = pScale(prefs, "date");
        float dateL = pLine(prefs, "date");
        int dateA = pAlign(prefs, "date");
        float hintS = pScale(prefs, "hint");
        float hintL = pLine(prefs, "hint");
        int hintA = pAlign(prefs, "hint");
        boolean hasDate = dateVisible && !dateLines.isEmpty();

        // ---- time block: horizontal HH:mm, vertical two rows, or a custom pattern ---
        float baseTime = blockH * (timeLines.size() > 1 ? 0.40f : 0.56f);
        textPaint.setTextSize(baseTime);
        float timeW = maxLineWidth(textPaint, timeLines);
        if (timeW > maxW && timeW > 0f) {
            baseTime *= maxW / timeW;
            textPaint.setTextSize(baseTime);
        }
        if (timeLines.size() > 1) {
            float lh = textPaint.descent() - textPaint.ascent();
            float total = lh * timeLines.size() + blockH * 0.02f * (timeLines.size() - 1);
            if (total > blockH * 1.15f && total > 0f) {
                baseTime *= blockH * 1.15f / total;
                textPaint.setTextSize(baseTime);
            }
        }
        textPaint.setTextSize(baseTime * timeS);
        float timeAscent = textPaint.ascent();
        float timeLineH = textPaint.descent() - timeAscent;
        float timeGap = timeLines.size() > 1 ? blockH * 0.02f * timeS : 0f;
        float timeStep = (timeLineH + timeGap) * timeL;
        float timeHeight = timeLineH + Math.max(0, timeLines.size() - 1) * timeStep;
        timeW = maxLineWidth(textPaint, timeLines);

        // ---- date block (multiline custom supported) ---------------------------------
        float baseDate = blockH * 0.13f * dateS;
        datePaint.setTextSize(baseDate);
        float dateW = hasDate ? maxLineWidth(datePaint, dateLines) : 0f;
        int effDateAlign = (dateA >= 1 && dateA <= 3) ? (dateA - 1) : dateAlign;
        float dateMax = Math.max(1f, effDateAlign == 0 ? (safeRight - left) : (safeRight - safeLeft));
        if (hasDate && dateW > dateMax && dateW > 0f) {
            baseDate *= dateMax / dateW;
            datePaint.setTextSize(baseDate);
            dateW = maxLineWidth(datePaint, dateLines);
        }
        float dateLineH = datePaint.descent() - datePaint.ascent();
        float dateStep = dateLineH * dateL;
        float dateHeight = hasDate ? (dateLineH + Math.max(0, dateLines.size() - 1) * dateStep) : 0f;

        // ---- base auto-layout: date above/below, date align to clock edge ----------
        float clockLeft = left;
        if (timeA >= 1 && timeA <= 3) {
            if (timeA == 1) clockLeft = safeLeft;
            else if (timeA == 2) clockLeft = contentCx - timeW * 0.5f;
            else clockLeft = safeRight - timeW;
        } else if (hasDate) {
            float maxClockLeft = Math.max(left, safeRight - timeW);
            if (effDateAlign == 1) {
                clockLeft = Math.min(maxClockLeft, Math.max(left, safeLeft + dateW * 0.5f - timeW * 0.5f));
            } else if (effDateAlign == 2) {
                clockLeft = Math.min(maxClockLeft, Math.max(left, safeLeft + dateW - timeW));
            }
        }
        float blockGap = blockH * 0.055f;
        float clockTop = (hasDate && dateAbove) ? (top + dateHeight + blockGap) : top;
        float dateTop = hasDate ? (dateAbove ? top : (clockTop + timeHeight + blockGap)) : top;

        // ---- offsets are in 1/1000 of the screen (x width, y height) ----------------
        float timeX = clockLeft + pDx(prefs, "time", w);
        float timeY = clockTop + pDy(prefs, "time", h);
        timeRect.set(timeX, timeY, timeX + timeW, timeY + timeHeight);

        textPaint.setColor(textInk);
        textPaint.setAlpha(255);
        Paint.Align tAlign;
        if (timeA == 2) tAlign = Paint.Align.CENTER;
        else if (timeA == 3) tAlign = Paint.Align.RIGHT;
        else if (timeA == 1) tAlign = Paint.Align.LEFT;
        else if (style == 1) tAlign = Paint.Align.CENTER;
        else tAlign = Paint.Align.LEFT;
        textPaint.setTextAlign(tAlign);

        float timeAnchor;
        if (tAlign == Paint.Align.CENTER) timeAnchor = timeX + timeW * 0.5f;
        else if (tAlign == Paint.Align.RIGHT) timeAnchor = timeX + timeW;
        else timeAnchor = timeX;

        for (int i = 0; i < timeLines.size(); i++) {
            c.drawText(timeLines.get(i), timeAnchor, timeY - timeAscent + i * timeStep, textPaint);
        }

        if (hasDate) {
            float baseDateLeft;
            if (effDateAlign == 1) baseDateLeft = clockLeft + timeW * 0.5f - dateW * 0.5f;
            else if (effDateAlign == 2) baseDateLeft = clockLeft + timeW - dateW;
            else baseDateLeft = clockLeft;
            float edgePad = dp(4) * scale;
            float minDateX = insetLeft + edgePad;
            float maxDateX = Math.max(minDateX, w - insetRight - edgePad - dateW);
            float dateX = Compat.clamp(baseDateLeft + pDx(prefs, "date", w), minDateX, maxDateX);
            float dateY = dateTop + pDy(prefs, "date", h);
            dateRect.set(dateX, dateY, dateX + dateW, dateY + dateHeight);
            datePaint.setColor(textInk);
            datePaint.setAlpha(232);
            datePaint.setTextAlign(Paint.Align.LEFT);
            float dateAscent = datePaint.ascent();
            for (int i = 0; i < dateLines.size(); i++) {
                c.drawText(dateLines.get(i), dateX, dateY - dateAscent + i * dateStep, datePaint);
            }
        } else {
            dateRect.setEmpty();
        }

        // ---- hint: default charging line or custom text (with %d / {p}) ------------
        // In the editor a ghost charging line keeps the hint draggable even when the
        // device is not charging; the real lock page only shows it while charging.
        List<String> hintDraw;
        if (!hintLines.isEmpty()) {
            hintDraw = hintLines;
        } else if (editMode && prefs.getBoolean(HINT_VISIBLE_KEY, true)) {
            hintDraw = editorHint;
        } else {
            hintDraw = Collections.emptyList();
        }

        if (!hintDraw.isEmpty()) {
            float hSize = 14.5f * scaledDensity * scale * hintS;
            chargePaint.setTextSize(hSize);
            float hintSafeLeft = insetLeft + dp(26) * scale;
            float hintSafeRight = w - insetRight - dp(26) * scale;
            float hintMaxW = Math.max(1f, hintSafeRight - hintSafeLeft);
            float hW = maxLineWidth(chargePaint, hintDraw);
            if (hW > hintMaxW && hW > 0f) {
                hSize *= hintMaxW / hW;
                chargePaint.setTextSize(hSize);
                hW = maxLineWidth(chargePaint, hintDraw);
            }
            float hAscent = chargePaint.ascent();
            float hDescent = chargePaint.descent();
            float hLineH = hDescent - hAscent;
            float hStep = hLineH * hintL;
            float hHeight = hLineH + Math.max(0, hintDraw.size() - 1) * hStep;
            float hBaseLeft;
            if (hintA == 1) hBaseLeft = hintSafeLeft;
            else if (hintA == 3) hBaseLeft = hintSafeRight - hW;
            else hBaseLeft = (hintSafeLeft + hintSafeRight) * 0.5f - hW * 0.5f;
            float hLeft = hBaseLeft + pDx(prefs, "hint", w);
            float lastBaseline = h - insetBottom - dp(20) * scale - hDescent + pDy(prefs, "hint", h);
            float firstBaseline = lastBaseline - Math.max(0, hintDraw.size() - 1) * hStep;
            hintRect.set(hLeft, firstBaseline + hAscent, hLeft + hW, firstBaseline + hAscent + hHeight);
            chargePaint.setColor(textInk);
            chargePaint.setAlpha(178);
            chargePaint.setTextAlign(Paint.Align.LEFT);
            for (int i = 0; i < hintDraw.size(); i++) {
                c.drawText(hintDraw.get(i), hLeft, firstBaseline + i * hStep, chargePaint);
            }
        } else {
            hintRect.setEmpty();
        }

        if (editMode) drawEditorOverlay(c, w, h);
    }

    private void drawEditorOverlay(Canvas c, float w, float h) {
        int accent = home.getAccent();
        gridPaint.setStrokeWidth(Math.max(1f, 0.8f * density));
        gridPaint.setColor(ColorMath.setAlphaComponent(accent, 34));
        for (int i = 1; i < 32; i++) {
            float x = w * i / 32f;
            float y = h * i / 32f;
            c.drawLine(x, 0f, x, h, gridPaint);
            c.drawLine(0f, y, w, y, gridPaint);
        }
        String part = selectedPart;
        if (part != null) {
            RectF r = rectFor(part);
            if (!r.isEmpty()) {
                selectPaint.setStrokeWidth(2f * density);
                selectPaint.setColor(ColorMath.setAlphaComponent(accent, 230));
                editCandidate.set(r);
                editCandidate.inset(-dp(4), -dp(4));
                float cr = dp(7);
                c.drawRoundRect(editCandidate, cr, cr, selectPaint);
            }
        }
        guidePaint.setStrokeWidth(Math.max(1.5f, 1.5f * density));
        guidePaint.setColor(ColorMath.setAlphaComponent(accent, 235));
        if (!Float.isNaN(guideX)) c.drawLine(guideX, 0f, guideX, h, guidePaint);
        if (!Float.isNaN(guideY)) c.drawLine(0f, guideY, w, guideY, guidePaint);
    }

    private float dp(int v) {
        return v * density;
    }

    // ---------------------------------------------------------------- gestures

    private float upThreshold() {
        return Math.max(dp(72), getHeight() * 0.18f);
    }

    private void setSlideTranslationY(float ty) {
        currentTranslationY = ty;
        Compat.setViewTranslation(this, 0f, ty);
    }

    private void cancelSlideAnim() {
        if (slideAnim != null) {
            slideAnim.cancel();
            slideAnim = null;
        }
    }

    private void unlockNow() {
        if (unlocked) return;
        unlocked = true;
        animating = false;
        cancelSlideAnim();
        if (onUnlocked != null) onUnlocked.run();
    }

    private void animateBack() {
        animating = true;
        cancelSlideAnim();
        if (!Fx.enabled(home.p)) {
            resetDrag();
            home.cancelLockDrag();
            return;
        }
        final float startY = currentTranslationY;
        slideAnim = AnimDriver.ofFloat(startY, 0f)
            .setDuration(240L)
            .setInterpolator(sheetEase)
            .setUpdateListener(new AnimDriver.UpdateListener() {
                @Override
                public void onUpdate(float value, float fraction) {
                    setSlideTranslationY(value);
                    Compat.setViewAlpha(LockScreen.this, 1f);
                    Compat.setViewScale(LockScreen.this, 1f, 1f);
                }
            })
            .setEndListener(new AnimDriver.EndListener() {
                @Override
                public void onEnd(boolean cancelled) {
                    slideAnim = null;
                    if (!cancelled && !unlocked) {
                        animating = false;
                        setSlideTranslationY(0f);
                        home.cancelLockDrag();
                    }
                }
            });
        slideAnim.start();
    }

    /** Whole-page slider: the page keeps its opaque background and slides upward. */
    private void animateUnlock() {
        if (unlocked) return;
        animating = true;
        cancelSlideAnim();
        final float h = (float) Math.max(1, getHeight());
        if (!Fx.enabled(home.p)) {
            setSlideTranslationY(-h);
            unlockNow();
            return;
        }
        // Hand off seamlessly from the finger drag into the tile cascade so revealed
        // tiles keep gliding smoothly without any backward jump or blank blink.
        home.beginLockUnlock();
        float remaining = Compat.clamp(h + currentTranslationY, 0f, h);
        float speedBoost = Compat.clamp((-rawVy) / 3800f, 0f, 0.42f);
        long duration = Compat.clamp(
            Math.round((150f + 170f * (remaining / h)) * (1f - speedBoost)),
            130L,
            320L
        );
        slideAnim = AnimDriver.ofFloat(currentTranslationY, -h)
            .setDuration(duration)
            .setInterpolator(sheetEase)
            .setUpdateListener(new AnimDriver.UpdateListener() {
                @Override
                public void onUpdate(float value, float fraction) {
                    setSlideTranslationY(value);
                }
            })
            .setEndListener(new AnimDriver.EndListener() {
                @Override
                public void onEnd(boolean cancelled) {
                    slideAnim = null;
                    if (!cancelled) unlockNow();
                }
            });
        slideAnim.start();
    }

    private void resetDrag() {
        animating = false;
        setSlideTranslationY(0f);
        Compat.setViewAlpha(this, 1f);
        Compat.setViewScale(this, 1f, 1f);
    }

    private String hitPartAt(float x, float y) {
        float pad = dp(9);
        String best = null;
        float bestArea = Float.MAX_VALUE;
        for (int i = 0; i < PARTS.size(); i++) {
            String part = PARTS.get(i);
            RectF r = rectFor(part);
            if (r.isEmpty()) continue;
            if (x >= r.left - pad && x <= r.right + pad && y >= r.top - pad && y <= r.bottom + pad) {
                float area = Math.max(1f, r.width() * r.height());
                if (area < bestArea) {
                    bestArea = area;
                    best = part;
                }
            }
        }
        return best;
    }

    /**
     * Magnetic snap through the shared SnapAligner: every anchor (left / centre / right,
     * top / centre / bottom) of the dragged element snaps to every anchor of every other
     * element and to the canvas edges + centre lines. Falls back to the 1/32-screen grid
     * on an axis where no element target is in range. Offsets are per-mille of the screen.
     */
    private void snapEdit(String part, int rawDx, int rawDy, float w, float h, int[] out) {
        editCandidate.set(editBaseRect);
        editCandidate.offset(rawDx * w / 1000f, rawDy * h / 1000f);
        float threshold = dp(8);
        snapAligner.reset(w, h);
        for (int i = 0; i < PARTS.size(); i++) {
            String other = PARTS.get(i);
            if (other.equals(part)) continue;
            RectF r = rectFor(other);
            if (!r.isEmpty()) snapAligner.addTarget(r);
        }
        snapAligner.snap(editCandidate, threshold);
        int nx;
        int ny;
        if (snapAligner.snappedX) {
            nx = Math.round(rawDx + snapAligner.deltaX / w * 1000f);
            guideX = snapAligner.guideX;
        } else {
            guideX = Float.NaN;
            float step = 1000f / 32f;
            nx = Math.round(Math.round(rawDx / step) * step);
        }
        if (snapAligner.snappedY) {
            ny = Math.round(rawDy + snapAligner.deltaY / h * 1000f);
            guideY = snapAligner.guideY;
        } else {
            guideY = Float.NaN;
            float step = 1000f / 32f;
            ny = Math.round(Math.round(rawDy / step) * step);
        }
        out[0] = Compat.clamp(nx, -600, 600);
        out[1] = Compat.clamp(ny, -600, 600);
    }

    /**
     * Quick-align a part to the canvas edge or centre on one axis.
     * axis: 0 = horizontal, 1 = vertical. edge: 0 = left/top, 1 = centre, 2 = right/bottom.
     */
    public boolean alignPart(String part, int axis, int edge) {
        float w = (float) getWidth();
        float h = (float) getHeight();
        if (w <= 0f || h <= 0f) return false;
        RectF r = rectFor(part);
        if (r.isEmpty()) return false;
        SharedPreferences p = home.p;
        SharedPreferences.Editor e = p.edit();
        if (axis == 0) {
            float target = edge == 0 ? 0f : edge == 1 ? (w - r.width()) * .5f : w - r.width();
            int delta = Math.round((target - r.left) / w * 1000f);
            int cur = Compat.clamp(p.getInt(partKey(part, FIELD_DX), 0), -600, 600);
            e.putInt(partKey(part, FIELD_DX), Compat.clamp(cur + delta, -600, 600));
            if ("time".equals(part) && p.getBoolean("lockscreen.dateFollow", true)) {
                int dc = Compat.clamp(p.getInt(partKey("date", FIELD_DX), 0), -600, 600);
                e.putInt(partKey("date", FIELD_DX), Compat.clamp(dc + delta, -600, 600));
            }
        } else {
            float target = edge == 0 ? 0f : edge == 1 ? (h - r.height()) * .5f : h - r.height();
            int delta = Math.round((target - r.top) / h * 1000f);
            int cur = Compat.clamp(p.getInt(partKey(part, FIELD_DY), 0), -600, 600);
            e.putInt(partKey(part, FIELD_DY), Compat.clamp(cur + delta, -600, 600));
            if ("time".equals(part) && p.getBoolean("lockscreen.dateFollow", true)) {
                int dc = Compat.clamp(p.getInt(partKey("date", FIELD_DY), 0), -600, 600);
                e.putInt(partKey("date", FIELD_DY), Compat.clamp(dc + delta, -600, 600));
            }
        }
        Compat.applyPrefs(e);
        invalidate();
        return true;
    }

    private boolean handleEditTouch(MotionEvent event) {
        float w = (float) getWidth();
        float h = (float) getHeight();
        if (w <= 0f || h <= 0f) return true;
        int action = Compat.getActionMasked(event);
        if (action == MotionEvent.ACTION_DOWN) {
            String hit = hitPartAt(event.getX(), event.getY());
            // A touch directly on any element selects it and starts dragging; a
            // plain tap only leaves it selected. Swipes outside the preview scroll
            // the settings page (the preview consumes touches inside its bounds).
            selectedPart = hit;
            guideX = Float.NaN;
            guideY = Float.NaN;
            pendingPart = hit;
            editPart = hit;
            editDragging = hit != null;
            if (hit != null) {
                ViewParent vp = getParent();
                if (vp != null) vp.requestDisallowInterceptTouchEvent(true);
                editDownX = event.getX();
                editDownY = event.getY();
                editBaseDx = Compat.clamp(home.p.getInt(partKey(hit, FIELD_DX), 0), -600, 600);
                editBaseDy = Compat.clamp(home.p.getInt(partKey(hit, FIELD_DY), 0), -600, 600);
                if ("time".equals(hit)) {
                    editBaseDateDx = Compat.clamp(home.p.getInt(partKey("date", FIELD_DX), 0), -600, 600);
                    editBaseDateDy = Compat.clamp(home.p.getInt(partKey("date", FIELD_DY), 0), -600, 600);
                }
                lastEditDx = editBaseDx;
                lastEditDy = editBaseDy;
                editBaseRect.set(rectFor(hit));
                editBaseRect.offset(-editBaseDx * w / 1000f, -editBaseDy * h / 1000f);
            }
            invalidate();
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            String part = editPart;
            if (editDragging && part != null) {
                int nx = Compat.clamp(Math.round(editBaseDx + ((event.getX() - editDownX) / w * 1000f)), -600, 600);
                int ny = Compat.clamp(Math.round(editBaseDy + ((event.getY() - editDownY) / h * 1000f)), -600, 600);
                if (home.p.getBoolean(SNAP_KEY, true)) {
                    snapEdit(part, nx, ny, w, h, snapOut);
                    nx = snapOut[0];
                    ny = snapOut[1];
                } else {
                    guideX = Float.NaN;
                    guideY = Float.NaN;
                }
                if (nx != lastEditDx || ny != lastEditDy) {
                    lastEditDx = nx;
                    lastEditDy = ny;
                    Compat.applyPrefs(
                        home.p.edit()
                            .putInt(partKey(part, FIELD_DX), nx)
                            .putInt(partKey(part, FIELD_DY), ny)
                    );
                    if (onPartMoved != null) onPartMoved.onPartMoved(part, nx, ny);
                    if ("time".equals(part) && home.p.getBoolean("lockscreen.dateFollow", true)) {
                        int dateNx = Compat.clamp(editBaseDateDx + (nx - editBaseDx), -600, 600);
                        int dateNy = Compat.clamp(editBaseDateDy + (ny - editBaseDy), -600, 600);
                        Compat.applyPrefs(
                            home.p.edit()
                                .putInt(partKey("date", FIELD_DX), dateNx)
                                .putInt(partKey("date", FIELD_DY), dateNy)
                        );
                        if (onPartMoved != null) onPartMoved.onPartMoved("date", dateNx, dateNy);
                    }
                }
                invalidate();
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            ViewParent vp = getParent();
            if (vp != null) vp.requestDisallowInterceptTouchEvent(false);
            if (editDragging) {
                String part = editPart;
                editDragging = false;
                guideX = Float.NaN;
                guideY = Float.NaN;
                snapAligner.end();
                if (part != null && onPartMoved != null) {
                    onPartMoved.onPartMoved(part, lastEditDx, lastEditDy);
                }
                invalidate();
            }
            editPart = null;
            pendingPart = null;
            return true;
        }
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (editMode) return handleEditTouch(event);
        if (preview) return false;
        if (unlocked) return true;
        int action = Compat.getActionMasked(event);
        if (action == MotionEvent.ACTION_DOWN) {
            if (animating) {
                cancelSlideAnim();
                resetDrag();
            }
            dragging = true;
            // Raw screen coordinates: the view itself translates under the finger,
            // so local event.y would double-count the movement and lag/run away.
            downY = event.getRawY();
            lastY = event.getRawY();
            lastMoveTime = event.getEventTime();
            rawVy = 0f;
            setSlideTranslationY(0f);
            Compat.setViewAlpha(this, 1f);
            Compat.setViewScale(this, 1f, 1f);
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (!dragging) return true;
            long now = event.getEventTime();
            long dt = now - lastMoveTime;
            if (dt > 0L) {
                float instant = (event.getRawY() - lastY) * 1000f / dt;
                rawVy = rawVy * 0.3f + instant * 0.7f;
                lastMoveTime = now;
                lastY = event.getRawY();
            }
            // Exact 1:1 follow while sliding up; softly scrub desktop tiles behind the sheet.
            float ty = Math.min(0f, event.getRawY() - downY);
            setSlideTranslationY(ty);
            if (ty < 0f) {
                float progress = Compat.clamp(-ty / (float) Math.max(1, getHeight()), 0f, 1f);
                home.onLockDrag(progress);
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP) {
            finishDrag(event, null);
            return true;
        } else if (action == MotionEvent.ACTION_CANCEL) {
            finishDrag(event, Boolean.FALSE);
            return true;
        }
        return true;
    }

    private void finishDrag(MotionEvent event, Boolean committed) {
        if (!dragging) return;
        dragging = false;
        float dy = event.getRawY() - downY;
        if (event.getEventTime() - lastMoveTime > 100L) rawVy = 0f;
        boolean commit;
        if (committed != null) {
            commit = committed.booleanValue();
        } else {
            commit = (-dy > upThreshold()) || (rawVy < -900f && -dy > dp(24));
        }
        if (commit) animateUnlock();
        else animateBack();
    }
}
