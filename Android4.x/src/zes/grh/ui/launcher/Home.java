package zes.grh.ui.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.provider.Settings;
import android.text.InputFilter;
import zes.grh.compat.LitePair;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import zes.grh.R;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.anim.Fx;
import zes.grh.core.anim.Motion;
import zes.grh.core.HomeReturnPolicy;
import zes.grh.core.OrientationPolicy;
import zes.grh.core.grid.Board;
import zes.grh.core.grid.Layout;
import zes.grh.core.grid.Span;
import zes.grh.core.grid.Tile;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.Visuals;
import zes.grh.ui.drawer.Drawer;
import zes.grh.ui.drawer.ReadingIndex;
import zes.grh.ui.settings.AppTileEditor;
import zes.grh.ui.settings.BackupPanel;
import zes.grh.ui.settings.DialogCorners;
import zes.grh.ui.settings.Panel;
import zes.grh.ui.settings.PermissionsPanel;
import zes.grh.ui.settings.SettingsHistory;
import zes.grh.ui.settings.SettingsPanel;
import zes.grh.ui.settings.WidgetLayoutEditor;
import zes.grh.ui.settings.WidgetTune;
import zes.grh.widget.WidgetSpacing;
import zes.grh.widget.Widgets;
import zes.grh.widget.controls.Controls;
import zes.grh.widget.controls.ControlsLayout;
import zes.grh.widget.controls.MusicLayout;
import zes.grh.widget.weather.Weather;

/**
 * 1:1 pure-Java port of the main 35Garaho Home activity (Legacy4 tier).
 *
 * <p>This pure-Java port extends plain {@link Activity}, reproduces the original support-library
 * back-press / system-bar behaviour with the Android framework plus guarded reflection, and
 * replaces the original async scopes with {@link AsyncPool} main-thread delivery. Everything
 * else follows the original structure and draw / gesture / widget / backup / lock-screen paths.</p>
 */
public class Home extends Activity {
    private static final String KEY_LOCK_SHOWING = "lockscreen.showing";
    private static final String KEY_PENDING_WIDGET_ID = "pendingWidgetId";
    private static final String KEY_PENDING_BIND_ID = "pendingBindWidgetId";
    private static final String KEY_PENDING_BIND_PROVIDER = "pendingBindProvider";
    private static final String KEY_PENDING_CONFIGURE_ID = "pendingConfigureWidgetId";
    private static final int REQUEST_PICK_APPWIDGET = 540;
    private static final int REQUEST_CONFIGURE_APPWIDGET = 542;
    private static final int REQUEST_BIND_APPWIDGET = 543;
    private static final int REQUEST_RECONFIGURE_APPWIDGET = 544;
    private static final int REQUEST_LOCK_WALLPAPER = 541;
    private static final int REQUEST_BACKUP_EXPORT = 410;
    private static final int REQUEST_BACKUP_IMPORT = 411;
    private static final int REQUEST_FONT_INSTALL = 401;

    // Public state shared with the Board, Drawer, LockScreen, panels and animation engines.
    public SharedPreferences p;
    public Desktop model;
    public Board board;
    public zes.grh.garaho.GarahoHomeCoordinator garaho;
    public Visuals visuals;
    public Motion motion;
    public Widgets widgets;
    public Controls controls;
    public Weather weather;
    public FrameLayout root;

    private final Runnable changedCallback = new Runnable() {
        @Override
        public void run() {
            changed();
        }
    };

