package zes.grh.widget.weather;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.os.Build;
import android.text.format.DateFormat;
import zes.grh.R;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.Compat;
import zes.grh.widget.WidgetLayoutMode;
import zes.grh.widget.WidgetSize;
import zes.grh.widget.WidgetSizes;
import zes.grh.widget.weather.WeatherModels.Place;
import zes.grh.widget.weather.WeatherModels.Query;
import zes.grh.widget.weather.WeatherModels.Report;
import zes.grh.widget.weather.WeatherModels.Source;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The weather tile has no background service. Only a visible launcher schedules refreshes. */
public final class Weather {

    public interface EditorListener {
        void onDismiss();
        void onClear();
        void onSave(Query query, int minutes, Report preview, Map<WidgetSize, WidgetLayoutMode> chosen);
    }

    public static final int[] intervals = new int[]{30, 60, 120, 240, 360};
    public static final List<String> names = Collections.unmodifiableList(
        Arrays.asList("temp", "condition", "high", "low", "humidity")
    );

    /** Preferences that can change which size the weather tile currently occupies. */
    private static final Set<String> WEATHER_SIZE_PREFS;
    static {
        HashSet<String> set = new HashSet<String>(
            Arrays.asList("tiles", "tilesAll", "cols", "rows", "paged", "board.infinite", "all")
        );
        set.addAll(WeatherLayout.allKeys());
        WEATHER_SIZE_PREFS = Collections.unmodifiableSet(set);
    }

    public static String privateString(SharedPreferences data, String key) {
        return privateString(data, key, "");
    }

    public static String privateString(SharedPreferences data, String key, String fallback) {
        String v = data.getString(key, fallback);
        return v != null ? v : fallback;
    }

    private static final class FetchOutcome {
        final Report report;
        final boolean ok;
        final int notice;

        FetchOutcome(Report report, boolean ok) {
            this(report, ok, 0);
        }

        FetchOutcome(Report report, boolean ok, int notice) {
            this.report = report;
            this.ok = ok;
            this.notice = notice;
        }
    }

    public final Activity activity;
    public final SharedPreferences prefs;
    public final Runnable invalidate;

    private final SharedPreferences privateData;
    private final SharedPreferences cache;
    private final WeatherClient client;
    private final WeatherRenderer renderer;

    private AsyncPool.Task fetchTask = null;
    private Runnable scheduledStep = null;
    private int refreshGen = 0;
    private WeatherEditor panel = null;
    private boolean running = false;
    private boolean destroyed = false;
    private long failedAt = 0L;
    private boolean watchingSize = false;
    private volatile boolean lastFailureTls = false;

