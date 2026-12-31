package zes.grh.core.grid;

import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import zes.grh.compat.Compat;

/**
 * Pure-Java API 4+ Three-Layer Tile Rendering & Focus Engine Configuration.
 */
public final class FocusAndLayerConfig {
    public static final int STYLE_SOLID_FILL = 0;
    public static final int STYLE_TRANSLUCENT_FILL = 1;
    public static final int STYLE_SINGLE_BORDER = 2;
    public static final int STYLE_DOUBLE_BORDER = 3;
    public static final int STYLE_BRIGHTNESS_SHIFT = 4;
    public static final int STYLE_SLIGHT_SCALE = 5;
    public static final int STYLE_ELEVATION_SHADOW = 6;
    public static final int STYLE_FILL_AND_BORDER = 7;

    public static final int ANIM_NONE = 0;
    public static final int ANIM_FADE = 1;
    public static final int ANIM_GLIDE = 2;
    public static final int ANIM_SPRING_GLIDE = 3;
    public static final int ANIM_SCALE_SWITCH = 4;
    public static final int ANIM_GLIDE_AND_SCALE = 5;

    public static final int MOVE_SWAP = 0;
    public static final int MOVE_DISPLACE = 1;
    public static final int MOVE_EMPTY_ONLY = 2;

    public static final class PerTileOverride {
        public Integer bgOpacity;
        public Integer fgOpacity;
        public Boolean hideIcon;
        public Boolean hideLabel;
    }

    private final SharedPreferences prefs;
    public int bgOpacity;
    public int fgOpacity;
    public boolean textShadow;
    public boolean textStroke;
    public boolean iconShadow;
    public boolean hideIconsGlobal;

    public int focusStyle;
    public int focusColor; // 0 = follow accent
    public int focusStrokeDp;
    public int focusOpacity;
    public int focusAnim;
    public int focusAnimMs;
    public boolean focusInfoReveal;
    public int focusRevealPos;

    public boolean showNumericBadges;
    public boolean numericDirectLaunch;
    public boolean numericMultiCellAny;
    public int largeGridNumericMode; // 0=first12, 1=pagedZone, 2=fixed
    public boolean wrapRowEdges;
    public boolean lowPerfMode;
    public int movePlacementMode;

    public boolean animFocusMove;
    public boolean animMenuSelect;
    public boolean animOkPress;
    public boolean animSoftkeyFeedback;
    public boolean animVerticalScroll;

    public final Map<String, PerTileOverride> overrides = new LinkedHashMap<String, PerTileOverride>();

    public FocusAndLayerConfig(SharedPreferences prefs) {
        this.prefs = prefs;
        reload();
    }

    public void reload() {
        bgOpacity = clamp(prefs.getInt("tile.bgOpacity", 100), 0, 100);
        fgOpacity = clamp(prefs.getInt("tile.fgOpacity", 100), 10, 100);
        textShadow = prefs.getBoolean("tile.textShadow", false);
        textStroke = prefs.getBoolean("tile.textStroke", false);
        iconShadow = prefs.getBoolean("tile.iconShadow", false);
        hideIconsGlobal = prefs.getBoolean("tile.hideIcons", false);

        focusStyle = clamp(prefs.getInt("focus.style", STYLE_FILL_AND_BORDER), 0, 7);
        focusColor = prefs.getInt("focus.color", 0);
        focusStrokeDp = clamp(prefs.getInt("focus.strokeDp", 3), 1, 8);
        focusOpacity = clamp(prefs.getInt("focus.opacity", 88), 10, 100);
        focusAnim = clamp(prefs.getInt("focus.anim", ANIM_GLIDE), 0, 5);
        focusAnimMs = clamp(prefs.getInt("focus.animMs", 120), 50, 500);
        focusInfoReveal = prefs.getBoolean("focus.reveal", false);
        focusRevealPos = clamp(prefs.getInt("focus.revealPos", 2), 0, 2);

        showNumericBadges = prefs.getBoolean("num.badges", true);
        numericDirectLaunch = prefs.getBoolean("num.direct", true);
        numericMultiCellAny = prefs.getBoolean("num.multiAny", true);
        largeGridNumericMode = clamp(prefs.getInt("num.largeMode", 0), 0, 2);
        wrapRowEdges = prefs.getBoolean("nav.wrapEdges", false);
        lowPerfMode = prefs.getBoolean("perf.low", false);
        movePlacementMode = clamp(prefs.getInt("nav.moveMode", MOVE_DISPLACE), 0, 2);

        animFocusMove = prefs.getBoolean("anim.focus", true);
        animMenuSelect = prefs.getBoolean("anim.menu", true);
        animOkPress = prefs.getBoolean("anim.ok", true);
        animSoftkeyFeedback = prefs.getBoolean("anim.softkey", true);
        animVerticalScroll = prefs.getBoolean("anim.scroll", true);

        overrides.clear();
        try {
            JSONObject root = new JSONObject(prefs.getString("tile.layerOverrides", "{}"));
            Iterator<?> it = root.keys();
            while (it.hasNext()) {
                String id = String.valueOf(it.next());
                JSONObject o = root.optJSONObject(id);
                if (o == null) continue;
                PerTileOverride ov = new PerTileOverride();
                if (o.has("bgOpacity")) ov.bgOpacity = Integer.valueOf(clamp(o.optInt("bgOpacity", 100), 0, 100));
                if (o.has("fgOpacity")) ov.fgOpacity = Integer.valueOf(clamp(o.optInt("fgOpacity", 100), 10, 100));
                if (o.has("hideIcon")) ov.hideIcon = Boolean.valueOf(o.optBoolean("hideIcon", false));
                if (o.has("hideLabel")) ov.hideLabel = Boolean.valueOf(o.optBoolean("hideLabel", false));
                overrides.put(id, ov);
            }
        } catch (Throwable ignored) {}
    }

