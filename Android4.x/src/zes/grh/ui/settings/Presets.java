package zes.grh.ui.settings;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.Backup;
import zes.grh.ui.launcher.BackupCatalog;
import zes.grh.ui.launcher.BackupGroup;
import zes.grh.ui.launcher.BackupLeaf;
import zes.grh.ui.launcher.Home;

/**
 * Local named snapshots of desktop layout, spacing, theme, icon labels and the
 * selected wallpaper source/value. Wallpaper images and weather secrets are not
 * copied into a preset. The JSON list lives in the desktop prefs under local_presets.
 */
public final class Presets {
    private static final Set<String> GROUPS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "layout", "margins", "theme", "icons", "wallpaper"
    )));
    private static final Set<String> EXCLUDED = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "local_presets", "readings"
    )));

    private static Set<String> cachedKeys;

    public static final class Preset {
        public final String name;
        public final long time;
        public final JSONObject values;

        public Preset(String name, long time, JSONObject values) {
            this.name = name;
            this.time = time;
            this.values = values;
        }
    }

    private Presets() {}

    public static Set<String> keys() {
        if (cachedKeys == null) {
            HashSet<String> result = new HashSet<String>();
            List<BackupGroup> groups = BackupCatalog.groups;
            for (int i = 0; i < groups.size(); i++) {
                BackupGroup group = groups.get(i);
                if (!GROUPS.contains(group.id)) continue;
                HashSet<String> leafIds = new HashSet<String>();
                for (int j = 0; j < group.leaves.size(); j++) {
                    BackupLeaf leaf = group.leaves.get(j);
                    leafIds.add(leaf.id);
                }
                Set<String> fields = BackupCatalog.desktopFields(leafIds);
                for (String field : fields) {
                    if (!EXCLUDED.contains(field)) {
                        result.add(field);
                    }
                }
            }
            cachedKeys = Collections.unmodifiableSet(result);
        }
        return cachedKeys;
    }

    public static List<Preset> read(SharedPreferences p) {
        JSONArray array;
        try {
            String raw = p.getString("local_presets", "[]");
            array = new JSONArray(raw != null ? raw : "[]");
        } catch (Throwable t) {
            return Collections.emptyList();
        }
        ArrayList<Preset> out = new ArrayList<Preset>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj == null) continue;
            String name = obj.optString("name", "").trim();
            JSONObject values = obj.optJSONObject("values");
            if (name.length() == 0 || values == null) continue;
            try {
                Backup.decodeFields(values, false);
            } catch (Throwable t) {
                continue;
            }
            out.add(new Preset(name, obj.optLong("time", 0L), values));
        }
        return out;
    }

    private static JSONObject snapshot(SharedPreferences p) throws Exception {
        LinkedHashMap<String, Object> source = new LinkedHashMap<String, Object>();
        ArrayList<String> sortedKeys = new ArrayList<String>(keys());
        Collections.sort(sortedKeys);
        Map<String, ?> all = p.getAll();
        for (int i = 0; i < sortedKeys.size(); i++) {
            String key = sortedKeys.get(i);
            Object value = p.contains(key) ? all.get(key) : BackupCatalog.defaultValue(key);
            if (value == null) continue;
            source.put(key, value);
        }
        JSONObject values = Backup.fieldsJson(source);
        // Validate through the same whitelist as imported presets before persisting.
        Backup.decodeFields(values, false);
        return values;
    }

    public static boolean save(SharedPreferences p, String name) {
        if (name == null) return false;
        String clean = name.trim();
        if (clean.length() > 60) clean = clean.substring(0, 60);
        if (clean.length() == 0) return false;
        try {
            String existing = p.getString("local_presets", "[]");
            JSONArray array = new JSONArray(existing != null ? existing : "[]");
            if (array.length() >= Backup.PRESET_LIMIT) return false;
            JSONObject entry = new JSONObject()
                .put("name", clean)
                .put("time", System.currentTimeMillis())
                .put("values", snapshot(p));
            array.put(entry);
            String raw = array.toString();
            Backup.validatePresets(raw);
            Compat.applyPrefs(p.edit().putString("local_presets", raw));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean delete(SharedPreferences p, int index) {
        try {
            String existing = p.getString("local_presets", "[]");
            JSONArray array = new JSONArray(existing != null ? existing : "[]");
            if (index < 0 || index >= array.length()) return false;
            JSONArray next = new JSONArray();
            for (int i = 0; i < array.length(); i++) {
                if (i != index) next.put(array.get(i));
            }
            String raw = next.toString();
            Backup.validatePresets(raw);
            Compat.applyPrefs(p.edit().putString("local_presets", raw));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean apply(SharedPreferences p, Preset preset) {
        try {
            Set<String> allowed = keys();
            Map<String, Object> decoded = Backup.decodeFields(preset.values, false);
            SharedPreferences.Editor edit = p.edit();
            for (String key : allowed) {
                edit.remove(key);
            }
            for (Map.Entry<String, Object> entry : decoded.entrySet()) {
                String k = entry.getKey();
                if (!allowed.contains(k)) continue;
                Object v = entry.getValue();
                if (v instanceof Integer) {
                    edit.putInt(k, ((Integer) v).intValue());
                } else if (v instanceof Boolean) {
                    edit.putBoolean(k, ((Boolean) v).booleanValue());
                } else if (v instanceof String) {
                    edit.putString(k, (String) v);
                } else if (v instanceof Set<?>) {
                    HashSet<String> set = new HashSet<String>();
                    for (Object item : (Set<?>) v) {
                        if (item instanceof String) set.add((String) item);
                    }
                    Compat.putStringSet(edit, k, set);
                }
            }
            Compat.applyPrefs(edit);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Open the local preset list; a row tap applies and refreshes the whole desktop. */
    public static void showPresets(final Home h) {
        final Panel presetPanel = new Panel(h, h.getString(R.string.backup_presets_title));
        presetPanel.noDraft();
        presetsBody(presetPanel, h, new Runnable() {
            @Override
            public void run() {
                presetPanel.dismiss();
                h.getWindow().getDecorView().post(new Runnable() {
                    @Override
                    public void run() {
                        showPresets(h);
                    }
                });
            }
        });
        presetPanel.show();
    }

    /** Preset list content reusable inline in the settings right column. */
    public static void presetsBody(final Panel panel, final Home h, final Runnable rebuild) {
        final int ink = h.visuals.getInk();
        panel.note(h.getString(R.string.backup_preset_range));
        panel.row(h.getString(R.string.backup_preset_save), R.drawable.ic_export, false, new Runnable() {
            @Override
            public void run() {
                final EditText input = new EditText(h);
                input.setTypeface(FontManager.current);
                input.setTextColor(ink);
                input.setHintTextColor(ColorMath.setAlphaComponent(ink, 130));
                input.setHint(h.getString(R.string.backup_preset_name));
                input.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(60) });
                input.setSingleLine();
                input.setText(h.getString(R.string.backup_preset_default_name, read(h.p).size() + 1));
                input.selectAll();

                final AlertDialog editDialog = new AlertDialog.Builder(h)
                    .setTitle(R.string.backup_preset_save)
                    .setView(input)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.backup_preset_save, null)
                    .create();

                // AlertDialog.setOnShowListener is API 8; wire the buttons after show() instead.
                final Runnable wireButtons = new Runnable() {
                    @Override
                    public void run() {
                        Button ok = editDialog.getButton(AlertDialog.BUTTON_POSITIVE);
                        if (ok != null) {
                            ok.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    CharSequence txt = input.getText();
                                    String name = txt != null ? txt.toString().trim() : "";
                                    if (name.length() == 0) {
                                        input.setError(h.getString(R.string.backup_preset_name_empty));
                                    } else if (!save(h.p, name)) {
                                        input.setError(h.getString(R.string.z_failed));
                                    } else {
                                        SettingsHistory.recordCurrent(h);
                                        editDialog.dismiss();
                                        h.toast(R.string.backup_preset_saved);
                                        if (rebuild != null) {
                                            rebuild.run();
                                        }
                                    }
                                }
                            });
                        }
                    }
                };
                CompatDialogChrome.show(editDialog);
                Compat.afterShown(editDialog, wireButtons);
            }
        });

        List<Preset> list = read(h.p);
        if (list.isEmpty()) {
            panel.note(h.getString(R.string.backup_preset_empty));
        }
        for (int i = 0; i < list.size(); i++) {
            final int index = i;
            final Preset preset = list.get(i);
            Date when = new Date(preset.time);
            String stamp = DateFormat.getMediumDateFormat(h).format(when) + "  "
                + DateFormat.getTimeFormat(h).format(when);
            panel.row("\u25B6   " + preset.name + "    \u00B7    " + stamp, R.drawable.ic_grid, true, new Runnable() {
                @Override
                public void run() {
                    if (apply(h.p, preset)) {
                        h.toast(R.string.backup_preset_applied);
                        Compat.recreateActivity(h);
                    } else {
                        h.toast(R.string.z_failed);
                    }
                }
            });
            panel.row(
                h.getString(R.string.backup_preset_delete) + "  \u00B7  " + preset.name,
                R.drawable.ic_trash,
                false,
                new Runnable() {
                    @Override
                    public void run() {
                        AlertDialog deleteDialog = new AlertDialog.Builder(h)
                            .setTitle(R.string.backup_preset_delete)
                            .setMessage(h.getString(R.string.backup_preset_confirm_delete, preset.name))
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.backup_preset_delete, new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    delete(h.p, index);
                                    if (rebuild != null) rebuild.run();
                                }
                            })
                            .create();
                        CompatDialogChrome.show(deleteDialog);
                    }
                }
            );
        }
        panel.note(h.getString(R.string.backup_preset_apply_hint));
    }
}