    // The layout preset is stored per tile size, so resizing the tile (or restoring a
    // backup) must pick the preset that belongs to the new span without restarts.
    private final SharedPreferences.OnSharedPreferenceChangeListener sizeListener =
        new SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override
            public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                if (key == null || WEATHER_SIZE_PREFS.contains(key)) {
                    syncLayout();
                    notifyInvalidate();
                }
            }
        };

    public Weather(Activity activity, SharedPreferences prefs, Runnable invalidate) {
        this.activity = activity;
        this.prefs = prefs;
        this.invalidate = invalidate;
        this.privateData = activity.getSharedPreferences("weather_private", Context.MODE_PRIVATE);
        this.cache = activity.getSharedPreferences("weather_cache", Context.MODE_PRIVATE);
        this.client = new WeatherClient(cache);
        this.renderer = new WeatherRenderer(activity);
    }

    private void notifyInvalidate() {
        if (invalidate != null) invalidate.run();
    }

    private static boolean isActivityDead(Activity a) {
        return Compat.isActivityGone(a);
    }

    private static double parseDoubleOrZero(String raw) {
        if (raw == null || (raw.trim().length() == 0)) return 0.0;
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    @SuppressWarnings("deprecation")
    private Query readQuery() {
        Source provider = Source.fromStored(prefs.getInt("weather.source", 0));
        // A JMA area code belongs to the JMA source only. Ignoring a stale code on a
        // non-JMA provider prevents an old JMA selection from blocking a foreign city.
        String region = provider == Source.JMA ? privateString(privateData, "region") : "";
        Place place = new Place(
            privateString(privateData, "name"),
            parseDoubleOrZero(privateString(privateData, "lat")),
            parseDoubleOrZero(privateString(privateData, "lon")),
            privateString(privateData, "zone"),
            privateString(privateData, "name"),
            privateString(privateData, "country")
        );
        Locale loc = activity.getResources().getConfiguration().locale;
        String lang = loc != null ? loc.getLanguage() : "en";
        String queryLang = ("ja".equals(lang) || "zh".equals(lang) || "ko".equals(lang)) ? lang : "en";
        List<String> paths = new ArrayList<String>(names.size());
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i);
            paths.add(privateString(privateData, "field." + n, "$." + n));
        }
        return new Query(
            provider,
            place,
            region,
            queryLang,
            privateString(privateData, "key." + provider.name()),
            privateString(privateData, "host"),
            privateString(privateData, "contact"),
            privateString(privateData, "url"),
            privateString(privateData, "headers"),
            paths
        );
    }

    private int interval() {
        int val = prefs.getInt("weather.interval", 60);
        for (int i = 0; i < intervals.length; i++) {
            if (intervals[i] == val) return val;
        }
        return 60;
    }

    private boolean configured(Query query) {
        return query.source.name().equals(privateData.getString("active", null));
    }

    public boolean isConfigured() {
        return configured(readQuery());
    }

    /** Concise localized summary of the active weather location and API source. */
    public String statusSummary() {
        Query query = readQuery();
        if (!configured(query)) return activity.getString(R.string.wx_unconfigured_prompt);
        String[] sources = activity.getResources().getStringArray(R.array.wx_sources);
        int idx = query.source.ordinal();
        String sourceLabel = (idx >= 0 && idx < sources.length) ? sources[idx] : query.source.name();
        String placeLabel;
        if (query.source == Source.JMA && query.jmaCode != null && query.jmaCode.trim().length() > 0) {
            String jma = JmaAreas.label(query.jmaCode, query.language);
            placeLabel = (jma != null && jma.trim().length() > 0) ? jma : query.place.name;
        } else if (query.place.name != null && query.place.name.trim().length() > 0) {
            placeLabel = query.place.name;
        } else if (query.source == Source.CUSTOM && query.url != null && query.url.trim().length() > 0) {
            String host = query.url;
            if (host.startsWith("https://")) host = host.substring(8);
            else if (host.startsWith("http://")) host = host.substring(7);
            int slash = host.indexOf('/');
            placeLabel = slash >= 0 ? host.substring(0, slash) : host;
        } else {
            placeLabel = activity.getString(R.string.wx_here);
        }
        return (placeLabel != null && placeLabel.trim().length() > 0)
            ? placeLabel + " \u00b7 " + sourceLabel : sourceLabel;
    }

    /** Trigger an immediate weather fetch when configured, or open setup if unconfigured. */
    public void refreshNow() {
        Query query = readQuery();
        if (!configured(query)) {
            settings();
            return;
        }
        failedAt = 0L;
        Compat.applyPrefs(cache.edit().putLong("timestamp", 0L));
        refresh();
    }

    private Report cached() {
        try {
            Query q = readQuery();
            if (!configured(q)) return null;
            // Never hand a cached non-JMA report to a Japanese location.
            if (JmaCompliance.requiresJma(q)) return null;
            return Report.decode(privateString(cache, "report"));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Latest cached report for the active configuration, or null when none is stored (main thread). */
    public Report currentReport() {
        return cached();
    }

    /** True when the last failed refresh was a TLS trust/handshake failure. */
    public boolean lastRefreshTlsFailure() {
        return lastFailureTls;
    }

    /** True when the saved location is Japanese but the saved forecast source is not JMA. */
    public boolean isJmaComplianceBlocked() {
        Query q = readQuery();
        return configured(q) && JmaCompliance.requiresJma(q);
    }

    /**
     * One-step compliant switch: keep the saved coordinates, pick the nearest official
     * JMA forecast office, replace the forecast source and refresh. Returns false when
     * the location is not Japanese, is not blocked, or no office can be resolved.
     */
    public boolean switchToJmaAndRefresh() {
        Query q = readQuery();
        if (!JmaCompliance.requiresJma(q)) return false;
        JmaAreas.Area area = JmaCompliance.nearestArea(q.place);
        if (area == null) return false;
        String officeName = "en".equals(q.language) ? area.enName : area.name;
        cancelPeriodic();
        Compat.applyPrefs(cache.edit().clear());
        Compat.applyPrefs(privateData.edit()
            .putString("active", Source.JMA.name())
            .putString("region", area.code)
            .putString("name", officeName)
            .putString("country", "JP"));
        Compat.applyPrefs(prefs.edit().putInt("weather.source", Source.JMA.code));
        failedAt = 0L;
        refresh();
        return true;
    }

    /** Pick the preset remembered for the size the weather tile occupies right now. */
    private void syncLayout() {
        WidgetSize size = WidgetSizes.current(prefs, "weather");
        renderer.layout = WeatherLayout.mode(prefs, size);
    }

    private void accept(Report report) {
        Compat.applyPrefs(
            cache.edit()
                .putString("report", report.encode())
                .putLong("timestamp", System.currentTimeMillis())
        );
        failedAt = 0L;
        lastFailureTls = false;
        renderer.update(report, 0);
        notifyInvalidate();
    }

    private void cancelPeriodic() {
        refreshGen++;
        if (scheduledStep != null) {
            AsyncPool.removeMain(scheduledStep);
            scheduledStep = null;
        }
        if (fetchTask != null) {
            fetchTask.cancel();
            fetchTask = null;
        }
    }

    private void scheduleNext(final Query query, final int gen) {
        if (!running || destroyed || gen != refreshGen) return;
        long now = System.currentTimeMillis();
        long elapsed = now - cache.getLong("timestamp", 0L);
        long frequency = interval() * 60000L;
        long backoff = now - failedAt;
        if (backoff >= 0L && backoff < 300000L) {
            postStep(query, gen, 300000L - backoff);
            return;
        }
        if (elapsed >= 0L && elapsed < frequency && cached() != null) {
            postStep(query, gen, frequency - elapsed);
            return;
        }
        fetchTask = AsyncPool.ioToMain(
            new AsyncPool.Producer<FetchOutcome>() {
                @Override
                public FetchOutcome run() {
                    try {
                        Report r = client.fetch(query);
                        return new FetchOutcome(r, true);
                    } catch (Throwable t) {
                        return new FetchOutcome(null, false,
                            WeatherClient.isTlsFailure(t) ? R.string.dsh_wx_tls_failure : 0);
                    }
                }
            },
            new AsyncPool.Consumer<FetchOutcome>() {
                @Override
                public void accept(FetchOutcome outcome) {
                    if (gen != refreshGen || !running || destroyed) return;
                    fetchTask = null;
                    if (outcome != null && outcome.ok && outcome.report != null) {
                        Weather.this.accept(outcome.report);
                    } else {
                        failedAt = System.currentTimeMillis();
                        lastFailureTls = outcome != null && outcome.notice == R.string.dsh_wx_tls_failure;
                        int notice = outcome != null && outcome.notice != 0
                            ? outcome.notice : R.string.wx_retry;
                        renderer.update(cached(), notice);
                        notifyInvalidate();
                    }
                    scheduleNext(query, gen);
                }
            }
        );
    }

    private void postStep(final Query query, final int gen, long delayMs) {
        if (scheduledStep != null) {
            AsyncPool.removeMain(scheduledStep);
        }
        scheduledStep = new Runnable() {
            @Override
            public void run() {
                scheduledStep = null;
                scheduleNext(query, gen);
            }
        };
        AsyncPool.postMainDelayed(scheduledStep, Math.max(1000L, delayMs));
    }

    private void refresh() {
        cancelPeriodic();
        syncLayout();
        Query query = readQuery();
        if (!configured(query)) {
            renderer.update(null, R.string.wx_tap);
            notifyInvalidate();
            return;
        }
        if (JmaCompliance.requiresJma(query)) {
            // Japan must use official JMA data only: refuse the configured foreign source
            // rather than fetching, falling back or blending. The detail page and editor
            // offer a one-step switch to JMA.
            cancelPeriodic();
            renderer.update(null, R.string.dsh_wx_jma_blocked_tile);
            notifyInvalidate();
            return;
        }
        Report old = cached();
        renderer.update(old, old != null ? 0 : R.string.wx_now);
        notifyInvalidate();
        if (!running || destroyed) return;
        scheduleNext(query, refreshGen);
    }

    public void start() {
        if (destroyed) return;
        running = true;
        if (!watchingSize) {
            prefs.registerOnSharedPreferenceChangeListener(sizeListener);
            watchingSize = true;
        }
        refresh();
    }

    public void stop() {
        running = false;
        cancelPeriodic();
        if (panel != null) panel.stopLocation();
        if (watchingSize) {
            prefs.unregisterOnSharedPreferenceChangeListener(sizeListener);
            watchingSize = false;
        }
    }

    public void destroy() {
        destroyed = true;
        stop();
        if (panel != null) {
            panel.close();
            panel = null;
        }
    }

    public void settings() {
        settings(null);
    }

    public void settings(final Runnable onClosed) {
        if (isActivityDead(activity) || panel != null) return;
        long time = cache.getLong("timestamp", 0L);
        String last = "";
        if (time > 0L) {
            Date stamp = new Date(time);
            last = DateFormat.getMediumDateFormat(activity).format(stamp)
                + " " + DateFormat.getTimeFormat(activity).format(stamp);
        }
        WidgetSize currentSize = WidgetSizes.current(prefs, "weather");
        Map<WidgetSize, WidgetLayoutMode> layouts = new EnumMap<WidgetSize, WidgetLayoutMode>(WidgetSize.class);
        WidgetSize[] allSizes = WidgetSize.values();
        for (int i = 0; i < allSizes.length; i++) {
            WidgetSize s = allSizes[i];
            layouts.put(s, WeatherLayout.mode(prefs, s));
        }
        panel = new WeatherEditor(
            activity, prefs, privateData, client, readQuery(), interval(), last,
            currentSize, layouts, cached(),
            new EditorListener() {
                @Override
                public void onDismiss() {
                    panel = null;
                    if (onClosed != null) onClosed.run();
                }

                @Override
                public void onClear() {
                    cancelPeriodic();
                    Compat.applyPrefs(privateData.edit().clear());
                    Compat.applyPrefs(cache.edit().clear());
                    Compat.applyPrefs(
                        WeatherLayout.reset(prefs.edit().remove("weather.source").remove("weather.interval"))
                    );
                    refresh();
                    if (onClosed != null) onClosed.run();
                }

                @Override
                public void onSave(Query query, int minutes, Report preview,
                                   Map<WidgetSize, WidgetLayoutMode> chosen) {
                    cancelPeriodic();
                    if (!query.equals(readQuery())) {
                        Compat.applyPrefs(cache.edit().clear());
                    }
                    SharedPreferences.Editor data = privateData.edit()
                        .putString("active", query.source.name())
                        .putString("name", query.place.name)
                        .putString("lat", Double.toString(query.place.lat))
                        .putString("lon", Double.toString(query.place.lon))
                        .putString("zone", query.place.zone)
                        .putString("country", query.place.country)
                        .putString("region", query.source == Source.JMA ? query.jmaCode : "")
                        .putString("host", query.host)
                        .putString("contact", query.contact)
                        .putString("url", query.url)
                        .putString("headers", query.headers)
                        .putString("key." + query.source.name(), query.key);
                    for (int i = 0; i < names.size() && i < query.paths.size(); i++) {
                        data.putString("field." + names.get(i), query.paths.get(i));
                    }
                    Compat.applyPrefs(data);
                    SharedPreferences.Editor editor = prefs.edit()
                        .putInt("weather.source", query.source.code)
                        .putInt("weather.interval", minutes);
                    WeatherLayout.remember(editor, chosen);
                    Compat.applyPrefs(editor);
                    failedAt = 0L;
                    if (preview != null) accept(preview);
                    refresh();
                    if (onClosed != null) onClosed.run();
                }
            }
        );
        panel.show();
    }

    public void onPermissionResult() {
        if (panel != null) panel.onPermissionResult();
    }

    public void draw(Canvas c, float w, float h, int ink, int accent, Typeface font) {
        draw(c, w, h, ink, accent, font, w < h * 1.5f);
    }

    /** Explicit size for grids with independent cell width and height. */
    public void draw(Canvas c, float w, float h, int ink, int accent, Typeface font, boolean expanded) {
        renderer.draw(c, w, h, ink, accent, font, expanded);
    }
}
