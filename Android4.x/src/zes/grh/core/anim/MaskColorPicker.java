package zes.grh.core.anim;

import android.app.Activity;
import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.theme.Material;
import zes.grh.garaho.KeypadColorEditor;

/**
 * Pure-Java API 4+ Mask & Theme Color Picker facade for 35Garaho.
 * Delegates all color editing to the keypad-operable {@link KeypadColorEditor}.
 */
public final class MaskColorPicker {
    public interface OnColorCommitListener {
        void onCommit(int storedColor);
    }

    public static final class Preset {
        public final int labelRes;
        public final int color;
        public Preset(int labelRes, int color) { this.labelRes = labelRes; this.color = color; }
    }

    public static final List<Preset> PRESETS = Collections.unmodifiableList(Arrays.asList(
        new Preset(R.string.motion_color_preset_light, 0xFFF7F8FA),
        new Preset(R.string.motion_color_preset_dark, 0xFF121417),
        new Preset(R.string.motion_color_preset_flat_light, 0xFFFAFAFA),
        new Preset(R.string.motion_color_preset_flat_dark, 0xFF1C1F24),
        new Preset(R.string.motion_color_preset_neo_light, 0xFFE4E7EC),
        new Preset(R.string.motion_color_preset_neo_dark, 0xFF141518),
        new Preset(R.string.motion_color_preset_glass_light, 0xFFEAF1F4),
        new Preset(R.string.motion_color_preset_glass_dark, 0xFF171E28),
        new Preset(R.string.motion_color_preset_dynamic_light, 0xFFF6F9FE),
        new Preset(R.string.motion_color_preset_dynamic_dark, 0xFF1A1D24)
    ));

    private MaskColorPicker() {}

    public static Integer parseHex(String raw) { return KeypadColorEditor.parseHex(raw); }

    public static String formatHex(int color) {
        return KeypadColorEditor.formatHex(color, ((color >>> 24) & 0xFF) != 255);
    }

    public static void show(Activity activity, SharedPreferences prefs, int initialStoredColor,
                            int themeFallbackColor, final OnColorCommitListener onCommit) {
        float d = activity.getResources().getDisplayMetrics().density;
        Material mat = new Material(prefs, d, activity);
        boolean dark = ColorMath.calculateLuminance(mat.ink) > 0.45;
        int surfaceBg = dark ? 0xFF171A20 : 0xFFFCFCFE;
        GarahoKey.KeyConfig kc = new GarahoKey.KeyConfig(prefs);
        int init = (initialStoredColor == MotionSpec.FOLLOW_THEME_COLOR) ? 0 : initialStoredColor;
        new KeypadColorEditor(
            activity, prefs, kc,
            activity.getString(R.string.motion_mask_color),
            init, themeFallbackColor | 0xFF000000,
            true, true, surfaceBg, mat.ink, mat.accent,
            new KeypadColorEditor.OnCommit() {
                @Override public void onCommit(int chosen) {
                    if (onCommit != null) {
                        onCommit.onCommit(chosen == 0 ? MotionSpec.FOLLOW_THEME_COLOR : chosen);
                    }
                }
            }
        ).show();
    }
}