    // --- launcher apps (API 21+ via reflection; PackageManager fallback on API 14-20) ---------
    private Object launcherApps = null;
    private Object userHandle = null;
    private boolean packageReceiverRegistered = false;
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            reload();
        }
    };

    // --- third-party app widget hosting ------------------------------------------------------
    private BoardWidgetHost host = null;
    private Context widgetLightCtx = null;
    private Context widgetDarkCtx = null;
    private boolean modelLoaded = false;
    private int pendingWidgetIdMem = 0;
    private int pendingBindWidgetIdMem = 0;
    private ComponentName pendingBindProviderMem = null;
    private int pendingConfigureWidgetIdMem = 0;
    private final HashSet<Integer> activeAddingWidgetIds = new HashSet<Integer>();
    private final ArrayList<LitePair<Integer, AppWidgetProviderInfo>> pendingAddedWidgets =
            new ArrayList<LitePair<Integer, AppWidgetProviderInfo>>();
    private boolean hostListening = false;
    private boolean ensureWidgetsPosted = false;
    private FrameLayout widgetLayer = null;
    public HashMap<String, BoardWidgetView> widgetViews = new HashMap<String, BoardWidgetView>();
    private final HashSet<Integer> widgetUpdated = new HashSet<Integer>();
    // The host still listens while the return runs. Defer explicit provider refreshes
    // so they cannot race the first frame or relayout a tile during its handoff.
    private boolean widgetRefreshDue = false;
    private final Runnable refreshHostedWidgets = new Runnable() {
        @Override
        public void run() {
            if (widgetRefreshDue && !isFinishing() && !isDestroyedCompat()) {
                widgetRefreshDue = false;
                for (int i = 0; i < model.tiles.size(); i++) {
                    Tile tile = model.tiles.get(i);
                    if (tile.id.startsWith("widget/")) {
                        Integer wid = parseIntOrNull(substringAfter(tile.id, '/'));
                        if (wid != null) forceWidgetUpdate(wid.intValue());
                    }
                }
            }
        }
    };
    private final HashSet<String> widgetMissing = new HashSet<String>();
    /** Last in-memory AppWidget bind/configure/view-load error for on-device diagnostics. */
    public String lastWidgetError = null;

    private void recordWidgetError(String stage, Throwable err) {
        lastWidgetError = err != null ? stage + " (" + err.getClass().getSimpleName() + ")" : stage;
    }
    /** Set whenever the board invalidates; gates the per-frame host-view sync. */
    public boolean widgetsDirty = true;
    private final RectF widgetRect = new RectF();
    private final float[] widgetFx = new float[2];
    private final ArrayList<String> widgetLive = new ArrayList<String>();
    private final ArrayList<String> widgetStale = new ArrayList<String>();
    private final Runnable ensureWidgetsRunnable = new Runnable() {
        @Override
        public void run() {
            ensureWidgetsPosted = false;
            ensureWidgetViews();
        }
    };

    // --- drawer / lock / overlays -------------------------------------------------------------
    private Drawer openDrawer = null;
    private Dialog hiddenSettingsDialog = null;
    private boolean homeResetPending = false;
    private AsyncPool.Task scan = null;
    private LockScreen lockScreen = null;
    private boolean lockArmed = false;
    private boolean lockUnlockWaveStarted = false;
    private final BroadcastReceiver lockReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && Intent.ACTION_SCREEN_OFF.equals(intent.getAction())
                    && p.getBoolean("lockscreen.enabled", false)) {
                lockArmed = true;
            }
        }
    };
    private HashMap<String, Drawable> glyphsCache = null;
    private HashMap<String, String> builtinLabelsCache = null;
    private String missingWidgetLabelCache = null;

    // --- painting -----------------------------------------------------------------------------
    private final Path tileClip = new Path();
    private final Paint caption = makeCaptionPaint();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF dest = new RectF();
    private final RectF layerTmp = new RectF();
    private final RectTilePainter rectPainter = new RectTilePainter();
    private final HashMap<String, RectTileSpec> rectSpecs = new HashMap<String, RectTileSpec>(4);

    private View drawerDimScrim = null;
    private float labelGap = 0f;
    private final HashMap<String, Integer> tileAlphas = new HashMap<String, Integer>();
    private final HashMap<String, float[]> widgetPads = new HashMap<String, float[]>();
    private final HashMap<String, float[]> widgetTune = new HashMap<String, float[]>();

    private SpacePicker spacePicker = null;
    private int lastWindowBarSig = Integer.MIN_VALUE;
    private boolean pendingBarsRefresh = false;
    private final ArrayList<AsyncPool.Task> tasks = new ArrayList<AsyncPool.Task>();
    private boolean destroyedFlag = false;

    private static Paint makeCaptionPaint() {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(Paint.Align.CENTER);
        return p;
    }

    /** Public accessors mirroring the original computed properties ink / accent / icon(a:App). */
    public int getInk() { return visuals.getInk(); }
    public int getAccent() { return visuals.getAccent(); }
    /** Home label text colour: custom RGB when enabled, otherwise the theme ink. */
    public int getTextInk() { return visuals.getTextInk(); }
    /** App Drawer text colour: follows Home or uses the independent drawer RGB. */
    public int getDrawerTextInk() { return visuals.getDrawerTextInk(); }
    public Bitmap icon(App a) { return visuals.icon(a.component); }

    /** Newest-API helper context for AppWidget RemoteViews inflation (kept factory-free). */
    private static final class WidgetContext extends ContextThemeWrapper {
        private LayoutInflater plain = null;
        private final Context appContext;

        WidgetContext(Context base, int themeRes, Context appContext) {
            super(base, themeRes);
            this.appContext = appContext;
        }

        @Override
        public Object getSystemService(String name) {
            if (Context.LAYOUT_INFLATER_SERVICE.equals(name)) {
                if (plain == null) {
                    plain = LayoutInflater.from(appContext).cloneInContext(this);
                }
                return plain;
            }
            return super.getSystemService(name);
        }
    }

    /**
     * Inflation context for hosted AppWidgets. The Activity's LayoutInflater carries a themed
     * factory; handing that to RemoteViews can leave widgets blank, half-drawn or stuck on
     * "loading" list rows. This wrapper keeps the Activity as base and hands out a factory-free
     * inflater cloned from applicationContext, following the launcher's dark/light mode.
     */
    private Context widgetInflationContext() {
        boolean darkMode = false;
        try {
            darkMode = visuals.isDark();
        } catch (Throwable ignored) {
            darkMode = false;
        }
        Context cached = darkMode ? widgetDarkCtx : widgetLightCtx;
        if (cached != null) return cached;
        int themeRes = darkMode
                ? android.R.style.Theme_DeviceDefault_NoActionBar
                : android.R.style.Theme_DeviceDefault_Light_NoActionBar;
        Context created = new WidgetContext(this, themeRes, getApplicationContext());
        if (darkMode) widgetDarkCtx = created; else widgetLightCtx = created;
        return created;
    }

    private BoardWidgetHost host() {
        if (host == null) {
            host = new BoardWidgetHost(this, 0x0A, new BoardWidgetHost.ContextProvider() {
                @Override
                public Context getViewContext() {
                    return widgetInflationContext();
                }
            });
        }
        return host;
    }

    private HashMap<String, Drawable> glyphs() {
        if (glyphsCache == null) {
            HashMap<String, Drawable> map = new HashMap<String, Drawable>();
            Drawable settings = Compat.getDrawable(this, R.drawable.ic_settings);
            if (settings != null) map.put("settings", settings.mutate());
            Drawable drawer = Compat.getDrawable(this, R.drawable.ic_drawer);
            if (drawer != null) map.put("drawer", drawer.mutate());
            glyphsCache = map;
        }
        return glyphsCache;
    }

    private HashMap<String, String> builtinLabels() {
        if (builtinLabelsCache == null) {
            HashMap<String, String> m = new HashMap<String, String>();
            m.put("settings", getString(title("settings")));
            m.put("drawer", getString(title("drawer")));
            builtinLabelsCache = m;
        }
        return builtinLabelsCache;
    }

    private String missingWidgetLabel() {
        if (missingWidgetLabelCache == null) {
            missingWidgetLabelCache = getString(R.string.widget_host_failed);
        }
        return missingWidgetLabelCache;
    }

    private void initLauncherApps() {
        if (Build.VERSION.SDK_INT < 21) return;
        try {
            Object svc = getSystemService("launcher_apps");
            Object uh = Class.forName("android.os.Process").getMethod("myUserHandle").invoke(null);
            if (svc != null && uh != null) {
                launcherApps = svc;
                userHandle = uh;
            }
        } catch (Throwable ignored) {
            launcherApps = null;
            userHandle = null;
        }
    }

    @Override
    protected void attachBaseContext(Context base) {
        // The legacy tier has no support-library locale manager, so the selected language
        // is applied by wrapping the base context with the saved locale.
        p = base.getSharedPreferences("desktop", MODE_PRIVATE);
        String tag = p.getString("lang", "");
        if (tag == null) tag = "";
        if ((tag.length() == 0)) {
            // Clearing the language must also restore the process default that
            // Compat.wrapLocaleContext set for the previous language.
            try {
                Locale system = Resources.getSystem().getConfiguration().locale;
                if (system != null) Locale.setDefault(system);
            } catch (Throwable ignored) {
            }
            super.attachBaseContext(base);
        } else {
            super.attachBaseContext(Compat.wrapLocaleContext(base, tag));
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (p == null) p = getSharedPreferences("desktop", MODE_PRIVATE);
        applyScreenOrientation();
        SettingsHistory.trimLegacy(p);
        initLauncherApps();
        model = new Desktop(p);
        root = new FrameLayout(this);
        board = new Board(this);
        visuals = new Visuals(this, p, changedCallback);
        motion = new Motion(this, p, root, board);
        widgets = new Widgets(this, p, changedCallback);
        controls = new Controls(this, p, changedCallback);
        weather = new Weather(this, p, changedCallback);
        widgetLayer = new FrameLayout(this);
        drawerDimScrim = new View(this);
        drawerDimScrim.setBackgroundColor(Color.BLACK);
        Compat.setViewAlpha(drawerDimScrim, 0f);
        drawerDimScrim.setVisibility(View.GONE);
        drawerDimScrim.setClickable(false);
        setImportantForAccessibilityCompat(drawerDimScrim, View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        Compat.setFitsSystemWindows(root, false);
        root.setClipToPadding(false);
        root.setClipChildren(false);
        root.setPadding(0, 0, 0, 0);
        root.addView(board, -1, -1);
        // Widget host views render above the board but below drawer/lock/panels; the
        // layer never consumes touches so the board keeps every gesture.
        widgetLayer.setClickable(false);
        root.addView(widgetLayer, -1, -1);
        garaho = new zes.grh.garaho.GarahoHomeCoordinator(this, root);
        garaho.attachToHome();
        setContentView(root);
        bars();
        try {
            registerReceiver(lockReceiver, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        } catch (Throwable ignored) {
        }
        registerPackageReceiver();
        reload();
        loadFont();
        if (state != null) {
            pendingWidgetIdMem = state.getInt(KEY_PENDING_WIDGET_ID, p.getInt(KEY_PENDING_WIDGET_ID, 0));
            pendingBindWidgetIdMem = state.getInt(KEY_PENDING_BIND_ID, p.getInt(KEY_PENDING_BIND_ID, 0));
            String flat = state.getString(KEY_PENDING_BIND_PROVIDER);
            if (flat == null) flat = p.getString(KEY_PENDING_BIND_PROVIDER, null);
            pendingBindProviderMem = (flat != null && flat.length() > 0) ? ComponentName.unflattenFromString(flat) : null;
            pendingConfigureWidgetIdMem = state.getInt(KEY_PENDING_CONFIGURE_ID, p.getInt(KEY_PENDING_CONFIGURE_ID, 0));
        } else {
            pendingWidgetIdMem = p.getInt(KEY_PENDING_WIDGET_ID, 0);
            pendingBindWidgetIdMem = p.getInt(KEY_PENDING_BIND_ID, 0);
            String flat = p.getString(KEY_PENDING_BIND_PROVIDER, null);
            pendingBindProviderMem = (flat != null && flat.length() > 0) ? ComponentName.unflattenFromString(flat) : null;
            pendingConfigureWidgetIdMem = p.getInt(KEY_PENDING_CONFIGURE_ID, 0);
        }
        boolean restoreLock = state != null && state.getBoolean(KEY_LOCK_SHOWING, false);
        if (restoreLock || (state == null && p.getBoolean("lockscreen.enabled", false))) {
            showLockScreen();
        }
    }

    /** Package-change broadcasts replace the API 21+ LauncherApps.Callback (reflection-free). */
    private void registerPackageReceiver() {
        if (packageReceiverRegistered) return;
        try {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_PACKAGE_ADDED);
            filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
            filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
            filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
            filter.addDataScheme("package");
            registerReceiver(packageReceiver, filter);
            packageReceiverRegistered = true;
        } catch (Throwable ignored) {
        }
    }

    private void unregisterPackageReceiver() {
        if (!packageReceiverRegistered) return;
        packageReceiverRegistered = false;
        try {
            unregisterReceiver(packageReceiver);
        } catch (Throwable ignored) {
        }
    }

    public void loadFont() {
        AsyncPool.Task task = AsyncPool.ioToMain(new AsyncPool.Producer<Object>() {
            @Override
            public Object run() {
                FontManager.load(Home.this, p.getInt("font", 0));
                return null;
            }
        }, new AsyncPool.Consumer<Object>() {
            @Override
            public void accept(Object value) {
                changed();
            }
        });
        track(task);
    }

    public void reload() {
        if (scan != null) scan.cancel();
        scan = AsyncPool.ioToMain(new AsyncPool.Producer<ArrayList<App>>() {
            @Override
            public ArrayList<App> run() {
                return loadInstalledApps();
            }
        }, new AsyncPool.Consumer<ArrayList<App>>() {
            @Override
            public void accept(ArrayList<App> apps) {
                if (apps == null) return;
                visuals.clearIcons();
                model.load(apps);
                board.rebuild();
                modelLoaded = true;
                if (!pendingAddedWidgets.isEmpty()) {
                    ArrayList<LitePair<Integer, AppWidgetProviderInfo>> queued =
                            new ArrayList<LitePair<Integer, AppWidgetProviderInfo>>(pendingAddedWidgets);
                    pendingAddedWidgets.clear();
                    for (int i = 0; i < queued.size(); i++) {
                        LitePair<Integer, AppWidgetProviderInfo> item = queued.get(i);
                        addWidgetTile(item.first.intValue(), item.second);
                    }
                }
                purgeOrphanWidgetIds();
                reconcileWidgetViews();
                ensureWidgetViews();
                if (openDrawer != null) openDrawer.refresh();
            }
        });
    }

    /**
     * Enumerate launcher applications on the IO thread: LauncherApps via reflection on API 21+,
     * PackageManager MAIN/LAUNCHER query on API 14-20. Applies reading index, readings override,
     * distinct-by-id and key/name sort exactly like the original IO block.
     */
    private ArrayList<App> loadInstalledApps() {
        String setting = p.getString("lang", "");
        if (setting == null) setting = "";
        Locale readingLocale;
        if ((setting.length() == 0)) {
            Configuration cfg = getResources().getConfiguration();
            readingLocale = cfg.locale;
            if (readingLocale == null) readingLocale = Locale.getDefault();
        } else {
            readingLocale = Compat.parseLocaleTag(setting);
        }
        ReadingIndex index = new ReadingIndex(getApplicationContext(), readingLocale);
        JSONObject readings;
        try {
            readings = new JSONObject(p.getString("readings", "{}"));
        } catch (Throwable t) {
            readings = new JSONObject();
        }
        ArrayList<ComponentName> components = new ArrayList<ComponentName>();
        ArrayList<String> labels = new ArrayList<String>();
        if (launcherApps != null && Build.VERSION.SDK_INT >= 21) {
            try {
                Class<?> userCls = Class.forName("android.os.UserHandle");
                Method listMethod = launcherApps.getClass().getMethod("getActivityList", String.class, userCls);
                List<?> list = (List<?>) listMethod.invoke(launcherApps, new Object[]{null, userHandle});
                if (list != null) {
                    for (int i = 0; i < list.size(); i++) {
                        Object info = list.get(i);
                        ComponentName cn = null;
                        try {
                            cn = (ComponentName) info.getClass().getMethod("getComponentName").invoke(info);
                        } catch (Throwable ignored) {
                        }
                        if (cn == null || getPackageName().equals(cn.getPackageName())) continue;
                        String name = null;
                        try {
                            Object l = info.getClass().getMethod("getLabel").invoke(info);
                            if (l != null) name = l.toString();
                        } catch (Throwable ignored) {
                        }
                        if (name == null) name = cn.getPackageName();
                        components.add(cn);
                        labels.add(name);
                    }
                }
            } catch (Throwable ignored) {
                components.clear();
                labels.clear();
            }
        }
        if (components.isEmpty()) {
            try {
                Intent launcherIntent = new Intent(Intent.ACTION_MAIN);
                launcherIntent.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> resolved = getPackageManager().queryIntentActivities(launcherIntent, 0);
                if (resolved != null) {
                    for (int i = 0; i < resolved.size(); i++) {
                        ResolveInfo ri = resolved.get(i);
                        if (ri == null || ri.activityInfo == null) continue;
                        if (getPackageName().equals(ri.activityInfo.packageName)) continue;
                        ComponentName cn = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
                        String name = null;
                        try {
                            CharSequence cs = ri.loadLabel(getPackageManager());
                            if (cs != null) name = cs.toString();
                        } catch (Throwable ignored) {
                        }
                        if (name == null) name = cn.getPackageName();
                        components.add(cn);
                        labels.add(name);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        ArrayList<App> raw = new ArrayList<App>(components.size());
        for (int i = 0; i < components.size(); i++) {
            ComponentName cn = components.get(i);
            String name = labels.get(i);
            String reading;
            try {
                reading = readings.optString(cn.flattenToString(), name);
            } catch (Throwable t) {
                reading = name;
            }
            raw.add(new App(cn, name, index.key(reading), index.group(reading)));
        }
        LinkedHashMap<String, App> distinct = new LinkedHashMap<String, App>();
        for (int i = 0; i < raw.size(); i++) {
            App a = raw.get(i);
            if (!distinct.containsKey(a.id)) distinct.put(a.id, a);
        }
        ArrayList<App> apps = new ArrayList<App>(distinct.values());
        Collections.sort(apps, new Comparator<App>() {
            @Override
            public int compare(App a, App b) {
                int c = a.key.compareTo(b.key);
                if (c != 0) return c;
                return a.name.compareTo(b.name);
            }
        });
        return apps;
    }

    public void changed() {
        if (board == null) return;
        Iterator<Drawable> it = glyphs().values().iterator();
        while (it.hasNext()) {
            Compat.setTint(it.next(), getInk());
        }
        board.invalidateNextFrame();
        if (openDrawer != null) openDrawer.redraw();
        if (lockScreen != null) lockScreen.invalidate();
    }

    private void readWidgetPads() {
        widgetPads.clear();
        float d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < WidgetSpacing.IDS.size(); i++) {
            String id = WidgetSpacing.IDS.get(i);
            int[] dp = WidgetSpacing.resolve(p, id);
            widgetPads.put(id, new float[]{dp[0] * d, dp[1] * d, dp[2] * d, dp[3] * d});
        }
    }

    public void applyWidgetPadding() {
        readWidgetPads();
        board.invalidate();
    }

    private void readWidgetTune() {
        widgetTune.clear();
        float d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < WidgetTargets.WIDGETS.size(); i++) {
            String id = WidgetTargets.WIDGETS.get(i);
            widgetTune.put(id, new float[]{
                    WidgetTune.scale(p, id) / 100f,
                    WidgetTune.dx(p, id) * d,
                    WidgetTune.dy(p, id) * d
            });
        }
    }

    public void applyWidgetTune() {
        readWidgetTune();
        board.invalidate();
    }

    private void readRectTileSpecs() {
        for (int i = 0; i < RectTileSpec.SIZES.size(); i++) {
            String key = RectTileSpec.SIZES.get(i);
            rectSpecs.put(key, RectTileSpec.load(p, key));
        }
    }

    private RectTileSpec rectSpecFor(Span s) {
        if (s == null) return null;
        String key = RectTileSpec.sizeKeyFor(s.w, s.h);
        if (key == null) return null;
        RectTileSpec spec = rectSpecs.get(key);
        if (spec == null) {
            spec = RectTileSpec.load(p, key);
            rectSpecs.put(key, spec);
        }
        return spec;
    }

    public void prepare() {
        readRectTileSpecs();
        builtinLabels();
        labelGap = p.getInt("labelGap", 14) * getResources().getDisplayMetrics().density;
        readWidgetPads();
        readWidgetTune();
        tileAlphas.clear();
        try {
            JSONObject obj = new JSONObject(p.getString("tile.opacity", "{}"));
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                int value = obj.optInt(key, -1);
                if (key.length() >= 1 && key.length() <= 512 && value >= 0 && value <= 100) {
                    tileAlphas.put(key, Integer.valueOf(value));
                }
            }
        } catch (Throwable ignored) {
        }
        Iterator<Drawable> it = glyphs().values().iterator();
        while (it.hasNext()) {
            Compat.setTint(it.next(), getInk());
        }
        if (openDrawer == null) visuals.prepare(board.getWidth(), board.getHeight(), board.sizes);
    }

    public void background(Canvas c) {
        visuals.background(c);
    }

    private void iconBounds(RectF r, boolean hasLabel) {
        float u = Math.min(r.width(), r.height());
        caption.setTextSize(Math.min(u * .18f, visuals.getLabelSp() * getResources().getDisplayMetrics().scaledDensity));
        float gap = hasLabel ? Math.min(labelGap, u * .25f) : 0f;
        float reserve = hasLabel ? caption.descent() - caption.ascent() + gap : 0f;
        float side = Math.min(u * visuals.getIconScale(), Math.max(1f, u * (hasLabel ? .91f : 1f) - reserve));
        float cx = r.centerX();
        float cy = r.centerY() - reserve / 2;
        dest.set(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2);
    }

    private void iconBounds(RectF r) {
        iconBounds(r, visuals.getLabels());
    }

    /** The transition anchor must coincide with the painted icon, including custom rectangular spans. */
    private boolean measureAppIcon(RectF r, boolean show, Span s) {
        RectTileSpec rectSpec = rectSpecFor(s);
        if (rectSpec != null) {
            rectPainter.measureIcon(rectSpec, r, dest);
            return true;
        }
        iconBounds(r, show);
        return false;
    }

    public void paintTile(Canvas c, Span s, RectF r, boolean pressed) {
        paintTile(c, s, r, pressed, visuals.getLabels(), pressed ? 1f : 0f, false);
    }

    public void paintTile(Canvas c, Span s, RectF r, boolean pressed, boolean showLabels) {
        paintTile(c, s, r, pressed, showLabels, pressed ? 1f : 0f, false);
    }

    public void paintTile(Canvas c, Span s, RectF r, boolean pressed, boolean showLabels, float press) {
        paintTile(c, s, r, pressed, showLabels, press, false);
    }

    public void paintTile(Canvas c, Span s, RectF r, boolean pressed, boolean showLabels,
                          float press, boolean ignoreMotion) {
        // Third-party widgets render through a layered AppWidgetHostView. When healthy, leave
        // the backdrop unobstructed (unless the user explicitly set a custom tile opacity); if
        // the provider was uninstalled or came from another device's backup, draw a clear card
        // so the tile is never an invisible hole and can still be long-pressed or removed.
        if (s.tile.id.startsWith("widget/")) {
            Integer customAlpha = tileAlphas.get(s.tile.id);
            boolean missing = widgetMissing.contains(s.tile.id);
            if (!missing && customAlpha == null) return;
            int sc = c.save();
            if (!ignoreMotion) motion.transform(c, r, s.tile.id, s.x);
            visuals.tile(c, r, pressed, customAlpha);
            if (missing) {
                caption.setTypeface(FontManager.current);
                caption.setTextAlign(Paint.Align.CENTER);
                caption.clearShadowLayer();
                caption.setTextSize(Math.min(Math.min(r.width(), r.height()) * .16f,
                        13f * getResources().getDisplayMetrics().scaledDensity));
                caption.setColor(getInk());
                String msg = missingWidgetLabel();
                c.drawText(msg, r.centerX(), r.centerY() - (caption.ascent() + caption.descent()) * .5f, caption);
            }
            c.restoreToCount(sc);
            return;
        }
        int saveCount = c.save();
        if (!ignoreMotion) motion.transform(c, r, s.tile.id, s.x);
        if (press > 0f) {
            float pr = Compat.clamp(press, 0f, 1f);
            float pressScale = 1f - .03f * pr;
            c.scale(pressScale, pressScale, r.centerX(), r.centerY());
        }
        Integer perTile = tileAlphas.get(s.tile.id);
        int effBg = perTile != null ? perTile.intValue() : board.layerConfig.effectiveBgOpacity(s.tile.id);
        visuals.tile(c, r, pressed, effBg != 100 ? Integer.valueOf(effBg) : perTile);
        String id = s.tile.id;
        if (!s.tile.isApp() && !"drawer".equals(id) && !"settings".equals(id) && !"control_center".equals(id)) {
            tileClip.rewind();
            float radius = Math.min(visuals.getRadius(), Math.min(r.width(), r.height()) / 2);
            if (radius > 0) {
                tileClip.addRoundRect(r, radius, radius, Path.Direction.CW);
                try {
                    c.clipPath(tileClip);
                } catch (UnsupportedOperationException ignored) {
                }
            } else {
                c.clipRect(r);
            }
            float[] pad = widgetPads.get(id);
            float maxX = r.width() * .45f;
            float maxY = r.height() * .45f;
            float pl = Math.min(pad != null ? pad[0] : 0f, maxX);
            float pr = Math.min(pad != null ? pad[2] : 0f, maxX);
            float pt = Math.min(pad != null ? pad[1] : 0f, maxY);
            float pb = Math.min(pad != null ? pad[3] : 0f, maxY);
            float[] tune = widgetTune.get(id);
            boolean tuned = tune != null && (tune[0] != 1f || tune[1] != 0f || tune[2] != 0f);
            if (tuned) {
                // Tune only the widget content, around the tile centre; the tile background
                // and its rounded clip above stay in place.
                c.save();
                c.translate(tune[1], tune[2]);
                c.scale(tune[0], tune[0], r.centerX(), r.centerY());
            }
            c.translate(r.left + pl, r.top + pt);
            float w = Math.max(1f, r.width() - pl - pr);
            float h = Math.max(1f, r.height() - pt - pb);
            if ("music".equals(id) || "controls".equals(id)) {
                controls.draw(id, c, w, h, s.h == 4, getTextInk(), getAccent(), FontManager.current);
            } else if ("weather".equals(id)) {
                weather.draw(c, w, h, getTextInk(), getAccent(), FontManager.current, s.h == 4);
            } else {
                widgets.draw(id, c, w, h, s.w, s.h, getTextInk(), getAccent(), FontManager.current);
            }
            if (tuned) c.restore();
            c.restoreToCount(saveCount);
            return;
        }
        App app = model.installed.get(id);
        String label = app != null ? app.name : builtinLabels().get(id);
        if (label == null) label = "";
        boolean show = showLabels;
        float u = Math.min(r.width(), r.height());
        float cx = r.centerX();
        float tileIconAlpha = ignoreMotion ? 1f : motion.tileIconAlpha(id);
        RectTileSpec rectSpec = app != null ? rectSpecFor(s) : null;
        if (app != null && rectSpec != null) {
            rectPainter.draw(c, rectSpec, r, icon(app), label, getTextInk(), FontManager.current,
                    show, visuals, tileIconAlpha);
            c.restoreToCount(saveCount);
            return;
        }
        caption.setTypeface(FontManager.current);
        caption.setTextAlign(Paint.Align.CENTER);
        measureAppIcon(r, show, app != null ? s : null);
        if (app != null) {
            Bitmap bmp = icon(app);
            if (bmp != null && tileIconAlpha > 0.005f) {
                if (tileIconAlpha >= 0.995f) {
                    visuals.drawIconShadow(c, bmp, dest);
                    c.drawBitmap(bmp, null, dest, paint);
                } else {
                    float pad = Math.max(dest.width(), dest.height()) * .25f;
                    int layer = Compat.saveLayerAlpha(c, layerTmp,
                            dest.left - pad, dest.top - pad, dest.right + pad, dest.bottom + pad,
                            Compat.clamp(Math.round(tileIconAlpha * 255f), 0, 255));
                    visuals.drawIconShadow(c, bmp, dest);
                    c.drawBitmap(bmp, null, dest, paint);
                    c.restoreToCount(layer);
                }
            }
        } else if (tileIconAlpha > 0.005f) {
            Bitmap customGlyph = ("settings".equals(id) || "drawer".equals(id))
                    ? visuals.glyphIcon(id) : null;
            if (customGlyph != null) {
                if (tileIconAlpha >= 0.995f) {
                    visuals.drawIconShadow(c, customGlyph, dest);
                    c.drawBitmap(customGlyph, null, dest, paint);
                } else {
                    float pad = Math.max(dest.width(), dest.height()) * .25f;
                    int layer = Compat.saveLayerAlpha(c, layerTmp,
                            dest.left - pad, dest.top - pad, dest.right + pad, dest.bottom + pad,
                            Compat.clamp(Math.round(tileIconAlpha * 255f), 0, 255));
                    visuals.drawIconShadow(c, customGlyph, dest);
                    c.drawBitmap(customGlyph, null, dest, paint);
                    c.restoreToCount(layer);
                }
            } else {
                Drawable glyph = glyphs().get(id);
                if (glyph != null) {
                    glyph.setAlpha(Compat.clamp(Math.round(tileIconAlpha * 255f), 0, 255));
                    glyph.setBounds(Math.round(dest.left), Math.round(dest.top),
                            Math.round(dest.right), Math.round(dest.bottom));
                    glyph.draw(c);
                    glyph.setAlpha(255);
                }
            }
        }
        if (show) {
            caption.setColor(getTextInk());
            // Auto (theme) text over any wallpaper sits on an arbitrary photo: add the
            // subtle paint-only shadow only when the resolved ink is light (5.0
            // textAutoShadow parity). Custom RGB text keeps no shadow.
            boolean labelShadow = visuals.getTextAutoShadow();
            if (labelShadow) {
                float sd = getResources().getDisplayMetrics().density;
                caption.setShadowLayer(2.5f * sd, 0f, 1.2f * sd, 0x99000000);
            } else {
                caption.clearShadowLayer();
            }
            int n = caption.breakText(label, true, r.width() * .88f, null);
            float y = dest.bottom + Math.min(labelGap, u * .25f) - caption.ascent();
            if (n == label.length()) {
                c.drawText(label, cx, y, caption);
            } else {
                float ell = caption.measureText("\u2026");
                int k = caption.breakText(label, true, Math.max(0f, r.width() * .88f - ell), null);
                if (k > 0 && Character.isHighSurrogate(label.charAt(k - 1))) k--;
                float tw = caption.measureText(label, 0, k);
                c.drawText(label, 0, k, cx - ell * .5f, y, caption);
                c.drawText("\u2026", cx + tw * .5f, y, caption);
            }
            if (labelShadow) caption.clearShadowLayer();
        }
        c.restoreToCount(saveCount);
    }

    public int title(String id) {
        if ("clock".equals(id)) return R.string.z_clock;
        if ("weather".equals(id)) return R.string.z_weather;
        if ("music".equals(id)) return R.string.z_music;
        if ("controls".equals(id)) return R.string.z_controls;
        if ("alarm".equals(id)) return R.string.z_alarm;
        if ("calendar".equals(id)) return R.string.z_calendar;
        if ("drawer".equals(id)) return R.string.z_drawer;
        return R.string.z_settings;
    }

    public void toast(int id) {
        Toast.makeText(this, id, Toast.LENGTH_LONG).show();
    }

    public void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    /** Fallback for the down-swipe when "swipe down for settings" is disabled. */
    public void notificationShade() {
        boolean ok = false;
        try {
            Object bar = getSystemService(Context.STATUS_BAR_SERVICE);
            if (bar == null) throw new IllegalStateException("status bar service unavailable");
            Method method = bar.getClass().getMethod("expandNotificationsPanel");
            method.invoke(bar);
            ok = true;
        } catch (Throwable ignored) {
            ok = false;
        }
        if (!ok) toast(R.string.z_unavailable);
    }

    public void launchIntent(Intent intent) {
        try {
            startActivity(intent);
        } catch (Throwable t) {
            toast(R.string.z_unavailable);
        }
    }

    private void failedLaunch() {
        motion.stopAllAnimations();
        toast(R.string.z_unavailable);
    }

    /** Exact icon rectangle inside [tileRect] (board local coordinates) for seamless return transitions. */
    public void iconRectFor(String id, RectF tileRect, RectF out) {
        Span span = findSpan(id);
        App app = model.installed.get(id);
        if (app != null) measureAppIcon(tileRect, visuals.getLabels(), span);
        else iconBounds(tileRect, false);
        out.set(dest);
    }

    /** Exact icon rectangle inside [tileRect] (Drawer page local coordinates) for seamless Drawer returns. */
    public void iconRectForDrawer(Span span, RectF tileRect, boolean showLabels, RectF out) {
        measureAppIcon(tileRect, showLabels, span);
        out.set(dest);
    }

    public Bitmap iconForTile(String id) {
        App app = model.installed.get(id);
        return app != null ? icon(app) : null;
    }

    /** Render an exact visual snapshot of an App Drawer tile card for Drawer icon-following returns. */
    public Bitmap renderDrawerTileSnapshot(Span span, RectF tileRect, boolean showLabels) {
        if (tileRect.width() < 2f || tileRect.height() < 2f) return null;
        float maxEdge = 768f;
        float scale = Math.min(1f, maxEdge / Math.max(tileRect.width(), tileRect.height()));
        int bw = Math.max(2, Math.round(tileRect.width() * scale));
        int bh = Math.max(2, Math.round(tileRect.height() * scale));
        try {
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            c.save();
            if (scale < 0.999f) c.scale(scale, scale);
            c.translate(-tileRect.left, -tileRect.top);
            paintTile(c, span, tileRect, false, showLabels, 0f, true);
            c.restore();
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    public Bitmap renderDrawerTileSnapshotById(String tileId, RectF tileRect) {
        boolean showLabels = openDrawer != null ? openDrawer.showLabels : p.getBoolean("drawer.showLabels", true);
        return renderDrawerTileSnapshot(new Span(new Tile(tileId), 2, 2, 0, 0), tileRect, showLabels);
    }

    /**
     * Render an exact visual snapshot of a desktop tile (themed card surface + relief/glass +
     * icon + label, rectangular custom layout, built-in widget, or third-party widget view)
     * in board coordinates so tile-following Close transitions carry the real tile home.
     */
    public Bitmap renderTileSnapshot(String id, RectF boardRect) {
        if (id.startsWith("widget/") && !widgetMissing.contains(id)) {
            BoardWidgetView hostView = widgetViews.get(id);
            if (hostView == null) return null;
            if (hostView.getWidth() <= 0 || hostView.getHeight() <= 0) return null;
        }
        if (board == null || boardRect.width() < 2f || boardRect.height() < 2f) return null;
        Span span = findSpan(id);
        if (span == null) return null;
        float maxEdge = 768f;
        float scale = Math.min(1f, maxEdge / Math.max(boardRect.width(), boardRect.height()));
        int bw = Math.max(2, Math.round(boardRect.width() * scale));
        int bh = Math.max(2, Math.round(boardRect.height() * scale));
        try {
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            c.save();
            if (scale < 0.999f) c.scale(scale, scale);
            c.translate(-boardRect.left, -boardRect.top);
            paintTile(c, span, boardRect, false, visuals.getLabels(), 0f, true);
            c.restore();
            if (id.startsWith("widget/")) {
                BoardWidgetView wv = widgetViews.get(id);
                if (wv != null && wv.getWidth() > 0 && wv.getHeight() > 0) {
                    c.save();
                    c.scale(bw / (float) wv.getWidth(), bh / (float) wv.getHeight());
                    wv.draw(c);
                    c.restore();
                }
            }
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Hosted content is a view above the grid and must obey the same handoff as canvas tiles. */
    public void setHostedMotionAlpha(String id, float value) {
        BoardWidgetView view = widgetViews.get(id);
        if (view == null) return;
        Compat.setViewAlpha(view, value);
        view.setVisibility(value <= .004f ? View.INVISIBLE : View.VISIBLE);
    }

    public Bitmap iconForPackage(String pkg) {
        if (pkg == null || (pkg.length() == 0)) return null;
        App match = null;
        Iterator<App> it = model.installed.values().iterator();
        while (it.hasNext()) {
            App a = it.next();
            if (a.component.getPackageName().equals(pkg)) {
                match = a;
                break;
            }
        }
        if (match == null) return null;
        return icon(match);
    }

    public boolean isWidgetTileId(String id) {
        return id != null && (id.startsWith("widget/") || WidgetTargets.WIDGETS.contains(id));
    }

    /** Data class equivalent: target returned by {@link #resolveDrawerReturnTarget}. */
    public static final class DrawerReturnTarget {
        public final String tileId;
        public final View pageView;
        public final Span span;
        public final boolean showLabels;

        public DrawerReturnTarget(String tileId, View pageView, Span span, boolean showLabels) {
            this.tileId = tileId;
            this.pageView = pageView;
            this.span = span;
            this.showLabels = showLabels;
        }

        public String getTileId() { return tileId; }
        public View getPageView() { return pageView; }
        public Span getSpan() { return span; }
        public boolean getShowLabels() { return showLabels; }
        public String first() { return tileId; }
        public View second() { return pageView; }
        public Span third() { return span; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof DrawerReturnTarget)) return false;
            DrawerReturnTarget t = (DrawerReturnTarget) o;
            return showLabels == t.showLabels
                    && (tileId == null ? t.tileId == null : tileId.equals(t.tileId))
                    && (pageView == null ? t.pageView == null : pageView.equals(t.pageView))
                    && (span == null ? t.span == null : span.equals(t.span));
        }

        @Override
        public int hashCode() {
            int r = tileId != null ? tileId.hashCode() : 0;
            r = 31 * r + (pageView != null ? pageView.hashCode() : 0);
            r = 31 * r + (span != null ? span.hashCode() : 0);
            r = 31 * r + (showLabels ? 1 : 0);
            return r;
        }

        @Override
        public String toString() {
            return "DrawerReturnTarget(tileId=" + tileId + ", pageView=" + pageView
                    + ", span=" + span + ", showLabels=" + showLabels + ")";
        }
    }

    public boolean isDrawerOpen() {
        return openDrawer != null && openDrawer.getParent() != null;
    }

    public View currentDrawerView() {
        return openDrawer != null && openDrawer.getParent() != null ? openDrawer : null;
    }

    public void settleOpenDrawer() {
        if (openDrawer != null) openDrawer.settleOpenImmediate();
    }

    public void redrawDrawer() {
        redrawDrawer(false);
    }

    public void redrawDrawer(boolean immediate) {
        Drawer sheet = openDrawer != null && openDrawer.getParent() != null ? openDrawer : null;
        if (sheet == null) return;
        if (immediate) sheet.invalidatePages(); else sheet.redraw();
    }

    /**
     * Resolve the returning app's live tile target inside the currently open App Drawer page,
     * honoring cross-app Recents switches via [detectedPkg]/[detectedCls] when available.
     */
    public DrawerReturnTarget resolveDrawerReturnTarget(
            String detectedPkg,
            String detectedCls,
            String savedId,
            String savedPkg,
            RectF outRect
    ) {
        Drawer sheet = openDrawer != null && openDrawer.getParent() != null ? openDrawer : null;
        if (sheet == null) return null;
        boolean switched = detectedPkg != null && savedPkg != null && !detectedPkg.equals(savedPkg);
        String queryId;
        if (switched) {
            if (detectedCls != null && !(detectedCls.length() == 0)) {
                queryId = new ComponentName(detectedPkg, detectedCls).flattenToString();
            } else {
                queryId = null;
            }
        } else {
            queryId = savedId;
        }
        String queryPkg = switched ? detectedPkg : (detectedPkg != null ? detectedPkg : savedPkg);
        Drawer.Hit hit = sheet.visibleItemTarget(queryId, queryPkg, outRect);
        if (hit == null) return null;
        return new DrawerReturnTarget(hit.tileId, hit.pageView, hit.span, sheet.showLabels);
    }

    /** Synchronize the smooth home-screen background dim scrim (0f..0.40f) with App Drawer open/close. */
    public void setDrawerDim(float fraction) {
        float alphaVal = Compat.clamp(fraction, 0f, 1f) * 0.40f;
        if (alphaVal <= 0.002f) {
            clearDrawerDim();
            return;
        }
        if (drawerDimScrim.getParent() == null) {
            int idx = root.getChildCount();
            if (openDrawer != null) {
                int i = root.indexOfChild(openDrawer);
                if (i >= 0) idx = i;
            }
            root.addView(drawerDimScrim, idx, new FrameLayout.LayoutParams(-1, -1));
        }
        drawerDimScrim.setVisibility(View.VISIBLE);
        Compat.setViewAlpha(drawerDimScrim, alphaVal);
    }

    /** Deterministically hide and detach the drawer dim scrim (anti-black-screen safeguard). */
    public void clearDrawerDim() {
        if (drawerDimScrim == null) return;
        Compat.setViewAlpha(drawerDimScrim, 0f);
        drawerDimScrim.setVisibility(View.GONE);
        if (drawerDimScrim.getParent() == root) root.removeView(drawerDimScrim);
    }

    /**
     * Deterministic visibility/transform invariant: whenever neither the lock screen nor the app
     * drawer covers the home board, guarantee that [board], [widgetLayer] and [root] are visible,
     * opaque and unscaled, and [drawerDimScrim] is hidden/detached so returning never leaves a black screen.
     */
    public void ensureDesktopVisible() {
        if (board == null) return;
        Compat.setViewAlpha(root, 1f);
        Compat.setViewScale(root, 1f, 1f);
        Compat.setViewTranslation(root, 0f, 0f);
        if (lockScreen != null) return;
        boolean drawerShowing = isDrawerOpen();
        if (!drawerShowing) {
            openDrawer = null;
            clearDrawerDim();
            if (board.getVisibility() != View.VISIBLE) board.setVisibility(View.VISIBLE);
            Compat.setViewAlpha(board, 1f);
            Compat.setViewScale(board, 1f, 1f);
            Compat.setViewTranslation(board, 0f, 0f);
            if (board.getWidth() > 0 && board.getHeight() > 0) {
                Compat.setViewPivot(board, board.getWidth() * 0.5f, board.getHeight() * 0.5f);
            }
            if (widgetLayer.getVisibility() != View.VISIBLE) widgetLayer.setVisibility(View.VISIBLE);
            Compat.setViewAlpha(widgetLayer, 1f);
            Compat.setViewScale(widgetLayer, 1f, 1f);
            Compat.setViewTranslation(widgetLayer, 0f, 0f);
            board.invalidate();
        } else {
            Drawer sheet = openDrawer;
            if (sheet != null) {
                if (sheet.getVisibility() != View.VISIBLE) sheet.setVisibility(View.VISIBLE);
                Compat.setViewAlpha(sheet, 1f);
                Compat.setViewScale(sheet, 1f, 1f);
                Compat.setViewTranslation(sheet, 0f, 0f);
                sheet.syncBackdrop();
            }
        }
    }

    /** Immediately remove the drawer sheet and dim scrim when Home is pressed so return plays directly on the desktop. */
    public void dismissDrawerForReturn() {
        Drawer sheet = openDrawer;
        if (sheet == null) {
            clearDrawerDim();
            ensureDesktopVisible();
            return;
        }
        openDrawer = null;
        sheet.cancelImmediate();
        ViewParent parent = sheet.getParent();
        if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(sheet);
        clearDrawerDim();
        ensureDesktopVisible();
        prepare();
    }

    /**
     * Resolve which desktop tile (if any) owns the closing app.
     * Preserves exact launched tiles/widgets when the same package returns, matches desktop
     * tiles by exact component or package when switched via Recents, and returns null for
     * drawer-only / non-desktop apps so return animations never follow a wrong icon.
     */
    public String resolveReturnTile(String detectedPkg, String detectedCls, String savedId, String savedPkg) {
        if (detectedPkg == null) return savedId;
        if (savedId != null && savedPkg != null && savedPkg.equals(detectedPkg)) return savedId;
        if (board == null) return null;
        if (detectedCls != null && !(detectedCls.length() == 0)) {
            ComponentName comp = new ComponentName(detectedPkg, detectedCls);
            String full = comp.flattenToString();
            if (board.hasTile(full)) return full;
            String shortName = comp.flattenToShortString();
            if (board.hasTile(shortName)) return shortName;
        }
        String prefix = detectedPkg + "/";
        for (int i = 0; i < model.tiles.size(); i++) {
            Tile t = model.tiles.get(i);
            if (t.id.startsWith(prefix) && board.hasTile(t.id)) return t.id;
        }
        for (int i = 0; i < WidgetTargets.WIDGETS.size(); i++) {
            String wid = WidgetTargets.WIDGETS.get(i);
            if (!board.hasTile(wid)) continue;
            String raw = WidgetTargets.stored(p, wid);
            if (raw != null && raw.length() > 0 && !WidgetTargets.NONE.equals(raw) && raw.startsWith(prefix)) {
                return wid;
            }
        }
        AppWidgetManager mgr = null;
        try {
            mgr = AppWidgetManager.getInstance(this);
        } catch (Throwable ignored) {
        }
        if (mgr != null) {
            for (int i = 0; i < model.tiles.size(); i++) {
                Tile t = model.tiles.get(i);
                if (!t.id.startsWith("widget/") || !board.hasTile(t.id)) continue;
                Integer awid = parseIntOrNull(substringAfter(t.id, '/'));
                if (awid == null) continue;
                String pkg = null;
                try {
                    AppWidgetProviderInfo info = mgr.getAppWidgetInfo(awid.intValue());
                    if (info != null && info.provider != null) pkg = info.provider.getPackageName();
                } catch (Throwable ignored) {
                }
                if (detectedPkg.equals(pkg)) return t.id;
            }
        }
        return null;
    }

    private Rect screenBoundsFor(View source, RectF local) {
        int[] loc = new int[2];
        if (Compat.isAttached(source)) source.getLocationOnScreen(loc);
        return new Rect(
                Math.round(local.left + loc[0]),
                Math.round(local.top + loc[1]),
                Math.round(local.right + loc[0]),
                Math.round(local.bottom + loc[1])
        );
    }

    public void launch(App app) {
        launch(app, null, null, board, visuals.getLabels(), app.id);
    }

    public void launch(App app, RectF rect, Span source) {
        launch(app, rect, source, board, visuals.getLabels(), app.id);
    }

    public void launch(App app, RectF rect, String tileId) {
        launch(app, rect, null, board, visuals.getLabels(), tileId);
    }

    public void launch(App app, RectF rect, Span source, View sourceView, boolean labels) {
        launch(app, rect, source, sourceView, labels, app.id);
    }

    public void launch(final App app, RectF rect, Span source, final View sourceView,
                       boolean labels, final String tileId) {
        final Rect bounds = (rect != null && !rect.isEmpty()) ? screenBoundsFor(sourceView, rect) : null;
        final Motion.LaunchCallback open = new Motion.LaunchCallback() {
            @Override
            public void launch(Bundle options) {
                startMainActivity(app, bounds, options);
            }
        };
        if (rect == null) {
            motion.rememberLaunched(tileId, app.component.getPackageName(), sourceView != board);
            open.launch(null);
            return;
        }
        boolean isAppTile = tileId.equals(app.id);
        if (isAppTile) measureAppIcon(rect, labels, source); else iconBounds(rect, false);
        // Built-in widget tiles (clock/calendar/weather/alarm/music/controls) render live
        // widget surfaces rather than an app icon; never flash the launched target app's icon on them.
        motion.open(rect, dest, tileId, sourceView, isAppTile ? icon(app) : null,
                app.component.getPackageName(), open);
    }

    /** Launch an app component with the platform launcher path on API 21+, Intent fallback below. */
    private void startMainActivity(App app, Rect bounds, Bundle options) {
        if (launcherApps != null && Build.VERSION.SDK_INT >= 21) {
            try {
                Class<?> userCls = Class.forName("android.os.UserHandle");
                Method m = launcherApps.getClass().getMethod("startMainActivity",
                        ComponentName.class, userCls, Rect.class, Bundle.class);
                m.invoke(launcherApps, app.component, userHandle, bounds, options);
                return;
            } catch (Throwable ignored) {
                // Fall through to the classic launcher Intent path.
            }
        }
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            intent.setComponent(app.component);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            if (bounds != null) Compat.setSourceBounds(intent, bounds);
            Compat.startActivityCompat(this, intent, options);
        } catch (Throwable t) {
            failedLaunch();
        }
    }

    public void launchIntentAnimated(final Intent intent, RectF rect, final String tileId) {
        String pkg = intent.getComponent() != null ? intent.getComponent().getPackageName() : intent.getPackage();
        if (pkg == null) {
            try {
                ResolveInfo ri = getPackageManager().resolveActivity(intent, 0);
                if (ri != null && ri.activityInfo != null) pkg = ri.activityInfo.packageName;
            } catch (Throwable ignored) {
            }
        }
        if (rect == null || rect.isEmpty()) {
            motion.rememberLaunched(tileId, pkg, false);
            launchIntent(intent);
            return;
        }
        iconBounds(rect, false);
        motion.open(rect, dest, tileId, board, null, pkg, new Motion.LaunchCallback() {
            @Override
            public void launch(Bundle options) {
                try {
                    Compat.startActivityCompat(Home.this, intent, options);
                } catch (Throwable t) {
                    failedLaunch();
                }
            }
        });
    }

    /** The level widget keeps its drawn buttons actionable; its gaps/edges are tap-target space. */
    private boolean onControlButton(float px, float py, float w, float h, int n, int layout) {
        if (n <= 0) return false;
        for (int i = 0; i < n; i++) {
            float cx = ControlsLayout.x(i, n, layout, w);
            float cy = ControlsLayout.y(i, n, layout, h);
            float half = ControlsLayout.side(w, h, layout) * .5f * 1.55f;
            if (Math.abs(px - cx) <= half && Math.abs(py - cy) <= half) return true;
        }
        return false;
    }

    public void tap(Span s, RectF r, float x, float y) {
        String id = s.tile.id;
        float tx = x;
        float ty = y;
        float[] tune = widgetTune.get(id);
        if (tune != null && r.width() > 0f && r.height() > 0f
                && (tune[0] != 1f || tune[1] != 0f || tune[2] != 0f)) {
            // Invert the studio transform before applying the existing padding-normalized
            // hit tests. Taps outside a shrunken/offset content box are background taps.
            float ix = ((x * r.width() - tune[1] - r.width() / 2f) / tune[0] + r.width() / 2f) / r.width();
            float iy = ((y * r.height() - tune[2] - r.height() / 2f) / tune[0] + r.height() / 2f) / r.height();
            if (("music".equals(id) || "controls".equals(id)) && (ix < 0f || ix > 1f || iy < 0f || iy > 1f)) {
                WidgetTargets.launch(this, id, r);
                return;
            }
            tx = ix;
            ty = iy;
        }
        float[] pad = widgetPads.get(id);
        if (pad != null && r.width() > 0f && r.height() > 0f) {
            float cw = Math.max(1f, r.width() - pad[0] - pad[2]);
            float ch = Math.max(1f, r.height() - pad[1] - pad[3]);
            tx = Compat.clamp((tx * r.width() - pad[0]) / cw, 0f, 1f);
            ty = Compat.clamp((ty * r.height() - pad[1]) / ch, 0f, 1f);
        }
        if ("settings".equals(id)) {
            settings();
        } else if ("drawer".equals(id)) {
            drawer();
        } else if ("control_center".equals(id)) {
            if (garaho != null) garaho.openControlCenter();
        } else if ("weather".equals(id)) {
            if (!weather.isConfigured()) weather.settings();
            else WidgetTargets.launch(this, id, r);
        } else if ("clock".equals(id) || "calendar".equals(id) || "alarm".equals(id)) {
            WidgetTargets.launch(this, id, r);
        } else if ("music".equals(id)) {
            boolean expanded = s.h == 4;
            int legacy = p.getInt(MusicLayout.MUSIC_LAYOUT_KEY, MusicLayout.CLASSIC);
            int layout = MusicLayout.resolve(p.getInt(MusicLayout.musicLayoutKey(expanded), MusicLayout.UNSET), legacy);
            if (MusicLayout.hit(tx, ty, expanded, layout) == MusicLayout.OPEN) {
                WidgetTargets.launch(this, id, r);
            } else {
                controls.click(id, tx, ty, expanded);
            }
        } else if ("controls".equals(id)) {
            int[] active = ControlsLayout.ordered(ControlsLayout.mask(p.getString(ControlsLayout.CONTROLS_BUTTONS_KEY, null)));
            int layout = ControlsLayout.layoutOf(p.getInt(ControlsLayout.CONTROLS_LAYOUT_KEY, ControlsLayout.ROW));
            float cw = Math.max(1f, r.width() - (pad != null ? pad[0] : 0f) - (pad != null ? pad[2] : 0f));
            float ch = Math.max(1f, r.height() - (pad != null ? pad[1] : 0f) - (pad != null ? pad[3] : 0f));
            boolean onButton = ControlsLayout.hit(tx, ty, active.length, layout) >= 0
                    && onControlButton(tx * cw, ty * ch, cw, ch, active.length, layout);
            if (onButton) controls.click(id, tx, ty, s.h == 4);
            else WidgetTargets.launch(this, id, r);
        } else {
            App app = model.installed.get(id);
            if (app != null) launch(app, r, s);
        }
    }

    public void spaceMenu() {
        if (!model.layout.infinite || spacePicker != null) return;
        board.finishEdit();
        Panel panel = new Panel(this, getString(R.string.board_infinite));
        panel.noDraft();
        panel.row(getString(R.string.board_go_space_home), R.drawable.ic_home, new Runnable() {
            @Override
            public void run() {
                board.first();
            }
        });
        panel.row(getString(R.string.board_choose_space_home), R.drawable.ic_grid, new Runnable() {
            @Override
            public void run() {
                chooseSpaceHome();
            }
        });
        if (!model.all()) {
            panel.row(getString(R.string.z_drawer), R.drawable.ic_drawer, new Runnable() {
                @Override
                public void run() {
                    drawer();
                }
            });
        }
        panel.row(getString(R.string.z_settings), R.drawable.ic_settings, new Runnable() {
            @Override
            public void run() {
                settings();
            }
        });
        panel.show();
    }

    public void chooseSpaceHome() {
        if (!model.layout.infinite || spacePicker != null || lockScreen != null
                || isFinishing() || isDestroyedCompat()) return;
        board.finishEdit();
        final SpacePicker picker = new SpacePicker(this, board, widgetLayer, new Runnable() {
            @Override
            public void run() {
                finishSpacePicker();
            }
        });
        spacePicker = picker;
        root.addView(picker, -1, -1);
    }

    private void finishSpacePicker() {
        SpacePicker picker = spacePicker;
        if (picker == null) return;
        spacePicker = null;
        root.removeView(picker);
    }

    public boolean isLocked() {
        return p.getBoolean("locked", false);
    }

    public void settings() {
        board.finishEdit();
        if (garaho != null) garaho.openGarahoSettings();
        else new SettingsPanel(this).main();
    }

    public void drawer() {
        if (garaho != null) garaho.openGarahoDrawer();
    }

    // ---------------------------------------------------------------- lock screen
    public boolean isLockShowing() {
        return lockScreen != null;
    }

    public void refreshLockScreen() {
        if (lockScreen != null) lockScreen.invalidate();
    }

    /** While the lock page slides up, show the desk underneath (curtain-lift style) and scrub tile entrance. */
    public void revealDeskBehindLock(boolean show) {
        if (lockScreen == null) return;
        if (board != null) board.setVisibility(show ? View.VISIBLE : View.INVISIBLE);
        widgetLayer.setVisibility(show ? View.VISIBLE : View.INVISIBLE);
    }

    /** Interactive upward drag on the in-app lock page: softly stage tiles so release has zero snap. */
    public void onLockDrag(float progress) {
        if (lockScreen == null) return;
        revealDeskBehindLock(true);
        motion.scrubLockEntrance(progress);
    }

    /** Restore desktop state if the user cancelled dragging the in-app lock page. */
    public void cancelLockDrag() {
        motion.cancelLockEntrance();
        revealDeskBehindLock(false);
    }

    /** Show the optional in-launcher lock page above everything (also used by Lock now). */
    public void showLockScreen() {
        if (isFinishing() || isDestroyedCompat() || lockScreen != null) return;
        motion.cancelOpening();
        finishSpacePicker();
        Panel.closeAll();
        motion.closeSettings();
        if (hiddenSettingsDialog != null) {
            hiddenSettingsDialog.dismiss();
            hiddenSettingsDialog = null;
        }
        if (openDrawer != null && openDrawer.getParent() != null) openDrawer.dismiss(false);
        board.finishEdit();
        final LockScreen lock = new LockScreen(this, false, new Runnable() {
            @Override
            public void run() {
                hideLockScreen();
            }
        });
        lockScreen = lock;
        lockArmed = false;
        lockUnlockWaveStarted = false;
        // The lock page paints the same backdrop itself. Hide the desktop underneath so
        // a system wallpaper (which the page cannot sample) shows through instead of the
        // previous board frame leaking through the transparent parts of the page.
        if (board != null) board.setVisibility(View.INVISIBLE);
        widgetLayer.setVisibility(View.INVISIBLE);
        root.addView(lock, new FrameLayout.LayoutParams(-1, -1));
        root.bringChildToFront(lock);
        applyLockBars();
        if (garaho != null) garaho.syncSoftkeys();
        requestApplyInsetsCompat(lock);
        lock.invalidate();
    }

    /** Called when the in-app lock page commits its upward unlock slide for a continuous tile entrance. */
    public void beginLockUnlock() {
        if (lockScreen == null || lockUnlockWaveStarted) return;
        lockUnlockWaveStarted = true;
        revealDeskBehindLock(true);
        motion.commitLockUnlock();
    }

    /** Remove the lock page and restore the desktop's own bar preferences. */
    public void hideLockScreen() {
        lockArmed = false;
        LockScreen lock = lockScreen;
        if (lock == null) return;
        boolean started = lockUnlockWaveStarted;
        lockUnlockWaveStarted = false;
        lockScreen = null;
        ViewParent parent = lock.getParent();
        if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(lock);
        ensureDesktopVisible();
        bars();
        if (garaho != null) garaho.syncSoftkeys();
        if (!started) motion.playUnlockEntrance(false);
    }

    /**
     * Lock screen has independent bar toggles. While it is visible these override
     * Home.bars(); unlocking always restores the desktop preference.
     */
    public void applyLockBars() {
        Window w = getWindow();
        if (w == null) return;
        setDecorFitsSystemWindowsCompat(w, false);
        setBarColorsTransparent(w);
        if (Build.VERSION.SDK_INT >= 29) disableContrastEnforcement(w);
        boolean light = ColorMath.calculateLuminance(getInk()) < .4;
        boolean showStatus = p.getBoolean("lockscreen.showStatus", false);
        boolean showNav = p.getBoolean("lockscreen.showNav", false);
        if (Build.VERSION.SDK_INT >= 30) {
            if (applyInsetsController(w, showStatus, showNav, light)) {
                requestApplyInsetsCompat(root);
                requestApplyInsetsCompat(lockScreen);
                return;
            }
        }
        applyLegacyBars(w, !showStatus, !showNav, light);
        requestApplyInsetsCompat(root);
        requestApplyInsetsCompat(lockScreen);
    }

    public void refresh() {
        model.reflow();
        board.rebuild();
        if (openDrawer != null) openDrawer.refresh();
        reconcileWidgetViews();
        ensureWidgetViews();
    }

    public void focus(Tile tile) {
        refresh();
        board.goTo(tile.id);
    }

    /** Remove with the rise-and-fade motion; the model commit runs when it finishes. */
    public void removeTileAnimated(final Tile t) {
        if (!Fx.enabled(p) || board == null) {
            model.removeTile(t);
            releaseWidgetTile(t.id);
            refresh();
            return;
        }
        board.finishEdit();
        board.animateRemoval(t.id, new Runnable() {
            @Override
            public void run() {
                model.removeTile(t);
                releaseWidgetTile(t.id);
                refresh();
            }
        });
    }

    public void pin(final String id) {
        if (isLocked()) {
            toast(R.string.z_locked);
            return;
        }
        if ("settings".equals(id)) Compat.applyPrefs(p.edit().putBoolean("hideSettings", false));
        Tile tile = findTile(id);
        if (tile == null) {
            if ("music".equals(id) || "controls".equals(id) || "weather".equals(id) || "alarm".equals(id)) {
                tile = new Tile(id, 4, 2);
            } else if ("clock".equals(id) || "calendar".equals(id)) {
                tile = new Tile(id, 4, 4);
            } else {
                tile = new Tile(id);
            }
            model.tiles.add(tile);
        }
        model.removed.remove(id);
        model.hidden.remove(id);
        final String tileId = tile.id;
        if (openDrawer != null) {
            // Pinning from the drawer must not close it or reset the drawer's current page.
            model.reflow();
            board.rebuild();
            reconcileWidgetViews();
            ensureWidgetViews();
            if (openDrawer != null) openDrawer.redraw();
            toast(R.string.z_pinned);
            board.post(new Runnable() {
                @Override
                public void run() {
                    board.animateArrival(tileId);
                }
            });
        } else {
            focus(tile);
            board.post(new Runnable() {
                @Override
                public void run() {
                    board.animateArrival(tileId);
                }
            });
        }
    }

    // ------------------------------------------------------- third-party app widgets
    private void startWidgetListening() {
        if (hostListening) return;
        try {
            host().startListening();
            hostListening = true;
        } catch (Throwable err) {
            recordWidgetError("host.startListening", err);
        }
    }

    private void stopWidgetListening() {
        if (!hostListening) return;
        hostListening = false;
        try {
            host().stopListening();
        } catch (Throwable ignored) {
        }
    }

    /** Open our in-app widget picker (avoids inconsistent system ACTION_APPWIDGET_PICK dialogs across Android 5-15). */
    public void pickAppWidget() {
        if (isLocked()) {
            toast(R.string.z_locked);
            return;
        }
        board.finishEdit();
        int id;
        try {
            id = host().allocateAppWidgetId();
        } catch (Throwable t) {
            recordWidgetError("allocateAppWidgetId", t);
            toast(R.string.widget_host_failed);
            return;
        }
        savePendingWidgetId(id);
        if (Build.VERSION.SDK_INT < 16) {
            // ACTION_APPWIDGET_BIND & bindAppWidgetIdIfAllowed were added in API 16 (Android 4.1).
            // On Android 1.6-4.0, third-party launchers delegate widget binding to the system picker.
            Intent pick = new Intent(AppWidgetManager.ACTION_APPWIDGET_PICK);
            pick.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
            try {
                startActivityForResult(pick, REQUEST_PICK_APPWIDGET);
                return;
            } catch (Throwable t) {
                recordWidgetError("ACTION_APPWIDGET_PICK", t);
            }
        }
        openInAppWidgetPicker(id);
    }

    private String appLabelForPackage(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            return cs != null ? cs.toString() : pkg;
        } catch (Throwable t) {
            return pkg;
        }
    }

    /** AppWidgetProviderInfo.loadLabel is API 21; the public label field covers API 14-20. */
    private String widgetLabelOf(AppWidgetProviderInfo info) {
        if (info == null) return "";
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                Object label = AppWidgetProviderInfo.class.getMethod("loadLabel", PackageManager.class)
                        .invoke(info, getPackageManager());
                if (label != null) return label.toString();
            }
        } catch (Throwable ignored) {
        }
        CharSequence label = info.label;
        return label != null ? label.toString() : "";
    }

    private Object widgetProfile(AppWidgetProviderInfo info) {
        if (info == null || Build.VERSION.SDK_INT < 21) return null;
        try {
            return AppWidgetProviderInfo.class.getMethod("getProfile").invoke(info);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void savePendingWidgetId(int id) {
        pendingWidgetIdMem = id;
        SharedPreferences.Editor ed = p.edit();
        if (id != 0) ed.putInt(KEY_PENDING_WIDGET_ID, id); else ed.remove(KEY_PENDING_WIDGET_ID);
        ed.commit();
    }

    private void savePendingBindState(int id, ComponentName provider) {
        pendingBindWidgetIdMem = id;
        pendingBindProviderMem = provider;
        SharedPreferences.Editor ed = p.edit();
        if (id != 0) ed.putInt(KEY_PENDING_BIND_ID, id); else ed.remove(KEY_PENDING_BIND_ID);
        if (provider != null) ed.putString(KEY_PENDING_BIND_PROVIDER, provider.flattenToString());
        else ed.remove(KEY_PENDING_BIND_PROVIDER);
        ed.commit();
    }

    private void savePendingConfigureId(int id) {
        pendingConfigureWidgetIdMem = id;
        SharedPreferences.Editor ed = p.edit();
        if (id != 0) ed.putInt(KEY_PENDING_CONFIGURE_ID, id); else ed.remove(KEY_PENDING_CONFIGURE_ID);
        ed.commit();
    }

    @SuppressWarnings("unchecked")
    private List<AppWidgetProviderInfo> collectInstalledWidgetProviders(AppWidgetManager mgr) {
        ArrayList<AppWidgetProviderInfo> out = new ArrayList<AppWidgetProviderInfo>();
        HashSet<String> seen = new HashSet<String>();
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                Object um = getSystemService("user");
                if (um != null) {
                    List<?> profiles = (List<?>) um.getClass().getMethod("getUserProfiles").invoke(um);
                    Class<?> uhCls = Class.forName("android.os.UserHandle");
                    Method forProfile = AppWidgetManager.class.getMethod("getInstalledProvidersForProfile", uhCls);
                    if (profiles != null) {
                        for (int pIdx = 0; pIdx < profiles.size(); pIdx++) {
                            Object prof = profiles.get(pIdx);
                            List<AppWidgetProviderInfo> list = (List<AppWidgetProviderInfo>) forProfile.invoke(mgr, prof);
                            if (list == null) continue;
                            for (int i = 0; i < list.size(); i++) {
                                AppWidgetProviderInfo pi = list.get(i);
                                if (pi == null || pi.provider == null) continue;
                                String key = pi.provider.flattenToShortString() + "@" + String.valueOf(prof);
                                if (seen.add(key)) out.add(pi);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (out.isEmpty()) {
            try {
                List<AppWidgetProviderInfo> installed = mgr.getInstalledProviders();
                if (installed != null) {
                    for (int i = 0; i < installed.size(); i++) {
                        AppWidgetProviderInfo pi = installed.get(i);
                        if (pi != null && pi.provider != null) out.add(pi);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    /** Themed in-app widget picker using AppWidgetManager + bindAppWidgetIdIfAllowed / ACTION_APPWIDGET_BIND. */
    private void openInAppWidgetPicker(final int appWidgetId) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(this);
        List<AppWidgetProviderInfo> rawProviders = collectInstalledWidgetProviders(mgr);
        final ArrayList<AppWidgetProviderInfo> providers = new ArrayList<AppWidgetProviderInfo>();
        for (int i = 0; i < rawProviders.size(); i++) {
            AppWidgetProviderInfo pi = rawProviders.get(i);
            if (pi == null || pi.provider == null) continue;
            if (Build.VERSION.SDK_INT >= 17) {
                try {
                    int cat = AppWidgetProviderInfo.class.getField("widgetCategory").getInt(pi);
                    if ((cat & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) == 0) continue;
                } catch (Throwable ignored) {
                }
            }
            providers.add(pi);
        }
        Collections.sort(providers, new Comparator<AppWidgetProviderInfo>() {
            @Override
            public int compare(AppWidgetProviderInfo a, AppWidgetProviderInfo b) {
                int c = appLabelForPackage(a.provider.getPackageName())
                        .compareTo(appLabelForPackage(b.provider.getPackageName()));
                if (c != 0) return c;
                return widgetLabelOf(a).compareTo(widgetLabelOf(b));
            }
        });
        if (providers.isEmpty()) {
            savePendingWidgetId(0);
            try {
                host().deleteAppWidgetId(appWidgetId);
            } catch (Throwable ignored) {
            }
            toast(R.string.widget_host_failed);
            return;
        }
        final boolean[] picked = new boolean[]{false};
        final Panel panel = new Panel(this, getString(R.string.widget_host_add));
        panel.noDraft();
        final int iconSize = panel.dp(26);
        for (int i = 0; i < providers.size(); i++) {
            final AppWidgetProviderInfo info = providers.get(i);
            String appLabel = appLabelForPackage(info.provider.getPackageName());
            String widgetLabel = widgetLabelOf(info).trim();
            String title = ((widgetLabel.length() == 0) || widgetLabel.equalsIgnoreCase(appLabel))
                    ? appLabel : appLabel + " \u00b7 " + widgetLabel;
            int[] cells = widgetCells(info);
            Drawable appIcon = null;
            try {
                appIcon = getPackageManager().getApplicationIcon(info.provider.getPackageName());
            } catch (Throwable ignored) {
                appIcon = null;
            }
            final Drawable rowIcon = appIcon;
            TextView row = panel.row(title + "   (" + cells[0] + " \u00d7 " + cells[1] + ")",
                    rowIcon == null ? R.drawable.ic_grid : 0, false, new Runnable() {
                        @Override
                        public void run() {
                            picked[0] = true;
                            savePendingWidgetId(0);
                            panel.dismiss();
                            bindOrRequestWidget(appWidgetId, info);
                        }
                    });
            if (rowIcon != null) {
                rowIcon.setBounds(0, 0, iconSize, iconSize);
                Compat.setCompoundDrawablesStart(row, rowIcon, null, null, null);
                row.setCompoundDrawablePadding(panel.dp(14));
            }
        }
        panel.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                if (!picked[0] && (pendingWidgetIdMem == appWidgetId || p.getInt(KEY_PENDING_WIDGET_ID, 0) == appWidgetId)) {
                    savePendingWidgetId(0);
                    try {
                        host().deleteAppWidgetId(appWidgetId);
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
        panel.show();
    }

    /** Build realistic initial DP dimensions so a widget's very first onUpdate() never sees 0x0. */
    private Bundle initialWidgetOptions() {
        return initialWidgetOptions(null);
    }

    private Bundle initialWidgetOptions(AppWidgetProviderInfo info) {
        float density = Math.max(1f, getResources().getDisplayMetrics().density);
        float pitch = board.cellPitch();
        float cellDp = pitch > 0f ? pitch / density : 72f;
        int cw = 4;
        int ch = 2;
        if (info != null) {
            int[] cells = widgetCells(info);
            cw = cells[0];
            ch = cells[1];
        }
        int wDp = Math.max(40, Math.round(cw * cellDp));
        int hDp = Math.max(40, Math.round(ch * cellDp));
        Bundle b = new Bundle();
        b.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wDp);
        b.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hDp);
        b.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wDp);
        b.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hDp);
        b.putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);
        return b;
    }

    /** Bind an allocated widget ID directly if permitted, else ask Android via ACTION_APPWIDGET_BIND. */
    private void bindOrRequestWidget(int id, AppWidgetProviderInfo info) {
        bindOrRequestWidget(id, info.provider, widgetProfile(info), initialWidgetOptions(info));
    }

    private void bindOrRequestWidget(int id, ComponentName provider) {
        bindOrRequestWidget(id, provider, null, initialWidgetOptions(null));
    }

    private void bindOrRequestWidget(final int id, final ComponentName provider,
                                     final Object profile, final Bundle options) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(this);
        boolean bound = false;
        try {
            if (profile != null) {
                Class<?> userCls = Class.forName("android.os.UserHandle");
                Method m = AppWidgetManager.class.getMethod("bindAppWidgetIdIfAllowed",
                        int.class, userCls, ComponentName.class, Bundle.class);
                Object r = m.invoke(mgr, Integer.valueOf(id), profile, provider, options);
                bound = Boolean.TRUE.equals(r);
            } else {
                try {
                    Method m = AppWidgetManager.class.getMethod("bindAppWidgetIdIfAllowed",
                            int.class, ComponentName.class, Bundle.class);
                    Object r = m.invoke(mgr, Integer.valueOf(id), provider, options);
                    bound = Boolean.TRUE.equals(r);
                } catch (NoSuchMethodException nsme) {
                    // API 16 only exposes the two-argument binder; use it when available.
                    Method m = AppWidgetManager.class.getMethod("bindAppWidgetIdIfAllowed",
                            int.class, ComponentName.class);
                    Object r = m.invoke(mgr, Integer.valueOf(id), provider);
                    bound = Boolean.TRUE.equals(r);
                }
            }
        } catch (Throwable ignored) {
            bound = false;
        }
        if (bound) {
            AppWidgetProviderInfo boundInfo = null;
            try {
                boundInfo = mgr.getAppWidgetInfo(id);
            } catch (Throwable ignored) {
            }
            if (boundInfo != null) {
                configureOrAddWidget(id, boundInfo);
            } else {
                recordWidgetError("bind direct: info==null", null);
                try {
                    host().deleteAppWidgetId(id);
                } catch (Throwable ignored) {
                }
                toast(R.string.widget_host_failed);
            }
            return;
        }
        savePendingBindState(id, provider);
        boolean requested = false;
        try {
            Intent intent = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND);
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider);
            if (profile != null) {
                intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, (Parcelable) profile);
            }
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, options);
            startActivityForResult(intent, REQUEST_BIND_APPWIDGET);
            requested = true;
        } catch (Throwable ignored) {
        }
        if (!requested) {
            recordWidgetError("ACTION_APPWIDGET_BIND launch failed", null);
            savePendingBindState(0, null);
            try {
                host().deleteAppWidgetId(id);
            } catch (Throwable ignored) {
            }
            toast(R.string.widget_host_failed);
        }
    }

    /** Pick result: verify the id, bind if needed, configure if required, and add a `widget/<id>` tile. */
    private void widgetPickResult(int result, Intent data) {
        int id = pendingWidgetIdMem != 0 ? pendingWidgetIdMem : p.getInt(KEY_PENDING_WIDGET_ID, 0);
        savePendingWidgetId(0);
        if (result != RESULT_OK || id == 0) {
            if (id != 0) {
                try {
                    host().deleteAppWidgetId(id);
                } catch (Throwable ignored) {
                }
            }
            return;
        }
        int returnedId = data != null ? data.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id) : id;
        if (returnedId != id) {
            try {
                host().deleteAppWidgetId(id);
            } catch (Throwable ignored) {
            }
            toast(R.string.widget_host_failed);
            return;
        }
        AppWidgetManager mgr = AppWidgetManager.getInstance(this);
        AppWidgetProviderInfo info = null;
        try {
            info = mgr.getAppWidgetInfo(id);
        } catch (Throwable ignored) {
        }
        if (info != null) {
            configureOrAddWidget(id, info);
            return;
        }
        // Some system pickers return EXTRA_APPWIDGET_PROVIDER without binding the ID first.
        ComponentName provider = null;
        try {
            provider = (ComponentName) data.getParcelableExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER);
        } catch (Throwable ignored) {
        }
        if (provider != null) {
            bindOrRequestWidget(id, provider);
            return;
        }
        try {
            host().deleteAppWidgetId(id);
        } catch (Throwable ignored) {
        }
        toast(R.string.widget_host_failed);
    }

    private void widgetBindResult(int result, Intent data) {
        int savedId = pendingBindWidgetIdMem != 0 ? pendingBindWidgetIdMem : p.getInt(KEY_PENDING_BIND_ID, 0);
        int dataId = data != null ? data.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0) : 0;
        int id = dataId != 0 ? dataId : savedId;
        ComponentName savedProvider = pendingBindProviderMem;
        if (savedProvider == null) {
            String flat = p.getString(KEY_PENDING_BIND_PROVIDER, null);
            if (flat != null && flat.length() > 0) savedProvider = ComponentName.unflattenFromString(flat);
        }
        savePendingBindState(0, null);
        if (result != RESULT_OK || id == 0) {
            if (id != 0) {
                recordWidgetError("ACTION_APPWIDGET_BIND canceled", null);
                try {
                    host().deleteAppWidgetId(id);
                } catch (Throwable ignored) {
                }
            }
            return;
        }
        AppWidgetManager mgr = AppWidgetManager.getInstance(this);
        AppWidgetProviderInfo info = null;
        try {
            info = mgr.getAppWidgetInfo(id);
        } catch (Throwable ignored) {
        }
        if (info == null && savedProvider != null) {
            try {
                Bundle opts = initialWidgetOptions(null);
                try {
                    Method m = AppWidgetManager.class.getMethod("bindAppWidgetIdIfAllowed",
                            int.class, ComponentName.class, Bundle.class);
                    m.invoke(mgr, Integer.valueOf(id), savedProvider, opts);
                } catch (NoSuchMethodException nsme) {
                    Method m = AppWidgetManager.class.getMethod("bindAppWidgetIdIfAllowed",
                            int.class, ComponentName.class);
                    m.invoke(mgr, Integer.valueOf(id), savedProvider);
                }
                info = mgr.getAppWidgetInfo(id);
            } catch (Throwable ignored) {
            }
        }
        if (info != null) {
            configureOrAddWidget(id, info);
        } else {
            recordWidgetError("bind result: info==null", null);
            try {
                host().deleteAppWidgetId(id);
            } catch (Throwable ignored) {
            }
            toast(R.string.widget_host_failed);
        }
    }

    private int widgetFeatures(AppWidgetProviderInfo info) {
        if (info == null || Build.VERSION.SDK_INT < 28) return 0;
        try {
            Field f = AppWidgetProviderInfo.class.getField("widgetFeatures");
            return f.getInt(info);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Launch the widget's configuration Activity via AppWidgetHost when required, else add tile now. */
    private void configureOrAddWidget(int id, AppWidgetProviderInfo info) {
        boolean optional = Build.VERSION.SDK_INT >= 28
                && (widgetFeatures(info) & AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0;
        if (info.configure != null && !optional) {
            savePendingConfigureId(id);
            boolean ok = launchWidgetConfigure(id, info, REQUEST_CONFIGURE_APPWIDGET);
            if (!ok) {
                recordWidgetError("configure launch failed", null);
                savePendingConfigureId(0);
                try {
                    host().deleteAppWidgetId(id);
                } catch (Throwable ignored) {
                }
                toast(R.string.widget_host_failed);
            }
            return;
        }
        addWidgetTile(id, info);
    }

    private Bundle widgetConfigureOptions() {
        if (Build.VERSION.SDK_INT < 34) return null;
        try {
            Class<?> aoCls = Class.forName("android.app.ActivityOptions");
            Object ao = aoCls.getMethod("makeBasic").invoke(null);
            // MODE_BACKGROUND_ACTIVITY_START_ALLOWED = 1 (required on Android 14+ for widget configure)
            aoCls.getMethod("setPendingIntentBackgroundActivityStartMode", int.class)
                    .invoke(ao, Integer.valueOf(1));
            return (Bundle) aoCls.getMethod("toBundle").invoke(ao);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean launchWidgetConfigure(int id, AppWidgetProviderInfo info, int requestCode) {
        Bundle opts = widgetConfigureOptions();
        // AppWidgetHost.startAppWidgetConfigureActivityForResult is API 21; reach it reflectively
        // so non-exported or profile-owned configure activities work across Android 5-15.
        boolean viaHost = false;
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                Method m = host().getClass().getMethod("startAppWidgetConfigureActivityForResult",
                        Activity.class, int.class, int.class, int.class, Bundle.class);
                m.invoke(host(), this, Integer.valueOf(id), Integer.valueOf(0),
                        Integer.valueOf(requestCode), opts);
                viaHost = true;
            } catch (Throwable ignored) {
                viaHost = false;
            }
        }
        if (viaHost) return true;
        ComponentName cmp = info.configure;
        if (cmp == null) return false;
        try {
            Intent intent = new Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE);
            intent.setComponent(cmp);
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
            if (opts != null && Build.VERSION.SDK_INT >= 16) {
                Method m = Activity.class.getMethod("startActivityForResult", Intent.class, int.class, Bundle.class);
                m.invoke(this, intent, Integer.valueOf(requestCode), opts);
            } else {
                startActivityForResult(intent, requestCode);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Create the `widget/<id>` tile and bring its host view to life immediately. */
    private void addWidgetTile(final int id, final AppWidgetProviderInfo info) {
        activeAddingWidgetIds.add(Integer.valueOf(id));
        try {
            lastWidgetError = null;
            final String tileId = "widget/" + id;
            widgetMissing.remove(tileId);
            widgetUpdated.remove(Integer.valueOf(id));
            startWidgetListening();
            if (!modelLoaded) {
                // Activity was recreated while the user was in Bind/Configure: wait for reload()
                // so we never save a half-loaded model over the user's real desktop layout.
                pendingAddedWidgets.add(new LitePair<Integer, AppWidgetProviderInfo>(Integer.valueOf(id), info));
                Panel.closeAll();
                return;
            }
            Tile tile = findTile(tileId);
            if (tile == null) {
                int[] cells = widgetCells(info);
                tile = new Tile(tileId, cells[0], cells[1]);
                model.tiles.add(tile);
            }
            model.reflow();
            Panel.closeAll();
            focus(tile);
            final String arrivalId = tile.id;
            board.post(new Runnable() {
                @Override
                public void run() {
                    ensureWidgetViews();
                    widgetsDirty = true;
                    board.animateArrival(arrivalId);
                    board.invalidate();
                    forceWidgetUpdate(id);
                }
            });
        } finally {
            activeAddingWidgetIds.remove(Integer.valueOf(id));
        }
    }

    /** Long-press on an interactive widget hands the drag to the board. */
    public void beginWidgetDrag(String id, float rawX, float rawY) {
        int[] loc = new int[2];
        board.getLocationOnScreen(loc);
        board.beginExternalDrag(id, rawX - loc[0], rawY - loc[1]);
    }

    /** Ask the provider to (re)send its RemoteViews; new binds can otherwise stay blank. */
    private void forceWidgetUpdate(final int id) {
        if (!widgetUpdated.add(Integer.valueOf(id))) return;
        AppWidgetProviderInfo info = null;
        try {
            info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id);
        } catch (Throwable ignored) {
        }
        if (info == null) return;
        BoardWidgetView view = widgetViews.get("widget/" + id);
        if (view != null) {
            int w = view.appliedW > 0 ? view.appliedW : view.getWidth();
            int h = view.appliedH > 0 ? view.appliedH : view.getHeight();
            if (w > 0 && h > 0) commitWidgetSize(view, w, h);
        }
        if (Build.VERSION.SDK_INT >= 16) {
            try {
                AppWidgetManager mgr = AppWidgetManager.getInstance(this);
                Bundle opts = (Bundle) AppWidgetManager.class.getMethod("getAppWidgetOptions", int.class)
                        .invoke(mgr, Integer.valueOf(id));
                Bundle copy = opts != null ? new Bundle(opts) : initialWidgetOptions(info);
                copy.putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                        AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);
                AppWidgetManager.class.getMethod("updateAppWidgetOptions", int.class, Bundle.class)
                        .invoke(mgr, Integer.valueOf(id), copy);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Choose a separate image for the in-app lock page. */
    public void chooseLockWallpaper() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, REQUEST_LOCK_WALLPAPER);
        } catch (Throwable t) {
            toast(R.string.z_unavailable);
        }
    }

    /**
     * Cell span for a provider's minWidth/minHeight (both in pixels per AppWidgetProviderInfo).
     * Uses the measured grid cell pitch in px when laid out, otherwise 72dp in px; snaps to a
     * size [Tile.parse] accepts so the tile survives a save/load round trip.
     */
    private int[] widgetCells(AppWidgetProviderInfo info) {
        float pitch = board.cellPitch();
        float density = Math.max(1f, getResources().getDisplayMetrics().density);
        float cellPx = pitch > 0f ? pitch : 72f * density;
        int w = Compat.clamp(Math.max(1, (int) Math.ceil(info.minWidth / cellPx)), 1, 16);
        int h = Compat.clamp(Math.max(1, (int) Math.ceil(info.minHeight / cellPx)), 1, 16);
        int[][] sizes = new int[][]{{1, 1}, {2, 2}, {2, 1}, {4, 2}, {1, 2}, {2, 4}, {4, 4}, {8, 8}};
        int best = Integer.MAX_VALUE;
        int bw = 4;
        int bh = 4;
        for (int i = 0; i < sizes.length; i++) {
            int d = Math.abs(sizes[i][0] - w) + Math.abs(sizes[i][1] - h);
            if (d < best) {
                best = d;
                bw = sizes[i][0];
                bh = sizes[i][1];
            }
        }
        return new int[]{bw, bh};
    }

    /** Commit real DP dimensions to the widget provider so responsive layouts render properly. */
    private void commitWidgetSize(final BoardWidgetView view, int wPx, int hPx) {
        if (wPx <= 0 || hPx <= 0) return;
        float d = Math.max(1f, getResources().getDisplayMetrics().density);
        int wDp = Math.max(1, Math.round(wPx / d));
        int hDp = Math.max(1, Math.round(hPx / d));
        view.appliedW = wPx;
        view.appliedH = hPx;
        Bundle b = new Bundle();
        b.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wDp);
        b.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hDp);
        b.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wDp);
        b.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hDp);
        b.putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                Class<?> sizeF = Class.forName("android.util.SizeF");
                Object sf = sizeF.getConstructor(float.class, float.class)
                        .newInstance(Float.valueOf((float) wDp), Float.valueOf((float) hDp));
                List<Object> sizes = Collections.singletonList(sf);
                Method m = view.getClass().getMethod("updateAppWidgetSize", Bundle.class, List.class);
                m.invoke(view, b, sizes);
            } else {
                Method m = view.getClass().getMethod("updateAppWidgetSize",
                        Bundle.class, int.class, int.class, int.class, int.class);
                m.invoke(view, b, Integer.valueOf(wDp), Integer.valueOf(hDp),
                        Integer.valueOf(wDp), Integer.valueOf(hDp));
            }
        } catch (Throwable ignored) {
        }
    }

    /** Create (and register) the host view for one `widget/<id>` tile; null if provider is missing. */
    private BoardWidgetView createWidgetView(String id) {
        Integer appWidgetId = parseIntOrNull(substringAfter(id, '/'));
        if (appWidgetId == null) return null;
        AppWidgetProviderInfo info = null;
        try {
            info = AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId.intValue());
        } catch (Throwable ignored) {
        }
        if (info == null) {
            widgetMissing.add(id);
            recordWidgetError("createView(" + appWidgetId + "): info==null", null);
            return null;
        }
        widgetMissing.remove(id);
        startWidgetListening();
        BoardWidgetView made = null;
        try {
            AppWidgetHostView base = host().createView(widgetInflationContext(), appWidgetId.intValue(), info);
            if (base instanceof BoardWidgetView) made = (BoardWidgetView) base;
        } catch (Throwable err) {
            recordWidgetError("host.createView(" + appWidgetId + ")", err);
            made = null;
        }
        if (made != null) {
            made.attach(this, board);
            made.tileId = id;
            made.widgetId = appWidgetId.intValue();
            made.setPadding(0, 0, 0, 0);
        }
        return made;
    }

    /**
     * Inflate and attach any missing [BoardWidgetView]s outside of `onDraw`, giving each one
     * real non-zero `FrameLayout.LayoutParams(w, h)` so its inflated `RemoteViews` children are
     * measured at full tile size rather than collapsing to 0x0.
     */
    public void ensureWidgetViews() {
        if (isFinishing() || isDestroyedCompat() || board == null) return;
        List<Tile> tiles = model.tiles;
        boolean added = false;
        int i = 0;
        while (i < tiles.size()) {
            String id = tiles.get(i).id;
            i++;
            if (!id.startsWith("widget/")) continue;
            if (widgetViews.containsKey(id)) continue;
            BoardWidgetView made = createWidgetView(id);
            if (made == null) continue;
            boolean hasRect = board.tileScreenRect(id, widgetRect, widgetFx);
            int l = hasRect ? Math.round(widgetRect.left) : 0;
            int t = hasRect ? Math.round(widgetRect.top) : 0;
            float density = getResources().getDisplayMetrics().density;
            int w = hasRect ? Math.max(1, Math.round(widgetRect.right) - l)
                    : Math.max(1, Math.round(160f * density));
            int h = hasRect ? Math.max(1, Math.round(widgetRect.bottom) - t)
                    : Math.max(1, Math.round(160f * density));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.TOP | Gravity.START);
            widgetViews.put(id, made);
            widgetLayer.addView(made, lp);
            made.measure(
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            );
            made.layout(0, 0, w, h);
            Compat.setViewPositionCompat(made, (float) l, (float) t);
            made.applyCornerRadius(Math.min(visuals.getRadius(), Math.min(w, h) * .5f));
            float alpha = hasRect ? widgetFx[0] : 0f;
            Compat.setViewAlpha(made, alpha);
            made.setVisibility(!hasRect || alpha <= 0.004f ? View.INVISIBLE : View.VISIBLE);
            if (hasRect) commitWidgetSize(made, w, h);
            added = true;
        }
        if (added) {
            widgetsDirty = true;
            board.invalidate();
        }
    }

    /**
     * Free system app-widget ids that this host still holds but no tile references (left by
     * cancelled bind/configure flows or crashed providers), so they never accumulate as
     * provider-less zombies. Ids currently in a pick/bind/configure flow are kept.
     */
    private void purgeOrphanWidgetIds() {
        if (Build.VERSION.SDK_INT < 26) return;
        if (pendingWidgetIdMem > 0 || pendingBindWidgetIdMem > 0 || pendingConfigureWidgetIdMem > 0
                || !pendingAddedWidgets.isEmpty() || !activeAddingWidgetIds.isEmpty()) return;
        int[] held = null;
        try {
            Object r = host().getClass().getMethod("getAppWidgetIds").invoke(host());
            held = (int[]) r;
        } catch (Throwable ignored) {
            held = null;
        }
        if (held == null || held.length == 0) return;
        HashSet<Integer> pending = new HashSet<Integer>();
        pending.add(Integer.valueOf(pendingWidgetIdMem));
        pending.add(Integer.valueOf(pendingBindWidgetIdMem));
        pending.add(Integer.valueOf(pendingConfigureWidgetIdMem));
        pending.add(Integer.valueOf(p.getInt(KEY_PENDING_WIDGET_ID, 0)));
        pending.add(Integer.valueOf(p.getInt(KEY_PENDING_BIND_ID, 0)));
        pending.add(Integer.valueOf(p.getInt(KEY_PENDING_CONFIGURE_ID, 0)));
        pending.addAll(activeAddingWidgetIds);
        for (int i = 0; i < pendingAddedWidgets.size(); i++) {
            pending.add(pendingAddedWidgets.get(i).first);
        }
        HashSet<Integer> used = new HashSet<Integer>();
        String[] keys = new String[]{"tiles", "tilesAll"};
        for (int k = 0; k < keys.length; k++) {
            String raw = p.getString(keys[k], null);
            if (raw == null) continue;
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    String id = o != null ? o.optString("id", "") : "";
                    if (id.startsWith("widget/")) {
                        Integer n = parseIntOrNull(substringAfter(id, '/'));
                        if (n != null) used.add(n);
                    }
                }
            } catch (Throwable t) {
                return;
            }
        }
        for (int i = 0; i < model.tiles.size(); i++) {
            Tile t = model.tiles.get(i);
            if (t.id.startsWith("widget/")) {
                Integer n = parseIntOrNull(substringAfter(t.id, '/'));
                if (n != null) used.add(n);
            }
        }
        for (int i = 0; i < held.length; i++) {
            Integer wid = Integer.valueOf(held[i]);
            if (!used.contains(wid) && !pending.contains(wid)) {
                try {
                    host().deleteAppWidgetId(held[i]);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** Release a widget tile's host view and its system app-widget id. */
    private void releaseWidgetTile(String id) {
        if (!id.startsWith("widget/")) return;
        widgetMissing.remove(id);
        BoardWidgetView v = widgetViews.remove(id);
        if (v != null) widgetLayer.removeView(v);
        Integer appWidgetId = parseIntOrNull(substringAfter(id, '/'));
        if (appWidgetId == null) return;
        try {
            host().deleteAppWidgetId(appWidgetId.intValue());
        } catch (Throwable ignored) {
        }
    }

    /** Drop host views (and free system ids) for widget tiles that left the model. */
    private void reconcileWidgetViews() {
        if (widgetViews.isEmpty() && widgetMissing.isEmpty()) return;
        widgetLive.clear();
        List<Tile> tiles = model.tiles;
        int i = 0;
        while (i < tiles.size()) {
            String id = tiles.get(i).id;
            if (id.startsWith("widget/")) widgetLive.add(id);
            i++;
        }
        widgetStale.clear();
        Iterator<String> keys = widgetViews.keySet().iterator();
        while (keys.hasNext()) {
            String key = keys.next();
            if (!widgetLive.contains(key)) widgetStale.add(key);
        }
        i = 0;
        while (i < widgetStale.size()) {
            releaseWidgetTile(widgetStale.get(i));
            i++;
        }
        widgetMissing.retainAll(new HashSet<String>(widgetLive));
    }

    /**
     * Position and size host views over their tiles. Called from Board.onDraw; gated by
     * [widgetsDirty] and per-view change detection. Uses real LayoutParams + GPU translationX/Y
     * so RemoteViews updates never collapse to 0x0 and scrolling never triggers layout passes.
     * Allocates nothing on the animation path; view creation & size broadcasts are posted outside draw.
     */
    public void syncAppWidgets() {
        if (!widgetsDirty) return;
        widgetsDirty = false;
        if (isFinishing() || isDestroyedCompat() || board == null) return;
        List<Tile> tiles = model.tiles;
        boolean any = false;
        int i = 0;
        while (i < tiles.size()) {
            if (tiles.get(i).id.startsWith("widget/")) {
                any = true;
                break;
            }
            i++;
        }
        if (!any && widgetViews.isEmpty()) return;
        boolean needEnsure = false;
        widgetLive.clear();
        i = 0;
        while (i < tiles.size()) {
            String id = tiles.get(i).id;
            i++;
            if (!id.startsWith("widget/")) continue;
            final BoardWidgetView view = widgetViews.get(id);
            if (view == null) {
                if (!widgetMissing.contains(id)) needEnsure = true;
                continue;
            }
            if (!board.tileScreenRect(id, widgetRect, widgetFx)) {
                if (view.getVisibility() != View.INVISIBLE) view.setVisibility(View.INVISIBLE);
                continue;
            }
            int l = Math.round(widgetRect.left);
            int t = Math.round(widgetRect.top);
            int r = Math.round(widgetRect.right);
            int b = Math.round(widgetRect.bottom);
            final int w = r - l;
            final int h = b - t;
            if (w <= 0 || h <= 0) {
                if (view.getVisibility() != View.INVISIBLE) view.setVisibility(View.INVISIBLE);
                continue;
            }
            widgetLive.add(id);
            float alpha = widgetFx[0] * motion.tileAlpha(id);
            int vis = alpha <= 0.004f ? View.INVISIBLE : View.VISIBLE;
            if (view.getVisibility() != vis) view.setVisibility(vis);
            if (Compat.getViewAlpha(view) != alpha) Compat.setViewAlpha(view, alpha);
            Compat.setViewPositionCompat(view, (float) l, (float) t);
            ViewGroup.LayoutParams rawLp = view.getLayoutParams();
            if (rawLp instanceof FrameLayout.LayoutParams) {
                final FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
                if (lp.width != w || lp.height != h
                        || view.getMeasuredWidth() != w || view.getMeasuredHeight() != h) {
                    lp.width = w;
                    lp.height = h;
                    lp.gravity = Gravity.TOP | Gravity.START;
                    view.measure(
                            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
                    );
                    view.layout(0, 0, w, h);
                    view.post(new Runnable() {
                        @Override
                        public void run() {
                            view.requestLayout();
                        }
                    });
                }
            }
            view.applyCornerRadius(Math.min(visuals.getRadius(), Math.min(w, h) * .5f));
            // Commit DP size to the provider only after a resize morph (fx kind 2) settles.
            if (widgetFx[1] == 0f && (view.appliedW != w || view.appliedH != h)) {
                view.appliedW = w;
                view.appliedH = h;
                view.post(new Runnable() {
                    @Override
                    public void run() {
                        commitWidgetSize(view, w, h);
                    }
                });
            }
        }
        Iterator<Map.Entry<String, BoardWidgetView>> entries = widgetViews.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<String, BoardWidgetView> e = entries.next();
            BoardWidgetView view = e.getValue();
            if (!widgetLive.contains(e.getKey()) && view.getVisibility() != View.INVISIBLE) {
                view.setVisibility(View.INVISIBLE);
            }
        }
        if (needEnsure && !ensureWidgetsPosted) {
            ensureWidgetsPosted = true;
            widgetLayer.post(ensureWidgetsRunnable);
        }
    }

    public RectF anchorForTile(String id) {
        RectF rect = board.visibleRect(id);
        if (rect == null) return null;
        int[] loc = new int[2];
        board.getLocationOnScreen(loc);
        rect.offset(loc[0], loc[1]);
        return rect;
    }

    public void appActions(final App a, final boolean fromDrawer, RectF anchor, final View page, final RectF pageCell) {
        final Panel sheet = new Panel(this, a.name,
                anchor != null ? anchor : (fromDrawer ? null : anchorForTile(a.id)),
                false, p.getBoolean("menu.horizontal", false));
        boolean more = fromDrawer || p.getBoolean("homeShortcuts", true);
        if (more && Build.VERSION.SDK_INT >= 25 && launcherHasShortcutHostPermission()) {
            shortcuts(sheet, a, page, pageCell);
        }
        if (fromDrawer) {
            sheet.row(getString(R.string.z_pin), R.drawable.ic_pin, new Runnable() {
                @Override
                public void run() {
                    pin(a.id);
                }
            });
        } else {
            sheet.row(getString(R.string.z_unpin), R.drawable.ic_unpin, new Runnable() {
                @Override
                public void run() {
                    if (isLocked()) {
                        toast(R.string.z_locked);
                    } else {
                        board.finishEdit();
                        Tile tile = findTile(a.id);
                        if (tile != null) removeTileAnimated(tile);
                        if (model.all()) model.removed.add(a.id);
                    }
                }
            });
        }
        sheet.row(getString(R.string.z_reading), R.drawable.ic_language, new Runnable() {
            @Override
            public void run() {
                JSONObject readings;
                try {
                    readings = new JSONObject(p.getString("readings", "{}"));
                } catch (Throwable t) {
                    readings = new JSONObject();
                }
                final JSONObject fReadings = readings;
                final EditText field = new EditText(Home.this);
                field.setHint(a.name);
                field.setText(fReadings.optString(a.id, ""));
                field.setSingleLine();
                field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(96)});
                AlertDialog dlg = new AlertDialog.Builder(Home.this)
                        .setTitle(R.string.z_reading)
                        .setView(field)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                String value = field.getText().toString().trim();
                                try {
                                    if (value.length() == 0) fReadings.remove(a.id);
                                    else fReadings.put(a.id, value);
                                } catch (Throwable ignored) {
                                }
                                Compat.applyPrefs(p.edit().putString("readings", fReadings.toString()));
                                reload();
                            }
                        }).create();
                showDialogKeepingBars(dlg);
            }
        });
        if (more) {
            sheet.row(getString(R.string.z_edit), R.drawable.ic_theme, new Runnable() {
                @Override
                public void run() {
                    visuals.editIcon(a.component);
                }
            });
            if (!isLocked()) {
                sheet.row(getString(R.string.z_hide), R.drawable.ic_hide, new Runnable() {
                    @Override
                    public void run() {
                        board.finishEdit();
                        model.hidden.add(a.id);
                        model.compactIfEnabled();
                        refresh();
                    }
                });
            }
        }
        sheet.row(getString(R.string.z_uninstall), R.drawable.ic_trash, new Runnable() {
            @Override
            public void run() {
                board.finishEdit();
                launchIntent(new Intent(Intent.ACTION_DELETE,
                        Uri.fromParts("package", a.component.getPackageName(), null)));
            }
        });
        if (!fromDrawer) {
            final Tile tile = findTile(a.id);
            if (tile != null) {
                if (!isLocked()) {
                    sheet.row(getString(R.string.z_tile_size) + "  " + tile.w + " \u00d7 " + tile.h,
                            R.drawable.ic_grid, new Runnable() {
                                @Override
                                public void run() {
                                    chooseTileSize(tile);
                                }
                            });
                }
                final String rectKey = RectTileSpec.sizeKeyFor(tile.w, tile.h);
                if (rectKey != null) {
                    sheet.row(getString(R.string.tile_layout_editor) + "  " + tile.w + " \u00d7 " + tile.h,
                            R.drawable.ic_grid, new Runnable() {
                                @Override
                                public void run() {
                                    new AppTileEditor(Home.this, p, rectKey, a).show();
                                }
                            });
                }
                sheet.row(getString(R.string.z_tile_opacity), R.drawable.ic_theme, new Runnable() {
                    @Override
                    public void run() {
                        editTileOpacity(tile);
                    }
                });
            }
        }
        sheet.show();
    }

    private void applyTileSize(final Tile t, int w, int h) {
        Layout layout = model.layout;
        Span s = findSpan(t.id);
        final RectF from = board.visibleRect(t.id);
        t.w = w;
        t.h = h;
        model.place(t, s != null ? s.x : 0, s != null ? s.y : 0);
        board.rebuild();
        board.goTo(t.id);
        if (from != null) {
            final String tileId = t.id;
            board.post(new Runnable() {
                @Override
                public void run() {
                    board.animateResize(tileId, from);
                }
            });
        }
        Span placed = findSpan(t.id);
        if (placed != null && (placed.w != w || placed.h != h) && !layout.infinite) {
            int needCols = layout.paged ? Math.max(layout.cols, w) : layout.cols;
            int needRows = Math.max(layout.rows, h);
            toast(getString(R.string.tile_size_grid_too_small,
                    Integer.valueOf(layout.cols), Integer.valueOf(layout.rows),
                    Integer.valueOf(w), Integer.valueOf(h),
                    Integer.valueOf(needCols), Integer.valueOf(needRows)));
        }
    }

    private void chooseTileSize(final Tile t) {
        App app = model.installed.get(t.id);
        String label = app != null ? app.name : getString(title(t.id));
        Panel panel = new Panel(this, label + " \u00b7 " + getString(R.string.z_tile_size));
        panel.noDraft();
        List<Tile.Size> sizes = t.sizes();
        for (int i = 0; i < sizes.size(); i++) {
            Tile.Size sz = sizes.get(i);
            final int w = sz.w;
            final int h = sz.h;
            String mark = (t.w == w && t.h == h) ? "\u2713    " : "";
            panel.row(mark + w + " \u00d7 " + h, new Runnable() {
                @Override
                public void run() {
                    applyTileSize(t, w, h);
                }
            });
        }
        panel.show();
    }

    public void options(Tile t) {
        options(t, false, null);
    }

    public void options(final Tile t, boolean fromDrawer, RectF anchor) {
        final App a = model.installed.get(t.id);
        Integer hostedWidgetId = t.id.startsWith("widget/") ? parseIntOrNull(substringAfter(t.id, '/')) : null;
        AppWidgetProviderInfo hostedInfo = null;
        if (hostedWidgetId != null) {
            try {
                hostedInfo = AppWidgetManager.getInstance(this).getAppWidgetInfo(hostedWidgetId.intValue());
            } catch (Throwable ignored) {
            }
        }
        String label;
        if (hostedWidgetId != null) {
            String providerTitle = "";
            if (hostedInfo != null) {
                try {
                    providerTitle = widgetLabelOf(hostedInfo);
                } catch (Throwable ignored) {
                }
            }
            providerTitle = providerTitle.trim();
            if (providerTitle.length() > 0) label = providerTitle;
            else label = getString(R.string.widget_host_tile, hostedWidgetId.toString());
        } else {
            label = a != null ? a.name : getString(title(t.id));
        }
        final Panel panel = new Panel(this, label, anchor, false, p.getBoolean("menu.horizontal", false));
        boolean widget = "clock".equals(t.id) || "weather".equals(t.id) || "calendar".equals(t.id)
                || "alarm".equals(t.id) || "music".equals(t.id) || "controls".equals(t.id);
        final boolean isWidget = widget;
        if (hostedWidgetId != null && hostedInfo != null && hostedInfo.configure != null) {
            final int hostedId = hostedWidgetId.intValue();
            final AppWidgetProviderInfo hostedRef = hostedInfo;
            panel.row(getString(R.string.z_widget_edit), R.drawable.ic_settings, new Runnable() {
                @Override
                public void run() {
                    launchWidgetConfigure(hostedId, hostedRef, REQUEST_RECONFIGURE_APPWIDGET);
                }
            });
        }
        if (widget) {
            if ("weather".equals(t.id)) {
                panel.row(getString(R.string.wx_location_source_title) + "  \u00b7  " + weather.statusSummary(),
                        R.drawable.weather_partly, new Runnable() {
                            @Override
                            public void run() {
                                weather.settings();
                            }
                        });
            }
            int icon;
            if ("clock".equals(t.id)) icon = R.drawable.ic_clock;
            else if ("weather".equals(t.id)) icon = R.drawable.weather_partly;
            else if ("calendar".equals(t.id)) icon = R.drawable.ic_calendar;
            else if ("alarm".equals(t.id)) icon = R.drawable.ic_alarm;
            else icon = R.drawable.ic_music;
            panel.row(getString(R.string.z_widget_edit), icon, new Runnable() {
                @Override
                public void run() {
                    if ("clock".equals(t.id)) widgets.editClock(t.w, t.h);
                    else WidgetLayoutEditor.show(Home.this, t);
                }
            });
            if (!isLocked()) {
                panel.row(getString(R.string.z_widget_delete), R.drawable.ic_close, new Runnable() {
                    @Override
                    public void run() {
                        removeTileAnimated(t);
                    }
                });
            }
        }
        panel.row(getString(R.string.z_tile_opacity), R.drawable.ic_theme, new Runnable() {
            @Override
            public void run() {
                editTileOpacity(t);
            }
        });
        if (a == null && !widget && ("settings".equals(t.id) || "drawer".equals(t.id))) {
            panel.row(getString(R.string.z_edit), R.drawable.ic_theme, new Runnable() {
                @Override
                public void run() {
                    visuals.editGlyph(t.id);
                }
            });
        }
        if (a != null && fromDrawer) {
            panel.row(getString(R.string.z_pin), R.drawable.ic_grid, new Runnable() {
                @Override
                public void run() {
                    pin(a.id);
                }
            });
        }
        if (!fromDrawer && !isLocked()) {
            List<Tile.Size> sizes = t.sizes();
            for (int i = 0; i < sizes.size(); i++) {
                Tile.Size sz = sizes.get(i);
                final int w = sz.w;
                final int h = sz.h;
                String mark = (t.w == w && t.h == h) ? "\u2713    " : "";
                panel.row(mark + w + " \u00d7 " + h, new Runnable() {
                    @Override
                    public void run() {
                        applyTileSize(t, w, h);
                    }
                });
            }
            if (!widget && (!model.all() || a == null)) {
                panel.row(getString(R.string.z_unpin), R.drawable.ic_close, new Runnable() {
                    @Override
                    public void run() {
                        removeTileAnimated(t);
                    }
                });
            }
        }
        if (a != null) {
            final String rectKey = !fromDrawer ? RectTileSpec.sizeKeyFor(t.w, t.h) : null;
            if (rectKey != null) {
                panel.row(getString(R.string.tile_layout_editor) + "  " + t.w + " \u00d7 " + t.h,
                        R.drawable.ic_grid, new Runnable() {
                            @Override
                            public void run() {
                                new AppTileEditor(Home.this, p, rectKey, a).show();
                            }
                        });
            }
            panel.row(getString(R.string.z_edit), R.drawable.ic_theme, new Runnable() {
                @Override
                public void run() {
                    visuals.editIcon(a.component);
                }
            });
            if (!isLocked()) {
                panel.row(getString(R.string.z_hide), R.drawable.ic_hide, new Runnable() {
                    @Override
                    public void run() {
                        model.hidden.add(a.id);
                        model.compactIfEnabled();
                        refresh();
                    }
                });
            }
            panel.row(getString(R.string.z_info), R.drawable.ic_about, new Runnable() {
                @Override
                public void run() {
                    launchIntent(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + a.component.getPackageName())));
                }
            });
        }
        panel.row(getString(R.string.z_settings), R.drawable.ic_settings, new Runnable() {
            @Override
            public void run() {
                settings();
            }
        });
        panel.show();
    }

    private void editTileOpacity(Tile tile) {
        new TileOpacityEditor(tile).show();
    }

    /** Inner editor for the per-tile custom opacity sheet (mirrors the original local functions). */
    private final class TileOpacityEditor {
        private final String id;
        private final int global;
        private final Panel panel;
        private final TextView captionView;
        private final SeekBar seek;
        private Integer custom;

        TileOpacityEditor(Tile tile) {
            this.id = tile.id;
            this.global = Compat.clamp(p.getInt("visual.alpha", 100), 0, 100);
            this.panel = new Panel(Home.this, getString(R.string.z_tile_opacity));
            this.custom = tileAlphas.get(id);
            this.captionView = panel.text("", 15f);
            label();
            this.seek = new SeekBar(Home.this);
            seek.setMax(100);
            seek.setProgress(custom != null ? custom.intValue() : global);
            Compat.tintSeekBar(seek, panel.accent);
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar bar, int value, boolean user) {
                    if (user) persist(Integer.valueOf(value));
                }

                @Override
                public void onStartTrackingTouch(SeekBar bar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar bar) {
                }
            });
            panel.column().addView(seek, -1, panel.dp(36));
            panel.note(getString(R.string.z_tile_opacity_hint));
            panel.row(getString(R.string.z_follow_global), R.drawable.ic_reset, false, new Runnable() {
                @Override
                public void run() {
                    seek.setProgress(global);
                    persist(null);
                }
            });
            panel.row(getString(android.R.string.ok), R.drawable.ic_theme, new Runnable() {
                @Override
                public void run() {
                    persist(Integer.valueOf(seek.getProgress()));
                }
            });
        }

        void label() {
            if (custom == null) {
                captionView.setText(getString(R.string.z_tile_opacity_following, global));
            } else {
                captionView.setText(getString(R.string.z_tile_opacity_value, custom.intValue()));
            }
        }

        void persist(Integer value) {
            custom = value;
            if (value == null) tileAlphas.remove(id);
            else tileAlphas.put(id, value);
            JSONObject obj;
            try {
                obj = new JSONObject(p.getString("tile.opacity", "{}"));
            } catch (Throwable t) {
                obj = new JSONObject();
            }
            try {
                if (value == null) obj.remove(id);
                else obj.put(id, value.intValue());
            } catch (Throwable ignored) {
            }
            Compat.applyPrefs(p.edit().putString("tile.opacity", obj.toString()));
            label();
            board.invalidate();
        }

        void show() {
            panel.show();
        }
    }

    // -------------------------------------------------------------- app shortcuts (API 25+)
    private boolean launcherHasShortcutHostPermission() {
        if (launcherApps == null || Build.VERSION.SDK_INT < 25) return false;
        try {
            Object r = launcherApps.getClass().getMethod("hasShortcutHostPermission").invoke(launcherApps);
            return Boolean.TRUE.equals(r);
        } catch (Throwable t) {
            return false;
        }
    }

    private int shortcutQueryFlags() {
        int flags = 0;
        try {
            Class<?> qcls = Class.forName("android.content.pm.LauncherApps$ShortcutQuery");
            int dynamic = qcls.getField("FLAG_MATCH_DYNAMIC").getInt(null);
            int manifest = qcls.getField("FLAG_MATCH_MANIFEST").getInt(null);
            int pinned = qcls.getField("FLAG_MATCH_PINNED").getInt(null);
            flags = dynamic | manifest | pinned;
        } catch (Throwable ignored) {
        }
        return flags != 0 ? flags : 7;
    }

    private List<Object> loadShortcuts(App app) {
        try {
            Class<?> qcls = Class.forName("android.content.pm.LauncherApps$ShortcutQuery");
            Object q = qcls.newInstance();
            qcls.getMethod("setActivity", ComponentName.class).invoke(q, app.component);
            qcls.getMethod("setPackage", String.class).invoke(q, app.component.getPackageName());
            qcls.getMethod("setQueryFlags", int.class).invoke(q, Integer.valueOf(shortcutQueryFlags()));
            Class<?> userCls = Class.forName("android.os.UserHandle");
            Method m = launcherApps.getClass().getMethod("getShortcuts", qcls, userCls);
            Object list = m.invoke(launcherApps, q, userHandle);
            if (list instanceof List) {
                @SuppressWarnings("unchecked")
                List<Object> result = (List<Object>) list;
                return result;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private boolean shortcutEnabled(Object shortcut) {
        try {
            Object r = shortcut.getClass().getMethod("isEnabled").invoke(shortcut);
            return Boolean.TRUE.equals(r);
        } catch (Throwable t) {
            return false;
        }
    }

    private int shortcutRank(Object shortcut) {
        try {
            Object r = shortcut.getClass().getMethod("getRank").invoke(shortcut);
            if (r instanceof Integer) return ((Integer) r).intValue();
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private String shortcutLabel(Object shortcut) {
        String label = null;
        try {
            Object r = shortcut.getClass().getMethod("getShortLabel").invoke(shortcut);
            if (r != null) label = r.toString();
        } catch (Throwable ignored) {
        }
        if (label != null && label.length() > 0) return label;
        try {
            Object r = shortcut.getClass().getMethod("getId").invoke(shortcut);
            if (r != null) return r.toString();
        } catch (Throwable ignored) {
        }
        return label != null ? label : "";
    }

    private Drawable shortcutIcon(Object shortcut, int densityDpi) {
        try {
            Class<?> si = Class.forName("android.content.pm.ShortcutInfo");
            Method m = launcherApps.getClass().getMethod("getShortcutIconDrawable", si, int.class);
            Object r = m.invoke(launcherApps, shortcut, Integer.valueOf(densityDpi));
            return r instanceof Drawable ? (Drawable) r : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private boolean startShortcut(Object shortcut, Rect bounds, Bundle options) {
        try {
            Class<?> si = Class.forName("android.content.pm.ShortcutInfo");
            Method m = launcherApps.getClass().getMethod("startShortcut", si, Rect.class, Bundle.class);
            m.invoke(launcherApps, shortcut, bounds, options);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void shortcuts(final Panel panel, final App app, final View page, final RectF pageCell) {
        if (launcherApps == null || Build.VERSION.SDK_INT < 25) {
            panel.relayout();
            return;
        }
        AsyncPool.Task task = AsyncPool.ioToMain(new AsyncPool.Producer<List<Object>>() {
            @Override
            public List<Object> run() {
                return loadShortcuts(app);
            }
        }, new AsyncPool.Consumer<List<Object>>() {
            @Override
            public void accept(List<Object> list) {
                if (list == null) {
                    panel.relayout();
                    return;
                }
                ArrayList<Object> enabled = new ArrayList<Object>();
                for (int i = 0; i < list.size(); i++) {
                    Object s = list.get(i);
                    if (shortcutEnabled(s)) enabled.add(s);
                }
                Collections.sort(enabled, new Comparator<Object>() {
                    @Override
                    public int compare(Object a, Object b) {
                        int ra = shortcutRank(a);
                        int rb = shortcutRank(b);
                        if (ra < rb) return -1;
                        if (ra > rb) return 1;
                        return 0;
                    }
                });
                addShortcutRows(panel, app, page, pageCell, enabled, 0);
            }
        });
        track(task);
    }

    private void addShortcutRows(final Panel panel, final App app, final View page, final RectF pageCell,
                                 final List<Object> shortcuts, final int index) {
        if (index >= shortcuts.size()) {
            panel.relayout();
            return;
        }
        if (!panel.isShowing()) return;
        final Object shortcut = shortcuts.get(index);
        final int densityDpi = getResources().getDisplayMetrics().densityDpi;
        AsyncPool.Task task = AsyncPool.ioToMain(new AsyncPool.Producer<Drawable>() {
            @Override
            public Drawable run() {
                return shortcutIcon(shortcut, densityDpi);
            }
        }, new AsyncPool.Consumer<Drawable>() {
            @Override
            public void accept(Drawable icon) {
                if (!panel.isShowing()) return;
                String label = shortcutLabel(shortcut);
                final Runnable click = new Runnable() {
                    @Override
                    public void run() {
                        board.finishEdit();
                        RectF rect = page != null ? pageCell : board.visibleRect(app.id);
                        final View srcView = page != null ? page : board;
                        final Rect bounds = (rect != null && !rect.isEmpty()) ? screenBoundsFor(srcView, rect) : null;
                        final Motion.LaunchCallback start = new Motion.LaunchCallback() {
                            @Override
                            public void launch(Bundle options) {
                                if (!startShortcut(shortcut, bounds, options)) failedLaunch();
                            }
                        };
                        if (rect == null || (page != null && !Compat.isAttached(page))) {
                            motion.rememberLaunched(app.id, app.component.getPackageName(), page != null);
                            start.launch(null);
                        } else {
                            Span span = page == null ? findSpan(app.id) : null;
                            measureAppIcon(rect,
                                    page != null ? p.getBoolean("drawer.showLabels", true) : visuals.getLabels(),
                                    span);
                            motion.open(rect, dest, app.id, srcView, icon(app),
                                    app.component.getPackageName(), start);
                        }
                    }
                };
                TextView row = panel.row(label, icon == null ? R.drawable.ic_link : 0, click);
                if (icon != null) {
                    icon.setBounds(0, 0, panel.dp(24), panel.dp(24));
                    Compat.setCompoundDrawablesStart(row, icon, null, null, null);
                    row.setCompoundDrawablePadding(panel.dp(16));
                }
                addShortcutRows(panel, app, page, pageCell, shortcuts, index + 1);
            }
        });
        track(task);
    }

    // --------------------------------------------------------------- system bars
    private static final int UI_BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 2;
    private static final int UI_APPEARANCE_LIGHT_STATUS_BARS = 8;
    private static final int UI_APPEARANCE_LIGHT_NAVIGATION_BARS = 16;

    /** Hide status/navigation bars on API 30+ without forcing a WindowManager relayout. */
    private void hideBarsModern(Window w, boolean hideStatus, boolean hideNav) {
        try {
            Object ctl = Window.class.getMethod("getInsetsController").invoke(w);
            if (ctl == null) return;
            Class<?> cc = ctl.getClass();
            if (hideStatus) {
                cc.getMethod("hide", int.class).invoke(ctl, Integer.valueOf(windowInsetsType("statusBars")));
            }
            if (hideNav) {
                cc.getMethod("hide", int.class).invoke(ctl, Integer.valueOf(windowInsetsType("navigationBars")));
            }
        } catch (Throwable ignored) {
        }
    }

    private void setDecorFitsSystemWindowsCompat(Window w, boolean fits) {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            Window.class.getMethod("setDecorFitsSystemWindows", boolean.class)
                    .invoke(w, Boolean.valueOf(fits));
        } catch (Throwable ignored) {
        }
    }

    private void setBarColorsTransparent(Window w) {
        if (Build.VERSION.SDK_INT < 21) return;
        try {
            w.getClass().getMethod("setStatusBarColor", int.class)
                    .invoke(w, Integer.valueOf(Color.TRANSPARENT));
        } catch (Throwable ignored) {
        }
        try {
            w.getClass().getMethod("setNavigationBarColor", int.class)
                    .invoke(w, Integer.valueOf(Color.TRANSPARENT));
        } catch (Throwable ignored) {
        }
    }

    private void disableContrastEnforcement(Window w) {
        try {
            w.getClass().getMethod("setStatusBarContrastEnforced", boolean.class)
                    .invoke(w, Boolean.FALSE);
        } catch (Throwable ignored) {
        }
        try {
            w.getClass().getMethod("setNavigationBarContrastEnforced", boolean.class)
                    .invoke(w, Boolean.FALSE);
        } catch (Throwable ignored) {
        }
    }

    private static int windowInsetsType(String method) {
        try {
            Class<?> cls = Class.forName("android.view.WindowInsets$Type");
            Object v = cls.getMethod(method).invoke(null);
            return v instanceof Integer ? ((Integer) v).intValue() : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private void applyCutoutFitInsets(Window w, boolean hideStatus, boolean hideNav) {
        try {
            WindowManager.LayoutParams lp = w.getAttributes();
            if (lp == null) return;
            boolean changed = false;
            Field cutout = WindowManager.LayoutParams.class.getField("layoutInDisplayCutoutMode");
            if (cutout.getInt(lp) != 1) {
                cutout.setInt(lp, 1);
                changed = true;
            }
            if (Build.VERSION.SDK_INT >= 30) {
                Field fit = WindowManager.LayoutParams.class.getField("fitInsetsTypes");
                int types = fit.getInt(lp);
                int statusType = windowInsetsType("statusBars");
                int navType = windowInsetsType("navigationBars");
                int next = types;
                if (hideStatus) next &= ~statusType; else next |= statusType;
                if (hideNav) next &= ~navType; else next |= navType;
                if (next != types) {
                    fit.setInt(lp, next);
                    changed = true;
                }
            }
            if (changed) w.setAttributes(lp);
        } catch (Throwable ignored) {
        }
    }

    /** API 30+ WindowInsetsController path; showStatus/showNav are the requested visible states. */
    private boolean applyInsetsController(Window w, boolean showStatus, boolean showNav, boolean lightBars) {
        try {
            Object ctl = Window.class.getMethod("getInsetsController").invoke(w);
            if (ctl == null) return false;
            Class<?> cc = ctl.getClass();
            cc.getMethod("setSystemBarsBehavior", int.class)
                    .invoke(ctl, Integer.valueOf(UI_BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE));
            int mask = UI_APPEARANCE_LIGHT_STATUS_BARS | UI_APPEARANCE_LIGHT_NAVIGATION_BARS;
            int appearance = lightBars ? mask : 0;
            cc.getMethod("setSystemBarsAppearance", int.class, int.class)
                    .invoke(ctl, Integer.valueOf(appearance), Integer.valueOf(mask));
            int status = windowInsetsType("statusBars");
            int nav = windowInsetsType("navigationBars");
            if (showStatus) cc.getMethod("show", int.class).invoke(ctl, Integer.valueOf(status));
            else cc.getMethod("hide", int.class).invoke(ctl, Integer.valueOf(status));
            if (showNav) cc.getMethod("show", int.class).invoke(ctl, Integer.valueOf(nav));
            else cc.getMethod("hide", int.class).invoke(ctl, Integer.valueOf(nav));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void applyLegacyBars(Window w, boolean hideStatus, boolean hideNav, boolean lightBars) {
        Compat.applyLegacySystemBars(w, hideStatus, hideNav, lightBars);
    }

    private void requestApplyInsetsCompat(View v) {
        if (v == null || Build.VERSION.SDK_INT < 20) return;
        try {
            v.getClass().getMethod("requestApplyInsets").invoke(v);
        } catch (Throwable ignored) {
        }
    }

    public void applyBarsTo(Window w, boolean force) {
        if (w == null) return;
        boolean hideStatus = p.getBoolean("status", true);
        boolean hideNav = p.getBoolean("nav", true);
        boolean lightBars = ColorMath.calculateLuminance(getInk()) < .4;
        int sig = (hideStatus ? 1 : 0) | (hideNav ? 2 : 0) | (lightBars ? 4 : 0);
        boolean isMain = w == getWindow();
        if (isMain && !force && lastWindowBarSig == sig && Build.VERSION.SDK_INT >= 30) {
            // Ensure bars stay hidden/shown only if insets genuinely drifted, without forcing WindowManager relayout.
            hideBarsModern(w, hideStatus, hideNav);
            return;
        }
        setDecorFitsSystemWindowsCompat(w, false);
        setBarColorsTransparent(w);
        if (Build.VERSION.SDK_INT >= 29) disableContrastEnforcement(w);
        if (Build.VERSION.SDK_INT >= 28) applyCutoutFitInsets(w, hideStatus, hideNav);
        if (Build.VERSION.SDK_INT >= 30) {
            if (!applyInsetsController(w, !hideStatus, !hideNav, lightBars)) {
                applyLegacyBars(w, hideStatus, hideNav, lightBars);
            }
        } else {
            applyLegacyBars(w, hideStatus, hideNav, lightBars);
        }
        if (isMain) lastWindowBarSig = sig;
    }

    /** Hide system bars on a floating dialog window without altering its dialog frame or layout. */
    private void applyDialogBars(Window w) {
        boolean hideStatus = p.getBoolean("status", true);
        boolean hideNav = p.getBoolean("nav", true);
        if (!hideStatus && !hideNav) return;
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Object ctl = Window.class.getMethod("getInsetsController").invoke(w);
                if (ctl != null) {
                    Class<?> cc = ctl.getClass();
                    cc.getMethod("setSystemBarsBehavior", int.class)
                            .invoke(ctl, Integer.valueOf(UI_BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE));
                    if (hideStatus) {
                        cc.getMethod("hide", int.class).invoke(ctl, Integer.valueOf(windowInsetsType("statusBars")));
                    }
                    if (hideNav) {
                        cc.getMethod("hide", int.class).invoke(ctl, Integer.valueOf(windowInsetsType("navigationBars")));
                    }
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        Compat.applyDialogSystemBars(w, hideStatus, hideNav);
    }

    public void showDialogKeepingBars(Dialog dialog) {
        final Dialog d = dialog;
        showDialogKeepingBars(dialog, new Runnable() {
            @Override
            public void run() {
                d.show();
            }
        });
    }

    /** Show a dialog without transiently popping out hidden status or navigation bars. */
    public void showDialogKeepingBars(Dialog dialog, Runnable performShow) {
        Window w = dialog.getWindow();
        boolean needHide = p.getBoolean("status", true) || p.getBoolean("nav", true);
        boolean preShowAlert = (dialog instanceof AlertDialog) && !dialog.isShowing();
        if (w != null && needHide) {
            w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            if (!preShowAlert) applyDialogBars(w);
        }
        CompatDialogChrome.applyWindowFix(dialog);
        performShow.run();
        CompatDialogChrome.applyWindowFix(dialog);
        if (w != null && needHide) {
            applyDialogBars(w);
            w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
    }

    public void bars() {
        applyBarsTo(getWindow(), true);
    }

    public void font(int mode) {
        Compat.applyPrefs(p.edit().putInt("font", mode));
        if (mode == 0 && !FontManager.bundled) toast(R.string.z_missing);
        loadFont();
    }

    public void language(String tag) {
        Compat.applyPrefs(p.edit().putString("lang", tag));
        // No support-library locale manager on the legacy tier: recreate so attachBaseContext
        // wraps the base context with the new locale and resources reload in that language.
        Compat.recreateActivity(Home.this);
    }

    public void chooseBackup(boolean read) {
        Intent intent = new Intent(read ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT);
        intent.setType(read ? "*/*" : "application/json");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        if (!read) intent.putExtra(Intent.EXTRA_TITLE, "35Garaho.json");
        try {
            startActivityForResult(intent, read ? REQUEST_BACKUP_EXPORT : REQUEST_BACKUP_IMPORT);
        } catch (Throwable t) {
            toast(R.string.z_unavailable);
        }
    }

    private void backupResult(final Uri uri, final boolean read) {
        AsyncPool.Task task = AsyncPool.ioToMain(new AsyncPool.Producer<Map<String, Object>>() {
            @Override
            public Map<String, Object> run() {
                try {
                    if (read) {
                        InputStream in = getContentResolver().openInputStream(uri);
                        if (in == null) return null;
                        try {
                            return Backup.read(in);
                        } finally {
                            try {
                                in.close();
                            } catch (Throwable ignored) {
                            }
                        }
                    } else {
                        String wire = Backup.encode(p.getAll());
                        OutputStream out = getContentResolver().openOutputStream(uri, "wt");
                        if (out == null) return null;
                        try {
                            OutputStreamWriter writer = new OutputStreamWriter(out, "UTF-8");
                            writer.write(wire);
                            writer.flush();
                        } finally {
                            try {
                                out.close();
                            } catch (Throwable ignored) {
                            }
                        }
                        return new HashMap<String, Object>();
                    }
                } catch (Throwable t) {
                    return null;
                }
            }
        }, new AsyncPool.Consumer<Map<String, Object>>() {
            @Override
            public void accept(final Map<String, Object> data) {
                if (data == null) {
                    toast(R.string.z_failed);
                } else if (!read) {
                    toast(R.string.z_done);
                } else {
                    AlertDialog dlg = new AlertDialog.Builder(Home.this)
                            .setTitle(R.string.z_import)
                            .setMessage(R.string.z_confirm)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    String previous = p.getString("lang", "");
                                    try {
                                        Backup.apply(p, data);
                                    } catch (Throwable ignored) {
                                    }
                                    String tag = p.getString("lang", "");
                                    if (tag == null) tag = "";
                                    if (previous == null ? !(tag.length() == 0) : !previous.equals(tag)) {
                                        language(tag);
                                    } else {
                                        Compat.recreateActivity(Home.this);
                                    }
                                }
                            }).create();
                    CompatDialogChrome.show(dlg);
                }
            }
        });
        track(task);
    }

    /** Refresh every surface immediately after a fine-grained restore and show its detail. */
    public void afterRestore(final String previousLanguage, String message) {
        visuals.reload();
        loadFont();
        bars();
        reload();
        weather.start();
        controls.start();
        prepare();
        board.invalidateNextFrame();
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(R.string.backup_restore_success)
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String current = p.getString("lang", "");
                        if (current == null) current = "";
                        if (!current.equals(previousLanguage)) language(current);
                        else Compat.recreateActivity(Home.this);
                    }
                }).create();
        CompatDialogChrome.show(dlg);
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == REQUEST_PICK_APPWIDGET) {
            widgetPickResult(result, data);
            return;
        }
        if (code == REQUEST_BIND_APPWIDGET) {
            widgetBindResult(result, data);
            return;
        }
        if (code == REQUEST_RECONFIGURE_APPWIDGET) {
            widgetMissing.clear();
            widgetsDirty = true;
            widgetUpdated.clear();
            ensureWidgetViews();
            board.invalidate();
            return;
        }
        if (code == REQUEST_CONFIGURE_APPWIDGET) {
            int savedId = pendingConfigureWidgetIdMem != 0 ? pendingConfigureWidgetIdMem : p.getInt(KEY_PENDING_CONFIGURE_ID, 0);
            int dataId = data != null ? data.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0) : 0;
            int id = dataId != 0 ? dataId : savedId;
            savePendingConfigureId(0);
            if (result == RESULT_OK && id != 0) {
                AppWidgetProviderInfo info = null;
                try {
                    info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id);
                } catch (Throwable ignored) {
                }
                if (info != null) addWidgetTile(id, info);
                else {
                    recordWidgetError("configure result: info==null", null);
                    try {
                        host().deleteAppWidgetId(id);
                    } catch (Throwable ignored) {
                    }
                    toast(R.string.widget_host_failed);
                }
            } else if (id != 0) {
                recordWidgetError("configure canceled", null);
                try {
                    host().deleteAppWidgetId(id);
                } catch (Throwable ignored) {
                }
            }
            return;
        }
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (code == REQUEST_LOCK_WALLPAPER && uri != null) {
            final Uri lockUri = uri;
            AsyncPool.Task task = AsyncPool.ioToMain(new AsyncPool.Producer<Boolean>() {
                @Override
                public Boolean run() {
                    try {
                        BackupArchive.installLockImage(Home.this, lockUri);
                        return Boolean.TRUE;
                    } catch (Throwable t) {
                        return Boolean.FALSE;
                    }
                }
            }, new AsyncPool.Consumer<Boolean>() {
                @Override
                public void accept(Boolean ok) {
                    if (Boolean.TRUE.equals(ok)) {
                        if (lockScreen != null) lockScreen.loadWall();
                        refreshLockScreen();
                        toast(R.string.lock_screen_wall_saved);
                    } else {
                        toast(R.string.z_failed);
                    }
                }
            });
            track(task);
            return;
        }
        if (code == BackupPanel.BACKUP_EXPORT_REQUEST || code == BackupPanel.BACKUP_IMPORT_REQUEST) {
            BackupPanel.onBackupPickerResult(this, code, uri);
            return;
        }
        if ((code == REQUEST_BACKUP_EXPORT || code == REQUEST_BACKUP_IMPORT) && uri != null) {
            backupResult(uri, code == REQUEST_BACKUP_EXPORT);
        }
        if (code >= 600 && code <= 699) visuals.result(code, uri);
        if (code == REQUEST_FONT_INSTALL && uri != null) {
            final Uri fontUri = uri;
            AsyncPool.Task task = AsyncPool.ioToMain(new AsyncPool.Producer<Boolean>() {
                @Override
                public Boolean run() {
                    try {
                        FontManager.install(Home.this, fontUri);
                        return Boolean.TRUE;
                    } catch (Throwable t) {
                        return Boolean.FALSE;
                    }
                }
            }, new AsyncPool.Consumer<Boolean>() {
                @Override
                public void accept(Boolean ok) {
                    if (Boolean.TRUE.equals(ok)) font(2);
                    else toast(R.string.z_failed);
                }
            });
            track(task);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        // Activity.onRequestPermissionsResult is API 23; do not invoke-super it here (the
        // framework never calls this override below API 23, and the super method is absent).
        if (code == 502) widgets.onPermissionResult();
        else if (code == 503) weather.onPermissionResult();
        PermissionsPanel.refreshVisible();
    }

    @Override
    protected void onStart() {
        super.onStart();
        widgets.start();
        weather.start();
        controls.start();
        startWidgetListening();
        widgetMissing.clear();
        widgetsDirty = true;
        widgetUpdated.clear();
        widgetRefreshDue = true;
        if (board != null) ensureWidgetViews();
    }

    @Override
    protected void onStop() {
        if (board != null) board.removeCallbacks(refreshHostedWidgets);
        clearDrawerDim();
        motion.stop();
        widgets.stop();
        weather.stop();
        controls.stop();
        stopWidgetListening();
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        PermissionsPanel.refreshVisible();
        if (p.getBoolean("lockscreen.enabled", false) && lockArmed) {
            lockArmed = false;
            showLockScreen();
        }
        if (lockScreen != null) lockScreen.armWakeGuard();
        if (garaho != null) garaho.onResume();
        if (homeResetPending) {
            if (canFastHomeReturn()) homeResetPending = false;
            else if (isDrawerOpen()) dismissDrawerForReturn();
        }
        if (board != null) {
            ensureDesktopVisible();
            prepare();
        }
        motion.resume(lockScreen != null, homeResetPending, new Motion.ReturnCallback() {
            @Override
            public void onComplete(boolean keepPage) {
                if (homeResetPending) resetToStart(keepPage);
                ensureDesktopVisible();
                if (pendingBarsRefresh) {
                    pendingBarsRefresh = false;
                    if (lockScreen != null) applyLockBars();
                    else bars();
                }
                if (widgetRefreshDue && board != null) {
                    board.removeCallbacks(refreshHostedWidgets);
                    Compat.postOnAnimation(board, refreshHostedWidgets);
                }
            }
        });
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (garaho != null) garaho.onUserActivity();
        if (board != null && motion != null && motion.isTransitioning()) return true;
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (garaho != null && garaho.dispatchKeyEvent(event, lockScreen)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onPause() {
        if (garaho != null) garaho.onPause();
        motion.pause();
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) return;
        if (board != null) motion.onWindowReady();
        // Never mutate WindowManager insets/status-bar flags mid-Close animation (which causes
        // Android to flash a transient status-bar shadow strip); defer until transition settles.
        if (lockScreen != null) applyLockBars();
        else if (board != null && motion.isReturning()) pendingBarsRefresh = true;
        else applyBarsTo(getWindow(), false);
    }

    private boolean isHomeIntent(Intent intent) {
        return intent != null && Intent.ACTION_MAIN.equals(intent.getAction())
                && intent.hasCategory(Intent.CATEGORY_HOME);
    }

    /** Apply the persisted screen-orientation policy; absent key defaults to portrait. */
    public void applyScreenOrientation() {
        try {
            setRequestedOrientation(OrientationPolicy.requestedOrientation(OrientationPolicy.read(p)));
        } catch (Throwable ignored) {
        }
    }

    /**
     * True when a HOME intent arrives while the launcher is already the settled root.
     * Skipping redundant panel closes, scroll resets, visual re-preparation, and board
     * invalidation avoids a visible wallpaper/tile flash on no-op HOME returns.
     */
    private boolean canFastHomeReturn() {
        boolean drawerOpen = isDrawerOpen() || (garaho != null && garaho.isGarahoDrawerOpen());
        boolean live = garaho != null && garaho.isLivePreviewActive();
        return hiddenSettingsDialog == null && HomeReturnPolicy.canSkipReset(
            lockScreen != null,
            drawerOpen,
            Panel.isAnyOpen(),
            board != null && (board.isSelectionState() || board.isEditing()),
            board != null && board.isAtHomeOrigin(),
            motion != null && motion.hasReturn(),
            motion != null && motion.isTransitioning(),
            live
        );
    }

    /** HOME while already on the launcher: close transient surfaces and optionally return to start page. */
    private void resetToStart(boolean keepPage) {
        if (board == null) return;
        homeResetPending = false;
        Panel.closeAll();
        motion.closeSettings();
        if (hiddenSettingsDialog != null) {
            hiddenSettingsDialog.dismiss();
            hiddenSettingsDialog = null;
        }
        // Let the drawer slide away with its normal closing animation while the desk
        // glides back to the first page underneath, instead of teleporting both.
        if (openDrawer != null && openDrawer.getParent() != null) openDrawer.dismiss();
        board.finishEdit();
        if (!keepPage) board.first();
        ensureDesktopVisible();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        motion.cancelOpening();
        finishSpacePicker();
        if (isHomeIntent(intent)) {
            if (canFastHomeReturn()) {
                if (garaho != null) {
                    garaho.onBarrier();
                    garaho.syncSoftkeys();
                }
                homeResetPending = false;
                return;
            }
            if (garaho != null) {
                garaho.onBarrier();
                garaho.closeGarahoDrawer();
                if (board != null) board.exitSelectionState();
                garaho.syncSoftkeys();
            }
            homeResetPending = true;
            if (!motion.hasReturn()) resetToStart(false);
        } else if (hasWindowFocus()) {
            if (openDrawer != null) openDrawer.dismiss();
            board.finishEdit();
            ensureDesktopVisible();
        }
    }

    /** Called when the global animation master switch is flipped. */
    public void allOffChanged() {
        if (p.getBoolean(Fx.ALL_OFF, false)) {
            Fx.cancelAll(root);
            board.stopMotionAnimations();
            motion.stopAllAnimations();
        }
        board.invalidate();
        if (openDrawer != null) openDrawer.redraw();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(KEY_LOCK_SHOWING, lockScreen != null);
        outState.putInt(KEY_PENDING_WIDGET_ID, pendingWidgetIdMem);
        outState.putInt(KEY_PENDING_BIND_ID, pendingBindWidgetIdMem);
        if (pendingBindProviderMem != null) {
            outState.putString(KEY_PENDING_BIND_PROVIDER, pendingBindProviderMem.flattenToString());
        }
        outState.putInt(KEY_PENDING_CONFIGURE_ID, pendingConfigureWidgetIdMem);
    }

    /** API 14+ trim callback. API<=4 never invokes it and must not reference the super method. */
    public void onTrimMemory(int level) {
        if (level >= 10) visuals.trim();
    }

    /** API<14 path: ComponentCallbacks registration does not exist, so mirror it here. */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (visuals != null) visuals.onConfigurationChangedCompat();
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        if (visuals != null) visuals.onLowMemoryCompat();
    }

    @Override
    protected void onDestroy() {
        widgetLayer.removeCallbacks(ensureWidgetsRunnable);
        stopWidgetListening();
        try {
            unregisterReceiver(lockReceiver);
        } catch (Throwable ignored) {
        }
        unregisterPackageReceiver();
        lockScreen = null;
        finishSpacePicker();
        motion.destroy();
        widgets.destroy();
        weather.destroy();
        controls.destroy();
        visuals.destroy();
        cancelTasks();
        destroyedFlag = true;
        super.onDestroy();
    }

    /**
     * Back handling replaces the support-library back-dispatcher callback the original
     * activity registered in onCreate: lock / opening motion swallow Back, a space picker closes,
     * the drawer dismisses, otherwise editing ends or the board jumps to its first page.
     */
    /**
     * Back is handled through onKeyDown (API 1) so it works on API<=4, where
     * Activity.onBackPressed (API 5) does not exist and would fall through to finish().
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            handleBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void handleBack() {
        if (lockScreen != null || motion.cancelOpening()) return;
        if (spacePicker != null) {
            finishSpacePicker();
            return;
        }
        Drawer drawer = openDrawer;
        if (drawer != null) drawer.dismiss();
        else if (!board.finishEdit()) board.first();
    }

    // ------------------------------------------------------------------- helpers
    private Span findSpan(String id) {
        for (int i = 0; i < model.layout.spans.size(); i++) {
            Span s = model.layout.spans.get(i);
            if (s.tile.id.equals(id)) return s;
        }
        return null;
    }

    private Tile findTile(String id) {
        for (int i = 0; i < model.tiles.size(); i++) {
            Tile t = model.tiles.get(i);
            if (t.id.equals(id)) return t;
        }
        return null;
    }

    /** Original substringAfter(delimiter) semantics: returns the whole string when absent. */
    private static String substringAfter(String s, char delimiter) {
        if (s == null) return "";
        int idx = s.indexOf(delimiter);
        return idx < 0 ? s : s.substring(idx + 1);
    }

    private static Integer parseIntOrNull(String s) {
        if (s == null) return null;
        try {
            return Integer.valueOf(Integer.parseInt(s));
        } catch (Throwable t) {
            return null;
        }
    }

    private boolean isDestroyedCompat() {
        if (Build.VERSION.SDK_INT >= 17) {
            try {
                Object r = Activity.class.getMethod("isDestroyed").invoke(this);
                if (r instanceof Boolean) return ((Boolean) r).booleanValue();
            } catch (Throwable ignored) {
            }
        }
        return destroyedFlag;
    }

    /** View.setImportantForAccessibility is API 16; reflect so the class stays API 14 clean. */
    private void setImportantForAccessibilityCompat(View v, int mode) {
        if (v == null || Build.VERSION.SDK_INT < 16) return;
        try {
            View.class.getMethod("setImportantForAccessibility", int.class)
                    .invoke(v, Integer.valueOf(mode));
        } catch (Throwable ignored) {
        }
    }

    private void track(AsyncPool.Task task) {
        if (task != null) tasks.add(task);
    }

    private void cancelTasks() {
        for (int i = 0; i < tasks.size(); i++) {
            AsyncPool.Task t = tasks.get(i);
            if (t != null) t.cancel();
        }
        tasks.clear();
        if (scan != null) {
            scan.cancel();
            scan = null;
        }
    }
}
