package zes.grh.ui.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import zes.grh.BuildConfig;
import zes.grh.compat.Compat;
import zes.grh.compat.LitePair;
import zes.grh.core.anim.MotionSpec;
import zes.grh.core.anim.SettingsRepository;
import zes.grh.core.icon.IconStore;

/**
 * Streaming, selective {@code .vhlbackup} archive. JSON stays small; wallpapers, custom
 * icons and the optional imported font are copied as binary entries. Nothing is
 * base64 encoded, and no entry is expanded without a hard size limit.
 */
public final class BackupArchive {
    public static final String EXTENSION = ".vhlbackup";
    private static final String FORMAT = "zes.grh.backup";
    private static final int VERSION = 2;
    private static final int JSON_LIMIT = 8 * 1024 * 1024;
    private static final int MANIFEST_LIMIT = 1024 * 1024;
    private static final long TOTAL_LIMIT = 128L * 1024 * 1024;
    private static final long IMAGE_LIMIT = 48L * 1024 * 1024;
    private static final long FONT_LIMIT = 32L * 1024 * 1024;
    private static final long ICON_LIMIT = 8L * 1024 * 1024;
    private static final int ENTRY_LIMIT = 512;
    private static final Pattern iconName = Pattern.compile("[0-9a-f]{64}\\.png");

    public static final class ExportResult {
        public final List<String> leafIds;
        public final List<String> modules;
        public final int fields;
        public final int files;
        public final boolean systemSkipped;

