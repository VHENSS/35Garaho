package zes.grh.core.theme;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import zes.grh.compat.Compat;

/** Multi-weight bundled VHENSSans loader and user-imported font manager. */
public final class FontManager {
    public static volatile Typeface current = Typeface.SANS_SERIF;
    public static volatile Typeface original = null;
    public static volatile Typeface imported = null;
    public static volatile boolean bundled = false;

    private static final Typeface[] bundledWeights = new Typeface[5];
    private static final String[] WEIGHT_FILES = new String[] {
        "VHENSSans-Thin.ttf",
        "VHENSSans-Light.ttf",
        "VHENSSans-Regular.ttf",
        "VHENSSans-Medium.ttf",
        "VHENSSans-Bold.ttf"
    };

    private FontManager() {}

    public static void load(Context context, int mode) {
        AssetManager assets = context.getAssets();
        String[] raw = null;
        try {
            raw = assets.list("fonts");
        } catch (Throwable ignored) {}

        ArrayList<String> fonts = new ArrayList<String>();
        HashSet<String> fontSet = new HashSet<String>();
        if (raw != null) {
            for (int i = 0; i < raw.length; i++) {
                String name = raw[i];
                if (name == null) continue;
                int dot = name.lastIndexOf('.');
                if (dot >= 0 && dot < name.length() - 1) {
                    String ext = name.substring(dot + 1).toLowerCase(Compat.ROOT);
                    if ("ttf".equals(ext) || "otf".equals(ext)) {
                        fonts.add(name);
                        fontSet.add(name);
                    }
                }
            }
        }
        Collections.sort(fonts);

        // Prefer the complete bundled VHENSSans family; fall back to any original font.
        String primaryName = fontSet.contains("VHENSSans-Regular.ttf")
                ? "VHENSSans-Regular.ttf"
                : (fonts.isEmpty() ? null : fonts.get(0));
        original = loadAssetTypeface(assets, primaryName);

        for (int i = 0; i < bundledWeights.length; i++) {
            bundledWeights[i] = fontSet.contains(WEIGHT_FILES[i])
                    ? loadAssetTypeface(assets, WEIGHT_FILES[i])
                    : null;
        }
        bundled = (original != null);

        File impFile = new File(context.getFilesDir(), "font");
        Typeface imp = null;
        if (impFile.isFile()) {
            try {
                imp = Typeface.createFromFile(impFile);
            } catch (Throwable ignored) {}
        }
        imported = imp;

        Typeface chosen;
        if (mode == 2) {
            chosen = imported;
        } else if (mode == 1) {
            chosen = Typeface.SANS_SERIF;
        } else {
            chosen = original;
        }
        current = (chosen != null) ? chosen : Typeface.SANS_SERIF;
    }

    private static Typeface loadAssetTypeface(AssetManager assets, String name) {
        if (name == null) return null;
        try {
            return Typeface.createFromAsset(assets, "fonts/" + name);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Actual VHENSSans face for the clock's Thin..Bold order; null when unavailable. */
    public static Typeface bundledFor(int weightIndex) {
        return bundledWeights[Compat.clamp(weightIndex, 0, 4)];
    }

    public static void install(Context c, Uri uri) throws IOException {
        if (uri == null) throw new IOException("Null font uri");
        InputStream input = c.getContentResolver().openInputStream(uri);
        if (input == null) throw new IOException("Unable to open font stream");
        installStream(c, input);
    }

    public static void installFile(Context c, File source) throws IOException {
        if (source == null || !source.isFile()) throw new IOException("Font file not found");
        installStream(c, new FileInputStream(source));
    }

    private static void installStream(Context c, InputStream input) throws IOException {
        File file = new File(c.getFilesDir(), "font.tmp");
        try {
            FileOutputStream out = new FileOutputStream(file);
            try {
                byte[] buffer = new byte[8192];
                int total = 0;
                while (true) {
                    int n = input.read(buffer);
                    if (n < 0) break;
                    total += n;
                    if (total > 32 * 1024 * 1024) {
                        throw new IllegalArgumentException("Font exceeds 32MB limit");
                    }
                    out.write(buffer, 0, n);
                }
            } finally {
                try { out.close(); } catch (Throwable ignored) {}
                try { input.close(); } catch (Throwable ignored) {}
            }

            int header;
            DataInputStream dis = new DataInputStream(new FileInputStream(file));
            try {
                header = dis.readInt();
            } finally {
                try { dis.close(); } catch (Throwable ignored) {}
            }
            if (header != 0x00010000 && header != 0x4f54544f && header != 0x74727565) {
                throw new IllegalArgumentException("Invalid font header");
            }
            Typeface.createFromFile(file);
            File target = new File(c.getFilesDir(), "font");
            if (!file.renameTo(target)) {
                if (target.exists()) target.delete();
                if (!file.renameTo(target)) {
                    throw new IllegalStateException("Could not move installed font");
                }
            }
        } finally {
            if (file.exists()) file.delete();
        }
    }

    public static void bind(View v) {
        if (v == null) return;
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            Typeface existing = tv.getTypeface();
            int style = (existing != null) ? existing.getStyle() : Typeface.NORMAL;
            tv.setTypeface(Typeface.create(current, style));
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                bind(vg.getChildAt(i));
            }
        }
    }
}