    public int effectiveBgOpacity(String tileId) {
        PerTileOverride ov = overrides.get(tileId);
        return (ov != null && ov.bgOpacity != null) ? ov.bgOpacity.intValue() : bgOpacity;
    }

    public int effectiveFgOpacity(String tileId) {
        PerTileOverride ov = overrides.get(tileId);
        return (ov != null && ov.fgOpacity != null) ? ov.fgOpacity.intValue() : fgOpacity;
    }

    public boolean effectiveHideIcon(String tileId) {
        PerTileOverride ov = overrides.get(tileId);
        return (ov != null && ov.hideIcon != null) ? ov.hideIcon.booleanValue() : hideIconsGlobal;
    }

    public boolean effectiveHideLabel(String tileId) {
        PerTileOverride ov = overrides.get(tileId);
        return (ov != null && ov.hideLabel != null) && ov.hideLabel.booleanValue();
    }

    public void setOverride(String tileId, PerTileOverride ov) {
        if (ov == null) overrides.remove(tileId); else overrides.put(tileId, ov);
        save();
    }

    public void applyLayerPreset(int preset) {
        if (preset == 0) { bgOpacity = 100; fgOpacity = 100; hideIconsGlobal = false; }
        else if (preset == 1) { bgOpacity = 55; fgOpacity = 100; hideIconsGlobal = false; }
        else if (preset == 2) { bgOpacity = 0; fgOpacity = 100; textShadow = true; iconShadow = true; hideIconsGlobal = false; }
        else if (preset == 3) { bgOpacity = 0; fgOpacity = 100; iconShadow = true; hideIconsGlobal = false; Compat.apply(prefs.edit().putBoolean("visual.labels", false)); }
        else if (preset == 4) { bgOpacity = 0; fgOpacity = 100; textShadow = true; hideIconsGlobal = true; Compat.apply(prefs.edit().putBoolean("visual.labels", true)); }
        else { bgOpacity = 0; fgOpacity = 100; textShadow = true; iconShadow = true; }
        save();
    }

    public void save() {
        SharedPreferences.Editor e = prefs.edit();
        e.putInt("tile.bgOpacity", bgOpacity);
        e.putInt("tile.fgOpacity", fgOpacity);
        e.putBoolean("tile.textShadow", textShadow);
        e.putBoolean("tile.textStroke", textStroke);
        e.putBoolean("tile.iconShadow", iconShadow);
        e.putBoolean("tile.hideIcons", hideIconsGlobal);
        e.putInt("focus.style", focusStyle);
        e.putInt("focus.color", focusColor);
        e.putInt("focus.strokeDp", focusStrokeDp);
        e.putInt("focus.opacity", focusOpacity);
        e.putInt("focus.anim", focusAnim);
        e.putInt("focus.animMs", focusAnimMs);
        e.putBoolean("focus.reveal", focusInfoReveal);
        e.putInt("focus.revealPos", focusRevealPos);
        e.putBoolean("num.badges", showNumericBadges);
        e.putBoolean("num.direct", numericDirectLaunch);
        e.putBoolean("num.multiAny", numericMultiCellAny);
        e.putInt("num.largeMode", largeGridNumericMode);
        e.putBoolean("nav.wrapEdges", wrapRowEdges);
        e.putBoolean("perf.low", lowPerfMode);
        e.putInt("nav.moveMode", movePlacementMode);
        e.putBoolean("anim.focus", animFocusMove);
        e.putBoolean("anim.menu", animMenuSelect);
        e.putBoolean("anim.ok", animOkPress);
        e.putBoolean("anim.softkey", animSoftkeyFeedback);
        e.putBoolean("anim.scroll", animVerticalScroll);
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<String, PerTileOverride> en : overrides.entrySet()) {
                PerTileOverride ov = en.getValue();
                JSONObject o = new JSONObject();
                if (ov.bgOpacity != null) o.put("bgOpacity", ov.bgOpacity.intValue());
                if (ov.fgOpacity != null) o.put("fgOpacity", ov.fgOpacity.intValue());
                if (ov.hideIcon != null) o.put("hideIcon", ov.hideIcon.booleanValue());
                if (ov.hideLabel != null) o.put("hideLabel", ov.hideLabel.booleanValue());
                root.put(en.getKey(), o);
            }
            e.putString("tile.layerOverrides", root.toString());
        } catch (Throwable ignored) {}
        Compat.apply(e);
    }

    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