        public ExportResult(List<String> leafIds, List<String> modules, int fields, int files,
                            boolean systemSkipped) {
            this.leafIds = leafIds;
            this.modules = modules;
            this.fields = fields;
            this.files = files;
            this.systemSkipped = systemSkipped;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ExportResult)) return false;
            ExportResult other = (ExportResult) o;
            return fields == other.fields && files == other.files
                && systemSkipped == other.systemSkipped
                && (leafIds == null ? other.leafIds == null : leafIds.equals(other.leafIds))
                && (modules == null ? other.modules == null : modules.equals(other.modules));
        }

        @Override
        public int hashCode() {
            int result = leafIds != null ? leafIds.hashCode() : 0;
            result = 31 * result + (modules != null ? modules.hashCode() : 0);
            result = 31 * result + fields;
            result = 31 * result + files;
            result = 31 * result + (systemSkipped ? 1 : 0);
            return result;
        }

        @Override
        public String toString() {
            return "ExportResult(leafIds=" + leafIds + ", modules=" + modules + ", fields=" + fields
                + ", files=" + files + ", systemSkipped=" + systemSkipped + ")";
        }
    }

    public static final class Preview {
        public final boolean legacy;
        public final Set<String> leaves;
        public final String exportedAt;
        public final String appVersion;
        public final List<String> modules;
        public final int fileCount;
        public final Set<String> choices;

        public Preview(boolean legacy, Set<String> leaves, String exportedAt, String appVersion,
                       List<String> modules, int fileCount, Set<String> choices) {
            this.legacy = legacy;
            this.leaves = leaves;
            this.exportedAt = exportedAt;
            this.appVersion = appVersion;
            this.modules = modules;
            this.fileCount = fileCount;
            this.choices = choices;
        }

        public Preview(boolean legacy, Set<String> leaves, String exportedAt, String appVersion,
                       List<String> modules, int fileCount) {
            this(legacy, leaves, exportedAt, appVersion, modules, fileCount, leaves);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Preview)) return false;
            Preview other = (Preview) o;
            return legacy == other.legacy && fileCount == other.fileCount
                && (leaves == null ? other.leaves == null : leaves.equals(other.leaves))
                && (exportedAt == null ? other.exportedAt == null : exportedAt.equals(other.exportedAt))
                && (appVersion == null ? other.appVersion == null : appVersion.equals(other.appVersion))
                && (modules == null ? other.modules == null : modules.equals(other.modules))
                && (choices == null ? other.choices == null : choices.equals(other.choices));
        }

        @Override
        public int hashCode() {
            int result = legacy ? 1 : 0;
            result = 31 * result + (leaves != null ? leaves.hashCode() : 0);
            result = 31 * result + (exportedAt != null ? exportedAt.hashCode() : 0);
            result = 31 * result + (appVersion != null ? appVersion.hashCode() : 0);
            result = 31 * result + (modules != null ? modules.hashCode() : 0);
            result = 31 * result + fileCount;
            result = 31 * result + (choices != null ? choices.hashCode() : 0);
            return result;
        }

        @Override
        public String toString() {
            return "Preview(legacy=" + legacy + ", leaves=" + leaves + ", exportedAt=" + exportedAt
                + ", appVersion=" + appVersion + ", modules=" + modules + ", fileCount=" + fileCount
                + ", choices=" + choices + ")";
        }
    }

    public static final class RestoreResult {
        public final boolean legacy;
        public final List<String> leaves;
        public final int fields;
        public final int files;
        public final boolean systemFailed;

        public RestoreResult(boolean legacy, List<String> leaves, int fields, int files, boolean systemFailed) {
            this.legacy = legacy;
            this.leaves = leaves;
            this.fields = fields;
            this.files = files;
            this.systemFailed = systemFailed;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof RestoreResult)) return false;
            RestoreResult other = (RestoreResult) o;
            return legacy == other.legacy && fields == other.fields && files == other.files
                && systemFailed == other.systemFailed
                && (leaves == null ? other.leaves == null : leaves.equals(other.leaves));
        }

        @Override
        public int hashCode() {
            int result = legacy ? 1 : 0;
            result = 31 * result + (leaves != null ? leaves.hashCode() : 0);
            result = 31 * result + fields;
            result = 31 * result + files;
            result = 31 * result + (systemFailed ? 1 : 0);
            return result;
        }

        @Override
        public String toString() {
            return "RestoreResult(legacy=" + legacy + ", leaves=" + leaves + ", fields=" + fields
                + ", files=" + files + ", systemFailed=" + systemFailed + ")";
        }
    }

    private static final class AssetFile {
        final BackupAsset asset;
        final String entry;
        final File file;

        AssetFile(BackupAsset asset, String entry, File file) {
            this.asset = asset;
            this.entry = entry;
            this.file = file;
        }
    }

    private static final class Staged {
        final BackupAsset asset;
        final String entry;
        final File file;

        Staged(BackupAsset asset, String entry, File file) {
            this.asset = asset;
            this.entry = entry;
            this.file = file;
        }
    }

    private static final class Scan {
        final JSONObject manifest;
        final JSONObject layout;
        final JSONObject settings;
        final Set<String> names;
        final List<Staged> staged;

        Scan(JSONObject manifest, JSONObject layout, JSONObject settings, Set<String> names,
             List<Staged> staged) {
            this.manifest = manifest;
            this.layout = layout;
            this.settings = settings;
            this.names = names;
            this.staged = staged;
        }
    }

    /**
     * Callback used by {@link #installBatch(File, List, Commit)} to commit preference stores.
     * It extends {@link Runnable} so the Kotlin {@code () -> Unit} lambda maps to a plain
     * no-argument callback; failures are unchecked like the original {@code error()} call.
     */
    public interface Commit extends Runnable {
        @Override
        void run();
    }

    /** A source file that is moved over a target path by {@link #installBatch}. */
    public static final class Replacement {
        public final File source;
        public final File target;

        public Replacement(File source, File target) {
            this.source = source;
            this.target = target;
        }
    }

    private BackupArchive() {}

    private static void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException("Failed requirement.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    private static void check(boolean condition) {
        if (!condition) throw new IllegalStateException("Check failed.");
    }

    private static String nowText() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date());
    }

    private static BackupAsset assetFor(String name) {
        if ("wallpaper/wall.png".equals(name)) return BackupAsset.WALL;
        if ("wallpaper/dynamic-wall.png".equals(name)) return BackupAsset.DYNAMIC_WALL;
        if ("wallpaper/lock-wall.png".equals(name)) return BackupAsset.LOCK_WALL;
        if ("wallpaper/system.png".equals(name)) return BackupAsset.SYSTEM_WALL;
        if ("font/font.ttf".equals(name)) return BackupAsset.FONT;
        if (name.startsWith("icons/") && iconName.matcher(name.substring("icons/".length())).matches()) {
            return BackupAsset.ICONS;
        }
        return null;
    }

    private static boolean isZip(Context context, Uri uri) throws IOException {
        InputStream input = context.getContentResolver().openInputStream(uri);
        if (input == null) throw new IllegalStateException("Cannot open backup");
        try {
            byte[] head = new byte[2];
            int read = input.read(head);
            return read == 2 && head[0] == 0x50 && head[1] == 0x4b;
        } finally {
            input.close();
        }
    }

    /** Fields and private keys actually carried by an archive. */
    private static Set<String> actualLeaves(JSONObject flat, Map<String, String> privateData,
                                            Set<String> names) {
        LinkedHashSet<String> result = new LinkedHashSet<String>();
        for (BackupLeaf leaf : BackupCatalog.leaves.values()) {
            boolean hasField = false;
            for (int i = 0; i < leaf.keys.size(); i++) {
                String key = leaf.keys.get(i);
                if (key.startsWith(BackupCatalog.WP)) {
                    if (privateData.containsKey(key.substring(BackupCatalog.WP.length()))) {
                        hasField = true;
                        break;
                    }
                } else if (flat.has(key)) {
                    hasField = true;
                    break;
                }
            }
            boolean hasFile = false;
            for (BackupAsset asset : leaf.assets) {
                for (String name : names) {
                    if (assetFor(name) == asset) {
                        hasFile = true;
                        break;
                    }
                }
                if (hasFile) break;
            }
            if (hasField || hasFile) result.add(leaf.id);
        }
        return result;
    }

    private static List<String> orderLeaves(Set<String> ids) {
        ArrayList<String> out = new ArrayList<String>();
        for (int g = 0; g < BackupCatalog.groups.size(); g++) {
            List<BackupLeaf> leaves = BackupCatalog.groups.get(g).leaves;
            for (int i = 0; i < leaves.size(); i++) {
                BackupLeaf leaf = leaves.get(i);
                if (ids.contains(leaf.id)) out.add(leaf.id);
            }
        }
        return out;
    }

    private static List<String> modulesFor(Set<String> leafIds) {
        ArrayList<String> out = new ArrayList<String>();
        for (int g = 0; g < BackupCatalog.groups.size(); g++) {
            BackupGroup group = BackupCatalog.groups.get(g);
            for (int i = 0; i < group.leaves.size(); i++) {
                if (leafIds.contains(group.leaves.get(i).id)) {
                    out.add(group.id);
                    break;
                }
            }
        }
        return out;
    }

    private static Map<String, Object> withLegacyCloseDuration(Map<String, Object> data) {
        if (!data.containsKey("motion.duration") || data.containsKey("motion.closeDuration")) return data;
        Object raw = data.get("motion.duration");
        if (!(raw instanceof Integer)) return data;
        int openMs = ((Integer) raw).intValue();
        if (openMs < 100) openMs = 100;
        if (openMs > 2000) openMs = 2000;
        LinkedHashMap<String, Object> out = new LinkedHashMap<String, Object>(data);
        out.put("motion.closeDuration", Integer.valueOf(openMs));
        return out;
    }

    private static boolean isBlank(String value) {
        if (value == null) return true;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) return false;
        }
        return true;
    }

    public static Preview inspect(Context context, Uri uri) throws Exception {
        if (!isZip(context, uri)) {
            InputStream stream = context.getContentResolver().openInputStream(uri);
            if (stream == null) throw new IllegalStateException("Cannot open backup");
            Map<String, Object> data;
            try {
                data = Backup.read(stream);
            } finally {
                stream.close();
            }
            data = withLegacyCloseDuration(data);
            Set<String> names = new LinkedHashSet<String>();
            JSONObject flat = new JSONObject();
            for (Map.Entry<String, Object> entry : data.entrySet()) {
                flat.put(entry.getKey(), Backup.jsonValue(entry.getKey(), entry.getValue()));
            }
            Set<String> leaves = actualLeaves(flat, Collections.<String, String>emptyMap(), names);
            return new Preview(true, leaves, null, null, Collections.singletonList("layout"), 0,
                BackupParts.choices(leaves, data));
        }
        Scan scan = scan(context, uri, null, Collections.<BackupAsset>emptySet());
        JSONObject flat = flatten(scan);
        Map<String, Object> decoded = Backup.decodeFields(flat, false);
        JSONObject patches = BackupParts.read(scan.settings, flat);
        Map<String, String> privateData = parsePrivate(scan.settings);
        Set<String> names = scan.names;
        LinkedHashSet<String> leafSet = new LinkedHashSet<String>(actualLeaves(flat, privateData, names));
        Iterator<String> patchIds = patches.keys();
        while (patchIds.hasNext()) leafSet.add(patchIds.next());
        Set<String> leaves = leafSet;
        int fileCount = 0;
        for (String name : names) if (assetFor(name) != null) fileCount++;
        String exportedAt = scan.manifest.optString("exportedAt");
        if (isBlank(exportedAt)) exportedAt = null;
        String appVersion = scan.manifest.optString("appVersion");
        if (isBlank(appVersion)) appVersion = null;
        List<String> modules;
        JSONArray moduleArray = scan.manifest.optJSONArray("modules");
        if (moduleArray != null) {
            modules = new ArrayList<String>();
            for (int i = 0; i < moduleArray.length(); i++) {
                modules.add(moduleArray.optString(i));
            }
        } else {
            modules = modulesFor(leaves);
        }
        return new Preview(false, leaves, exportedAt, appVersion, modules, fileCount,
            BackupParts.choices(leaves, decoded, patches));
    }

    /** Convert layout.json + settings.json groups into one validated flat desktop object. */
    private static JSONObject flatten(Scan scan) throws Exception {
        JSONObject flat = new JSONObject();
        JSONObject layout = scan.layout;
        String lFmt = layout.optString("format");
        require(("zes.grh.layout".equals(lFmt) || "zes.tab.layout".equals(lFmt)) && layout.optInt("version") == 1);
        Iterator<String> keys = layout.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if ("format".equals(k) || "version".equals(k)) continue;
            if (flat.has(k)) throw new IllegalArgumentException("Duplicate field " + k);
            flat.put(k, layout.get(k));
        }
        JSONObject groups = scan.settings.optJSONObject("groups");
        if (groups == null) groups = new JSONObject();
        Iterator<String> gkeys = groups.keys();
        while (gkeys.hasNext()) {
            JSONObject group = groups.getJSONObject(gkeys.next());
            Iterator<String> fkeys = group.keys();
            while (fkeys.hasNext()) {
                String k = fkeys.next();
                if (flat.has(k)) throw new IllegalArgumentException("Duplicate field " + k);
                flat.put(k, group.get(k));
            }
        }
        // Partial exports from this revision deliberately omit unselected fields.
        // Offer the historical default only for older motion archives; the user
        // still has to select this leaf before it can overwrite a local choice.
        String legacyIconKey = SettingsRepository.SHOW_ICON_LEGACY;
        String openKey = SettingsRepository.SHOW_ICON_OPEN;
        String closeKey = SettingsRepository.SHOW_ICON_CLOSE;
        if (!scan.settings.has("motionSchema") && hasMotionField(flat)) {
            if (!flat.has(openKey)) flat.put(openKey, true);
            if (!flat.has(closeKey)) flat.put(closeKey, true);
            if (!flat.has(legacyIconKey)) flat.put(legacyIconKey, true);
            if (!flat.has("motion.maskIconSizeDp")) flat.put("motion.maskIconSizeDp", 64);
        }
        // Older backups (motionSchema < 3) stored only a single motion.duration; inherit it into motion.closeDuration.
        if (scan.settings.optInt("motionSchema", 0) < 3 && flat.has("motion.duration")
            && !flat.has("motion.closeDuration")) {
            int duration = flat.optInt("motion.duration", MotionSpec.BASE_DURATION_MS);
            if (duration < 100) duration = 100;
            if (duration > 2000) duration = 2000;
            flat.put("motion.closeDuration", Integer.valueOf(duration));
        }
        return flat;
    }

    private static boolean hasMotionField(JSONObject flat) {
        Iterator<String> keys = flat.keys();
        while (keys.hasNext()) {
            if (keys.next().startsWith("motion.")) return true;
        }
        return false;
    }

    private static Map<String, String> parsePrivate(JSONObject settings) throws JSONException {
        JSONObject obj = settings.optJSONObject("weatherPrivate");
        if (obj == null) return Collections.emptyMap();
        LinkedHashSet<String> allowed = new LinkedHashSet<String>();
        for (BackupLeaf leaf : BackupCatalog.leaves.values()) {
            for (int i = 0; i < leaf.keys.size(); i++) {
                String key = leaf.keys.get(i);
                if (key.startsWith(BackupCatalog.WP)) {
                    allowed.add(key.substring(BackupCatalog.WP.length()));
                }
            }
        }
        LinkedHashMap<String, String> out = new LinkedHashMap<String, String>();
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            require(allowed.contains(k) && k.length() <= 96);
            Object v = obj.get(k);
            require(v instanceof String && ((String) v).length() <= 32768);
            out.put(k, (String) v);
        }
        return out;
    }

    private static Scan scan(Context context, Uri uri, File staging, Set<BackupAsset> selectedAssets)
            throws Exception {
        LinkedHashSet<String> names = new LinkedHashSet<String>();
        ArrayList<Staged> staged = new ArrayList<Staged>();
        String manifest = null;
        String layout = null;
        String settings = null;
        InputStream input = context.getContentResolver().openInputStream(uri);
        if (input == null) throw new IllegalStateException("Cannot open backup");
        try {
            ZipInputStream zip = new ZipInputStream(new BufferedInputStream(input));
            try {
                int count = 0;
                long[] total = new long[]{0L};
                while (true) {
                    ZipEntry entry = zip.getNextEntry();
                    if (entry == null) break;
                    count++;
                    require(count <= ENTRY_LIMIT, "Too many archive entries");
                    String name = entry.getName();
                    require(name.length() >= 1 && name.length() <= 160 && !name.startsWith("/")
                        && name.indexOf('\\') < 0 && name.indexOf("..") < 0, "Unsafe archive entry");
                    if (!names.add(name)) throw new IllegalArgumentException("Duplicate archive entry");
                    if ("manifest.json".equals(name)) {
                        manifest = readText(zip,
                            (int) Math.min((long) MANIFEST_LIMIT, TOTAL_LIMIT - total[0]), total);
                    } else if ("layout.json".equals(name)) {
                        layout = readText(zip,
                            (int) Math.min((long) JSON_LIMIT, TOTAL_LIMIT - total[0]), total);
                    } else if ("settings.json".equals(name)) {
                        settings = readText(zip,
                            (int) Math.min((long) JSON_LIMIT, TOTAL_LIMIT - total[0]), total);
                    } else {
                        BackupAsset asset = assetFor(name);
                        long limit;
                        if (asset == BackupAsset.FONT) {
                            limit = FONT_LIMIT;
                        } else if (asset == BackupAsset.ICONS) {
                            limit = ICON_LIMIT;
                        } else if (asset == null) {
                            limit = entry.isDirectory() ? 0L : ICON_LIMIT;
                        } else {
                            limit = IMAGE_LIMIT;
                        }
                        long budget = Math.min(limit, TOTAL_LIMIT - total[0]);
                        require(entry.getSize() <= budget);
                        if (asset != null && staging != null && selectedAssets.contains(asset)) {
                            File out = new File(staging, name.replace('/', '_'));
                            total[0] += copyLimited(zip, out, budget);
                            staged.add(new Staged(asset, name, out));
                        } else {
                            // closeEntry() silently inflates skipped data without a size bound.
                            total[0] += copyLimited(zip, null, budget);
                        }
                    }
                    zip.closeEntry();
                }
            } finally {
                zip.close();
            }
        } finally {
            input.close();
        }
        if (manifest == null) throw new IllegalStateException("Missing manifest");
        JSONObject m = new JSONObject(manifest);
        String mFmt = m.optString("format");
        require((FORMAT.equals(mFmt) || "zes.tab.backup".equals(mFmt)) && m.optInt("version") == VERSION,
            "Unsupported backup version");
        JSONObject l = new JSONObject(layout != null ? layout : "{}");
        JSONObject s = new JSONObject(settings != null ? settings : "{}");
        String sFmt = s.optString("format");
        require(("zes.grh.settings".equals(sFmt) || "zes.tab.settings".equals(sFmt)) && s.optInt("version") == 1);
        return new Scan(m, l, s, names, staged);
    }

    private static String readText(ZipInputStream zip, int limit, long[] total) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        while (true) {
            int n = zip.read(buf);
            if (n < 0) break;
            if (bytes.size() + n > limit) throw new IllegalArgumentException("JSON entry is too large");
            total[0] += n;
            bytes.write(buf, 0, n);
        }
        return bytes.toString("UTF-8");
    }

    private static long copyLimited(InputStream zip, File target, long limit) throws IOException {
        long total = 0L;
        FileOutputStream out = null;
        try {
            if (target != null) out = new FileOutputStream(target);
            byte[] buf = new byte[32768];
            while (true) {
                int n = zip.read(buf);
                if (n < 0) break;
                total += n;
                if (total > limit) throw new IllegalArgumentException("Archive entry is too large");
                if (out != null) out.write(buf, 0, n);
            }
        } finally {
            if (out != null) out.close();
        }
        return total;
    }

    /** Extract an image through the platform bounds pass; keeps decode memory small. */
    private static boolean validImage(File file) throws IOException {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        InputStream in = new FileInputStream(file);
        try {
            BitmapFactory.decodeStream(in, null, opts);
        } finally {
            in.close();
        }
        if (opts.outWidth < 1 || opts.outWidth > 30000 || opts.outHeight < 1 || opts.outHeight > 30000) {
            return false;
        }
        Bitmap small = IconStore.sampled(32, file);
        if (small == null) return false;
        small.recycle();
        return true;
    }

    private static boolean validFont(File file) {
        if (file.length() < 4 || file.length() > FONT_LIMIT) return false;
        try {
            DataInputStream in = new DataInputStream(new FileInputStream(file));
            int head;
            try {
                head = in.readInt();
            } finally {
                in.close();
            }
            require(head == 0x10000 || head == 0x4f54544f || head == 0x74727565);
            Typeface.createFromFile(file);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Only a system wallpaper selected by the active theme is eligible for export. */
    private static boolean usesSystemWallpaper(SharedPreferences prefs) {
        int theme = prefs.getInt("visual.theme", 0);
        if (theme == 1) return false;
        String key = theme == 3 ? "visual.dynamicWall" : "visual.wall";
        // Modern (theme 4) defaults to the system wallpaper when visual.wall is absent.
        return prefs.getInt(key, theme == 4 ? 1 : 0) == 1;
    }

    /**
     * Reads the current static system wallpaper through Context.getWallpaper() (API 1).
     * WallpaperManager (API 5) and its file-descriptor accessors are never referenced, so
     * the Legacy1 dex stays API 4 clean; a live wallpaper returns no reusable drawable and
     * is simply skipped.
     */
    @SuppressWarnings("deprecation")
    private static boolean readSystemWallpaper(Context context, File target) {
        Bitmap bitmap = null;
        try {
            Drawable drawable = context.getWallpaper();
            if (drawable == null) return false;
            int w = drawable.getIntrinsicWidth();
            int h = drawable.getIntrinsicHeight();
            if (w <= 0 || h <= 0
                || (long) w * (long) h > Math.min(2000000L, Runtime.getRuntime().maxMemory() / 32)) {
                return false;
            }
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            drawable.setBounds(0, 0, w, h);
            drawable.draw(new Canvas(bitmap));
            boolean ok;
            FileOutputStream out = new FileOutputStream(target);
            try {
                ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            } finally {
                out.close();
            }
            bitmap.recycle();
            bitmap = null;
            return ok && validImage(target);
        } catch (Throwable t) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            return false;
        }
    }

    private static JSONArray toJsonArray(List<String> values) {
        JSONArray array = new JSONArray();
        for (int i = 0; i < values.size(); i++) array.put(values.get(i));
        return array;
    }

    private static boolean containsAsset(List<AssetFile> entries, BackupAsset asset) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).asset == asset) return true;
        }
        return false;
    }

    private static void putJson(ZipOutputStream zip, String name, JSONObject obj, long[] total)
            throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        byte[] bytes = obj.toString().getBytes("UTF-8");
        long limit = "manifest.json".equals(name) ? (long) MANIFEST_LIMIT : (long) JSON_LIMIT;
        require((long) bytes.length <= limit);
        total[0] += bytes.length;
        require(total[0] <= TOTAL_LIMIT);
        zip.write(bytes);
        zip.closeEntry();
    }

    public static ExportResult export(
            Context context, SharedPreferences prefs, SharedPreferences privatePrefs,
            Set<String> selected, OutputStream output) throws Exception {
        Set<String> selectedIds = BackupParts.owners(selected);
        require(!selectedIds.isEmpty(), "No backup items selected");
        Map<String, Object> desktop = new LinkedHashMap<String, Object>(
            BackupCatalog.collectDesktop(prefs, selectedIds));
        JSONObject patches = BackupParts.export(selected, desktop);
        JSONObject json = Backup.fieldsJson(desktop);
        Backup.decodeFields(json, false); // validates effective defaults too
        Map<String, String> privateData = BackupCatalog.collectPrivate(privatePrefs, selectedIds);
        Set<BackupAsset> assets = BackupCatalog.assets(selectedIds);
        File filesDir = context.getFilesDir();
        ArrayList<AssetFile> entries = new ArrayList<AssetFile>();
        boolean systemSkipped = false;
        File systemTemp = null;
        try {
            if (assets.contains(BackupAsset.WALL)) {
                File file = new File(filesDir, "wall.png");
                if (file.isFile()) entries.add(new AssetFile(BackupAsset.WALL, "wallpaper/wall.png", file));
            }
            if (assets.contains(BackupAsset.LOCK_WALL)) {
                File file = new File(filesDir, "lock-wall.png");
                if (file.isFile()) {
                    entries.add(new AssetFile(BackupAsset.LOCK_WALL, "wallpaper/lock-wall.png", file));
                }
            }
            if (assets.contains(BackupAsset.DYNAMIC_WALL)) {
                File file = new File(filesDir, "dynamic-wall.png");
                if (file.isFile()) {
                    entries.add(new AssetFile(BackupAsset.DYNAMIC_WALL, "wallpaper/dynamic-wall.png", file));
                }
            }
            if (assets.contains(BackupAsset.SYSTEM_WALL)) {
                if (usesSystemWallpaper(prefs)) {
                    File temp = File.createTempFile("vhl-system-", ".png", context.getCacheDir());
                    systemTemp = temp;
                    if (readSystemWallpaper(context, temp)) {
                        entries.add(new AssetFile(BackupAsset.SYSTEM_WALL, "wallpaper/system.png", temp));
                    } else {
                        systemSkipped = true;
                    }
                }
            }
            if (assets.contains(BackupAsset.ICONS)) {
                File dir = new File(filesDir, "icons");
                File[] listed = dir.listFiles();
                ArrayList<File> iconFiles = new ArrayList<File>();
                if (listed != null) {
                    for (int i = 0; i < listed.length; i++) {
                        File item = listed[i];
                        if (item.isFile() && iconName.matcher(item.getName()).matches()) iconFiles.add(item);
                    }
                }
                Collections.sort(iconFiles, new Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return a.getName().compareTo(b.getName());
                    }
                });
                for (int i = 0; i < iconFiles.size(); i++) {
                    File item = iconFiles.get(i);
                    entries.add(new AssetFile(BackupAsset.ICONS, "icons/" + item.getName(), item));
                }
            }
            if (assets.contains(BackupAsset.FONT)) {
                File font = new File(filesDir, "font");
                if (font.isFile()) entries.add(new AssetFile(BackupAsset.FONT, "font/font.ttf", font));
            }

            LinkedHashSet<String> includedLeaves = new LinkedHashSet<String>();
            for (BackupLeaf leaf : BackupCatalog.leaves.values()) {
                boolean included = patches.has(leaf.id);
                if (!included) {
                    for (int i = 0; i < leaf.keys.size(); i++) {
                        String key = leaf.keys.get(i);
                        if (key.startsWith(BackupCatalog.WP)) {
                            if (privateData.containsKey(key.substring(BackupCatalog.WP.length()))) {
                                included = true;
                                break;
                            }
                        } else if (json.has(key)) {
                            included = true;
                            break;
                        }
                    }
                }
                if (!included) {
                    for (BackupAsset asset : leaf.assets) {
                        for (int i = 0; i < entries.size(); i++) {
                            if (entries.get(i).asset == asset) {
                                included = true;
                                break;
                            }
                        }
                        if (included) break;
                    }
                }
                if (included) includedLeaves.add(leaf.id);
            }
            List<String> orderedLeaves = orderLeaves(includedLeaves);
            List<String> modules = modulesFor(includedLeaves);
            ArrayList<String> assetNames = new ArrayList<String>(entries.size());
            for (int i = 0; i < entries.size(); i++) assetNames.add(entries.get(i).entry);

            JSONObject manifest = new JSONObject()
                .put("format", FORMAT).put("version", VERSION)
                .put("exportedAt", nowText())
                .put("app", "35Garaho")
                .put("appVersion", BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")")
                .put("modules", toJsonArray(modules))
                .put("leaves", toJsonArray(orderedLeaves))
                .put("files", toJsonArray(assetNames))
                .put("systemWallpaperIncluded", containsAsset(entries, BackupAsset.SYSTEM_WALL))
                .put("systemWallpaperSkipped", systemSkipped);

            JSONObject layoutJson = new JSONObject().put("format", "zes.grh.layout").put("version", 1);
            JSONObject groups = new JSONObject();
            Set<String> selectedFields = BackupCatalog.desktopFields(selectedIds);
            for (int g = 0; g < BackupCatalog.groups.size(); g++) {
                BackupGroup group = BackupCatalog.groups.get(g);
                LinkedHashSet<String> groupLeafIds = new LinkedHashSet<String>();
                for (int i = 0; i < group.leaves.size(); i++) groupLeafIds.add(group.leaves.get(i).id);
                Set<String> groupKeys = BackupCatalog.desktopFields(groupLeafIds);
                JSONObject target = "layout".equals(group.id) ? layoutJson : new JSONObject();
                int count = 0;
                for (String k : selectedFields) {
                    if (groupKeys.contains(k) && json.has(k)) {
                        target.put(k, json.get(k));
                        count++;
                    }
                }
                if (!"layout".equals(group.id) && count > 0) groups.put(group.id, target);
            }
            JSONObject settingsJson = new JSONObject().put("format", "zes.grh.settings").put("version", 1)
                .put("motionSchema", 3)
                .put("groups", groups);
            if (patches.length() > 0) settingsJson.put("parts", patches);
            if (!privateData.isEmpty()) {
                JSONObject obj = new JSONObject();
                for (Map.Entry<String, String> entry : privateData.entrySet()) {
                    obj.put(entry.getKey(), entry.getValue());
                }
                settingsJson.put("weatherPrivate", obj);
            }

            require(entries.size() + 3 <= ENTRY_LIMIT);
            long total = 0L;
            for (int i = 0; i < entries.size(); i++) {
                AssetFile item = entries.get(i);
                long limit;
                if (item.asset == BackupAsset.ICONS) {
                    limit = ICON_LIMIT;
                } else if (item.asset == BackupAsset.FONT) {
                    limit = FONT_LIMIT;
                } else {
                    limit = IMAGE_LIMIT;
                }
                long length = item.file.length();
                require(length >= 1 && length <= limit);
                total += length;
            }
            require(total <= TOTAL_LIMIT);
            ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(output));
            try {
                long[] totalRef = new long[]{total};
                putJson(zip, "manifest.json", manifest, totalRef);
                putJson(zip, "layout.json", layoutJson, totalRef);
                putJson(zip, "settings.json", settingsJson, totalRef);
                for (int i = 0; i < entries.size(); i++) {
                    AssetFile item = entries.get(i);
                    zip.putNextEntry(new ZipEntry(item.entry));
                    InputStream in = new FileInputStream(item.file);
                    try {
                        byte[] buf = new byte[32768];
                        while (true) {
                            int n = in.read(buf);
                            if (n < 0) break;
                            zip.write(buf, 0, n);
                        }
                    } finally {
                        in.close();
                    }
                    zip.closeEntry();
                }
            } finally {
                zip.close();
            }
            int fieldCount = 0;
            for (String k : selectedFields) if (json.has(k)) fieldCount++;
            fieldCount += privateData.size();
            Iterator<String> patchIds = patches.keys();
            while (patchIds.hasNext()) {
                fieldCount += patches.getJSONObject(patchIds.next()).length();
            }
            return new ExportResult(orderedLeaves, modules, fieldCount, entries.size(), systemSkipped);
        } finally {
            if (systemTemp != null) systemTemp.delete();
        }
    }

    public static void installLockImage(Context context, Uri uri) throws Exception {
        File tmp = File.createTempFile("lock-", ".image", context.getFilesDir());
        try {
            InputStream in = context.getContentResolver().openInputStream(uri);
            if (in == null) throw new IllegalArgumentException("Required value was null.");
            try {
                copyLimited(in, tmp, IMAGE_LIMIT);
            } finally {
                in.close();
            }
            require(validImage(tmp));
            check(tmp.renameTo(new File(context.getFilesDir(), "lock-wall.png")));
        } finally {
            tmp.delete();
        }
    }

    public static synchronized RestoreResult restore(
            Context context, SharedPreferences prefs, SharedPreferences privatePrefs,
            Uri uri, Set<String> selected) throws Exception {
        Set<String> selectedIds = BackupParts.owners(selected);
        require(!selectedIds.isEmpty(), "No backup items selected");
        if (!isZip(context, uri)) return restoreLegacy(context, prefs, uri, selected);

        File staging = new File(context.getFilesDir(), "vhl-restore-" + System.nanoTime());
        staging.mkdirs();
        try {
            Scan scan = scan(context, uri, staging, BackupCatalog.assets(selectedIds));
            JSONObject flat = flatten(scan);
            Map<String, Object> decoded = Backup.decodeFields(flat, false);
            Map<String, String> allPrivate = parsePrivate(scan.settings);
            JSONObject patches = BackupParts.read(scan.settings, flat);
            Set<String> chosenPrivate = BackupCatalog.privateFields(selectedIds);
            Map<String, Object> rawMerged = BackupParts.merge(prefs, decoded, selected, patches);
            boolean isTab = "zes.tab.backup".equals(scan.manifest.optString("format"))
                || Boolean.TRUE.equals(rawMerged.get("paged")) || Boolean.TRUE.equals(rawMerged.get("board.infinite"));
            Map<String, Object> desktopData = isTab ? zes.grh.garaho.BackupMigration.migrate(rawMerged).prefs : rawMerged;
            LinkedHashMap<String, String> privateData = new LinkedHashMap<String, String>();
            for (Map.Entry<String, String> entry : allPrivate.entrySet()) {
                if (chosenPrivate.contains(entry.getKey())) privateData.put(entry.getKey(), entry.getValue());
            }
            List<Staged> staged = scan.staged;

            // Validate every selected binary before changing any preference.
            for (int i = 0; i < staged.size(); i++) {
                Staged item = staged.get(i);
                if (item.asset == BackupAsset.FONT) {
                    require(validFont(item.file), "Invalid font file");
                } else if (item.asset == BackupAsset.ICONS) {
                    String prefix = "icons/";
                    String name = item.entry.startsWith(prefix) ? item.entry.substring(prefix.length())
                        : item.entry;
                    require(iconName.matcher(name).matches(), "Invalid icon file name");
                }
                if (item.asset != BackupAsset.FONT) require(validImage(item.file), "Invalid image file");
            }

            int files = 0;
            boolean systemFailed = false;
            ArrayList<Replacement> replacements = new ArrayList<Replacement>();
            for (int i = 0; i < staged.size(); i++) {
                Staged item = staged.get(i);
                String path;
                if (item.asset == BackupAsset.WALL) {
                    path = "wall.png";
                } else if (item.asset == BackupAsset.DYNAMIC_WALL) {
                    path = "dynamic-wall.png";
                } else if (item.asset == BackupAsset.LOCK_WALL) {
                    path = "lock-wall.png";
                } else if (item.asset == BackupAsset.ICONS) {
                    path = item.entry;
                } else if (item.asset == BackupAsset.FONT) {
                    path = "font";
                } else if (item.asset == BackupAsset.SYSTEM_WALL) {
                    continue;
                } else {
                    continue;
                }
                replacements.add(new Replacement(item.file, new File(context.getFilesDir(), path)));
            }
            final SharedPreferences prefsRef = prefs;
            final SharedPreferences privatePrefsRef = privatePrefs;
            final Map<String, Object> desktopDataRef = desktopData;
            final Map<String, String> privateDataRef = privateData;
            final Set<String> keys = desktopData.keySet();
            final Set<String> secrets = privateData.keySet();
            final Map<String, ?> desktopBefore = prefs.getAll();
            final Map<String, ?> privateBefore = privatePrefs.getAll();
            // Commit only after all entries have passed validation. Keep every old file
            // on the same filesystem until both preference stores have been committed.
            installBatch(staging, replacements, new Commit() {
                @Override
                public void run() {
                    try {
                        check(commitFields(prefsRef, desktopDataRef, keys));
                        check(commitFields(privatePrefsRef, privateDataRef, secrets));
                    } catch (Throwable e) {
                        commitFields(privatePrefsRef, privateBefore, secrets);
                        commitFields(prefsRef, desktopBefore, keys);
                        throw e;
                    }
                }
            });
            // Security guard: never let a restore silently point an existing BYOK key at a
            // new host/url/headers, or activate a BYOK provider without its key leaf being
            // explicitly selected. Clear only the affected key; a selected key leaf keeps
            // the legitimate endpoint + key round-trip working.
            Integer sourceBefore = desktopBefore.get("weather.source") instanceof Integer
                ? (Integer) desktopBefore.get("weather.source") : null;
            Integer sourceAfter = desktopData.get("weather.source") instanceof Integer
                ? (Integer) desktopData.get("weather.source") : null;
            List<String> secretsToClear = WeatherSecretGuard.keysToClear(
                chosenPrivate, privateData, privateBefore, sourceBefore, sourceAfter);
            if (!secretsToClear.isEmpty()) {
                SharedPreferences.Editor edit = privatePrefs.edit();
                for (int i = 0; i < secretsToClear.size(); i++) edit.remove(secretsToClear.get(i));
                Compat.applyPrefs(edit);
            }
            files = replacements.size();
            if (!privateData.isEmpty() || hasWeatherKey(keys)) {
                SharedPreferences.Editor edit = context.getSharedPreferences(
                    "weather_cache", Context.MODE_PRIVATE).edit();
                edit.clear();
                Compat.applyPrefs(edit);
            }
            // The system wallpaper is external and cannot participate in the file transaction.
            // Context.setWallpaper(InputStream) is API 1; it replaces the legacy WallpaperManager path.
            for (int i = 0; i < staged.size(); i++) {
                Staged item = staged.get(i);
                if (item.asset != BackupAsset.SYSTEM_WALL) continue;
                boolean failed;
                try {
                    InputStream in = new FileInputStream(item.file);
                    try {
                        context.setWallpaper(in);
                    } finally {
                        in.close();
                    }
                    failed = false;
                } catch (Throwable t) {
                    failed = true;
                }
                systemFailed = failed;
                if (!systemFailed) files++;
                break;
            }

            LinkedHashSet<String> carried = new LinkedHashSet<String>(
                actualLeaves(flat, allPrivate, scan.names));
            Iterator<String> carriedPatches = patches.keys();
            while (carriedPatches.hasNext()) carried.add(carriedPatches.next());
            LinkedHashSet<String> chosen = new LinkedHashSet<String>();
            for (String id : carried) if (selectedIds.contains(id)) chosen.add(id);
            List<String> restoredLeaves = orderLeaves(chosen);
            int fieldCount = desktopData.size() + privateData.size();
            return new RestoreResult(false, restoredLeaves, fieldCount, files, systemFailed);
        } finally {
            deleteRecursively(staging);
        }
    }

    private static RestoreResult restoreLegacy(
            Context context, SharedPreferences prefs, Uri uri, Set<String> selected) throws Exception {
        InputStream stream = context.getContentResolver().openInputStream(uri);
        if (stream == null) throw new IllegalStateException("Cannot open backup");
        Map<String, Object> raw;
        try {
            raw = Backup.read(stream);
        } finally {
            stream.close();
        }
        Map<String, Object> data = withLegacyCloseDuration(raw);
        Set<String> selectedIds = BackupParts.owners(selected);
        Map<String, Object> filtered = BackupParts.merge(prefs, data, selected, new JSONObject());
        check(commitFields(prefs, filtered, filtered.keySet()));
        JSONObject flat = new JSONObject();
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            flat.put(entry.getKey(), Backup.jsonValue(entry.getKey(), entry.getValue()));
        }
        LinkedHashSet<String> chosen = new LinkedHashSet<String>();
        Set<String> found = actualLeaves(flat, Collections.<String, String>emptyMap(),
            Collections.<String>emptySet());
        for (String id : found) if (selectedIds.contains(id)) chosen.add(id);
        List<String> leaves = orderLeaves(chosen);
        return new RestoreResult(true, leaves, filtered.size(), 0, false);
    }

    private static boolean hasWeatherKey(Set<String> keys) {
        for (String key : keys) if (key.startsWith("weather.")) return true;
        return false;
    }

    private static boolean commitFields(SharedPreferences prefs, Map<String, ?> data, Set<String> keys) {
        if (keys.isEmpty()) return true;
        SharedPreferences.Editor edit = prefs.edit();
        for (String key : keys) {
            Object value = data.get(key);
            if (value == null) {
                edit.remove(key);
            } else if (value instanceof Integer) {
                edit.putInt(key, ((Integer) value).intValue());
            } else if (value instanceof Boolean) {
                edit.putBoolean(key, ((Boolean) value).booleanValue());
            } else if (value instanceof String) {
                edit.putString(key, (String) value);
            } else if (value instanceof Set<?>) {
                LinkedHashSet<String> strings = new LinkedHashSet<String>();
                for (Object item : (Set<?>) value) {
                    if (item instanceof String) strings.add((String) item);
                }
                Compat.putStringSet(edit, key, strings);
            } else {
                throw new IllegalStateException("Invalid preference type");
            }
        }
        return edit.commit();
    }

    /**
     * Move each source over its target, keeping the previous file in {@code stage} until
     * the preference commit succeeds. Any failure restores every replaced original.
     */
    public static void installBatch(File stage, List<?> replacements, Commit commit) throws Exception {
        ArrayList<Object[]> undo = new ArrayList<Object[]>();
        try {
            for (int i = 0; i < replacements.size(); i++) {
                File[] pair = replacementPair(replacements.get(i));
                File source = pair[0];
                File target = pair[1];
                File parent = target.getParentFile();
                if (parent == null) throw new IllegalArgumentException("Required value was null.");
                if (!(parent.isDirectory() || parent.mkdirs())) throw new IllegalStateException("Check failed.");
                File old = null;
                if (target.exists()) {
                    if (!target.isFile()) throw new IllegalStateException("Check failed.");
                    old = new File(stage, "old-" + undo.size());
                    if (!target.renameTo(old)) throw new IllegalStateException("Check failed.");
                }
                undo.add(new Object[]{target, old});
                if (!source.renameTo(target)) throw new IllegalStateException("Check failed.");
            }
            commit.run();
        } catch (Throwable failure) {
            for (int i = undo.size() - 1; i >= 0; i--) {
                File target = (File) undo.get(i)[0];
                File old = (File) undo.get(i)[1];
                if (old == null) {
                    target.delete();
                } else if (!old.renameTo(target)) {
                    throw new IllegalStateException("Check failed.");
                }
            }
            throw failure;
        }
    }

    public static void installBatch(File stage, Replacement[] replacements, Commit commit) throws Exception {
        installBatch(stage, Arrays.asList(replacements), commit);
    }

    public static void installBatch(File stage, List<?> replacements, final Runnable commit) throws Exception {
        installBatch(stage, replacements, new Commit() {
            @Override
            public void run() {
                commit.run();
            }
        });
    }

    private static File[] replacementPair(Object item) {
        if (item instanceof Replacement) {
            Replacement replacement = (Replacement) item;
            return new File[]{replacement.source, replacement.target};
        }
        if (item instanceof LitePair<?, ?>) {
            LitePair<?, ?> pair = (LitePair<?, ?>) item;
            if (pair.first instanceof File && pair.second instanceof File) {
                return new File[]{(File) pair.first, (File) pair.second};
            }
        }
        if (item instanceof Map.Entry<?, ?>) {
            Map.Entry<?, ?> entry = (Map.Entry<?, ?>) item;
            if (entry.getKey() instanceof File && entry.getValue() instanceof File) {
                return new File[]{(File) entry.getKey(), (File) entry.getValue()};
            }
        }
        if (item instanceof File[]) {
            File[] pair = (File[]) item;
            if (pair.length == 2) return pair;
        }
        if (item instanceof Object[]) {
            Object[] pair = (Object[]) item;
            if (pair.length == 2 && pair[0] instanceof File && pair[1] instanceof File) {
                return new File[]{(File) pair[0], (File) pair[1]};
            }
        }
        throw new IllegalArgumentException("Invalid replacement");
    }

    private static void deleteRecursively(File file) {
        if (file == null) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) deleteRecursively(children[i]);
            }
        }
        file.delete();
    }
}
