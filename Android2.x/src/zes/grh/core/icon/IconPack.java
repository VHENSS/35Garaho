package zes.grh.core.icon;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;
import android.util.Xml;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import org.xmlpull.v1.XmlPullParser;
import zes.grh.compat.Compat;

public final class IconPack {
    public static final class Entry {
        public final String pkg;
        public final String label;

        public Entry(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    private static final String[] THEME_ACTIONS = new String[] {
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.teslacoilsw.launcher.THEME"
    };

    private final Resources resources;
    public final String pkg;
    private final HashMap<String, String> mapped = new HashMap<String, String>();
    private final HashMap<String, String> fallback = new HashMap<String, String>();
    private final LinkedHashSet<String> chooser = new LinkedHashSet<String>();
    private List<String> cachedNames = null;
    public final ArrayList<String> backs = new ArrayList<String>();
    private String mask = "";
    private String upon = "";
    private float scale = 1f;

    private IconPack(Resources resources, String pkg) {
        this.resources = resources;
        this.pkg = pkg;
    }

    public synchronized List<String> names() {
        if (cachedNames == null) {
            ArrayList<String> sorted = new ArrayList<String>(chooser);
            Collections.sort(sorted);
            cachedNames = Collections.unmodifiableList(sorted);
        }
        return cachedNames;
    }

    public String getMask() {
        return mask;
    }

    public String getUpon() {
        return upon;
    }

    public float getScale() {
        return scale;
    }

    public String match(ComponentName component) {
        if (component == null) return null;
        String hit = mapped.get(component.flattenToString().toLowerCase(Locale.US));
        return hit != null ? hit : fallback.get(component.getPackageName());
    }

    private int resourceId(String name, String type) {
        return resources.getIdentifier(name, type, pkg);
    }

    @SuppressWarnings("deprecation")
    private Drawable loadDrawableCompat(int id) {
        return resources.getDrawable(id);
    }

    public Drawable drawable(String name) {
        if (name == null || (name.trim().length() == 0)) return null;
        try {
            int id = resourceId(name, "drawable");
            if (id == 0) id = resourceId(name, "mipmap");
            if (id == 0) return null;
            Drawable d = loadDrawableCompat(id);
            return d != null ? d.mutate() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void readFile(String name) throws Exception {
        int id = resourceId(name, "xml");
        if (id != 0) {
            XmlResourceParser parser = resources.getXml(id);
            try {
                parse(parser);
            } finally {
                parser.close();
            }
        } else {
            InputStream input = resources.getAssets().open(name + ".xml");
            try {
                XmlPullParser parser = Xml.newPullParser();
                parser.setInput(input, null);
                parse(parser);
            } finally {
                try { input.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private String attribute(XmlPullParser p, int i) {
        if (i < 0) return "";
        int id = (p instanceof XmlResourceParser) ? ((XmlResourceParser) p).getAttributeResourceValue(i, 0) : 0;
        String v = (id != 0) ? resources.getResourceEntryName(id) : p.getAttributeValue(i);
        if (v == null) return "";
        if (v.startsWith("@drawable/")) v = v.substring(10);
        if (v.startsWith("@mipmap/")) v = v.substring(8);
        return v.trim();
    }

    private String field(XmlPullParser p, String name) {
        int count = p.getAttributeCount();
        for (int i = 0; i < count; i++) {
            if (name.equalsIgnoreCase(p.getAttributeName(i))) {
                return attribute(p, i);
            }
        }
        return "";
    }

    private void parse(XmlPullParser p) throws Exception {
        int tags = 0;
        while (p.next() != XmlPullParser.END_DOCUMENT && tags < 100000) {
            if (p.getEventType() != XmlPullParser.START_TAG) continue;
            tags++;
            String rawTag = p.getName();
            if (rawTag == null) continue;
            String tag = rawTag.toLowerCase(Locale.US);
            if ("item".equals(tag)) {
                String rawComp = field(p, "component");
                int openBrace = rawComp.indexOf('{');
                String afterOpen = openBrace >= 0 ? rawComp.substring(openBrace + 1) : rawComp;
                int closeBrace = afterOpen.indexOf('}');
                String key = closeBrace >= 0 ? afterOpen.substring(0, closeBrace) : afterOpen;
                String value = field(p, "drawable");
                if ((value.length() == 0) || value.length() > 256) continue;
                chooser.add(value);
                ComponentName comp = ComponentName.unflattenFromString(key);
                if (comp != null) {
                    mapped.put(comp.flattenToString().toLowerCase(Locale.US), value);
                    String compPkg = comp.getPackageName();
                    if (!fallback.containsKey(compPkg)) fallback.put(compPkg, value);
                } else if (!(key.length() == 0)) {
                    fallback.put(key, value);
                }
            } else if ("iconback".equals(tag)) {
                int count = p.getAttributeCount();
                for (int i = 0; i < count; i++) {
                    String attrName = p.getAttributeName(i);
                    if (attrName != null && attrName.regionMatches(true, 0, "img", 0, 3)) {
                        String v = attribute(p, i);
                        if (!(v.trim().length() == 0)) backs.add(v);
                    }
                }
            } else if ("iconmask".equals(tag)) {
                String v = field(p, "img1");
                mask = !(v.trim().length() == 0) ? v : attribute(p, p.getAttributeCount() > 0 ? 0 : -1);
            } else if ("iconupon".equals(tag)) {
                String v = field(p, "img1");
                upon = !(v.trim().length() == 0) ? v : attribute(p, p.getAttributeCount() > 0 ? 0 : -1);
            } else if ("scale".equals(tag)) {
                String f = field(p, "factor");
                if (!(f.length() == 0)) {
                    try {
                        float parsed = Float.parseFloat(f);
                        if (!Float.isNaN(parsed) && !Float.isInfinite(parsed)) {
                            scale = Compat.clamp(parsed, 0.1f, 2f);
                        }
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
    }

    public static List<Entry> discover(Context context) {
        PackageManager pm = context.getPackageManager();
        HashSet<String> seen = new HashSet<String>();
        ArrayList<Entry> results = new ArrayList<Entry>();
        for (int a = 0; a < THEME_ACTIONS.length; a++) {
            List<ResolveInfo> matches;
            try {
                matches = pm.queryIntentActivities(new Intent(THEME_ACTIONS[a]), 0);
            } catch (Throwable t) {
                continue;
            }
            if (matches == null) continue;
            for (int i = 0; i < matches.size(); i++) {
                ResolveInfo ri = matches.get(i);
                if (ri == null || ri.activityInfo == null) continue;
                String pkgName = ri.activityInfo.packageName;
                if (pkgName == null || !seen.add(pkgName)) continue;
                CharSequence cs = ri.loadLabel(pm);
                String label = cs != null ? cs.toString() : pkgName;
                results.add(new Entry(pkgName, label));
            }
        }
        Collections.sort(results, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return a.label.compareTo(b.label);
            }
        });
        return results;
    }

    public static IconPack open(Context context, String pkg) {
        return open(context, pkg, false);
    }

    public static IconPack open(Context context, String pkg, boolean picker) {
        if (pkg == null || (pkg.trim().length() == 0)) return null;
        Resources res;
        try {
            res = context.getPackageManager().getResourcesForApplication(pkg);
        } catch (Throwable t) {
            return null;
        }
        if (res == null) return null;
        IconPack pack = new IconPack(res, pkg);
        try { pack.readFile("appfilter"); } catch (Throwable ignored) {}
        if (picker) {
            try { pack.readFile("drawable"); } catch (Throwable ignored) {}
        }
        return pack;
    }
}
