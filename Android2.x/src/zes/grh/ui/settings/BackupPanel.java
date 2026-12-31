package zes.grh.ui.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import zes.grh.R;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.compat.CompatFilePicker;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.Material;
import zes.grh.ui.launcher.BackupArchive;
import zes.grh.ui.launcher.BackupAsset;
import zes.grh.ui.launcher.BackupCatalog;
import zes.grh.ui.launcher.BackupGroup;
import zes.grh.ui.launcher.BackupLeaf;
import zes.grh.ui.launcher.BackupParts;
import zes.grh.ui.launcher.Home;

/**
 * Backup & preset center plus full 9-group fine-grained export/import selection tree.
 * Uses {@link CompatFilePicker} for classic storage export/import so backup works
 * seamlessly across Android 4.x, 2.x, and 1.x without SAF API 19+ dependencies.
 */
public final class BackupPanel {
    public static final int BACKUP_EXPORT_REQUEST = 412;
    public static final int BACKUP_IMPORT_REQUEST = 413;

    private static Set<String> pendingExportLeaves;

    private interface SelectionCallback {
        void onConfirm(Set<String> chosen);
    }

    private BackupPanel() {}

    /** Backup & preset center. The Settings row opens this small hub. */
    public static void showBackupCenter(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.backup_center));
        panel.noDraft();
        backupCenterBody(panel, h);
        panel.show();
    }

    /** Hub content reusable inline in the settings right column. */
    public static void backupCenterBody(Panel panel, final Home h) {
        panel.note(h.getString(R.string.backup_center_intro));
        panel.row(h.getString(R.string.backup_export_entry), R.drawable.ic_export, true, new Runnable() {
            @Override
            public void run() {
                startExportSelection(h);
            }
        });
        panel.row(h.getString(R.string.backup_import_entry), R.drawable.ic_import, true, new Runnable() {
            @Override
            public void run() {
                if (h.p.getBoolean("locked", false)) {
                    h.toast(R.string.z_locked);
                } else {
                    startImportPicker(h);
                }
            }
        });
        panel.row(h.getString(R.string.backup_presets_title), R.drawable.ic_grid, true, new Runnable() {
            @Override
            public void run() {
                Presets.showPresets(h);
            }
        });
        panel.note(h.getString(R.string.backup_legacy_note));
    }

    private static boolean isHostDestroyed(Activity a) {
        return Compat.isActivityGone(a);
    }

    private static void startExportSelection(final Home h) {
        AsyncPool.ioToMain(
            new AsyncPool.Producer<Set<String>>() {
                @Override
                public Set<String> run() {
                    try {
                        return BackupParts.choices(BackupCatalog.allIds, h.p.getAll());
                    } catch (Throwable t) {
                        return null;
                    }
                }
            },
            new AsyncPool.Consumer<Set<String>>() {
                @Override
                public void accept(Set<String> available) {
                    if (available == null) {
                        h.toast(R.string.backup_export_failed);
                    } else if (!isHostDestroyed(h)) {
                        showExportSelection(h, available);
                    }
                }
            }
        );
    }

    private static void showExportSelection(final Home h, Set<String> available) {
        new BackupTreeDialog(
            h,
            h.getString(R.string.backup_select_title),
            h.getString(R.string.backup_export_hint),
            available,
            available,
            R.string.backup_export_confirm,
            true,
            true,
            new SelectionCallback() {
                @Override
                public void onConfirm(final Set<String> chosen) {
                    String stamp = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
                    String defaultName = "35Garaho-" + stamp + BackupArchive.EXTENSION;
                    CompatFilePicker.pickSaveFile(
                        h,
                        h.getString(R.string.backup_export_entry),
                        Compat.backupDir(h),
                        defaultName,
                        new CompatFilePicker.FileCallback() {
                            @Override
                            public void onPicked(File file) {
                                exportToFile(h, file, chosen);
                            }
                        }
                    );
                }
            }
        ).show();
    }

    private static void startImportPicker(final Home h) {
        CompatFilePicker.pickFile(
            h,
            h.getString(R.string.backup_import_entry),
            Compat.backupDir(h),
            new String[]{ BackupArchive.EXTENSION, ".zip", ".json" },
            new CompatFilePicker.FileCallback() {
                @Override
                public void onPicked(File file) {
                    inspectAndSelect(h, Uri.fromFile(file));
                }
            }
        );
    }

    /** Optional hook for Home.onActivityResult when a content/file URI is handed back. */
    public static void onBackupPickerResult(Home h, int request, Uri uri) {
        if (uri == null) {
            if (request == BACKUP_EXPORT_REQUEST) pendingExportLeaves = null;
            return;
        }
        if (request == BACKUP_EXPORT_REQUEST) {
            exportTo(h, uri);
        } else if (request == BACKUP_IMPORT_REQUEST) {
            inspectAndSelect(h, uri);
        }
    }

    private static void exportToFile(final Home h, final File file, final Set<String> chosen) {
        if (chosen == null || chosen.isEmpty()) {
            h.toast(R.string.backup_none_selected);
            return;
        }
        AsyncPool.ioToMain(
            new AsyncPool.Producer<BackupArchive.ExportResult>() {
                @Override
                public BackupArchive.ExportResult run() {
                    OutputStream out = null;
                    try {
                        SharedPreferences privatePrefs = h.getSharedPreferences("weather_private", Context.MODE_PRIVATE);
                        File parent = file.getParentFile();
                        if (parent != null && !parent.exists()) parent.mkdirs();
                        out = new FileOutputStream(file);
                        return BackupArchive.export(h, h.p, privatePrefs, chosen, out);
                    } catch (Throwable t) {
                        return null;
                    } finally {
                        if (out != null) {
                            try { out.close(); } catch (Throwable ignored) {}
                        }
                    }
                }
            },
            new AsyncPool.Consumer<BackupArchive.ExportResult>() {
                @Override
                public void accept(BackupArchive.ExportResult exported) {
                    if (isHostDestroyed(h)) return;
                    if (exported == null) {
                        h.toast(R.string.backup_export_failed);
                        return;
                    }
                    String groups = groupTitles(h, exported.leafIds);
                    String message = h.getString(
                        R.string.backup_export_summary,
                        Integer.valueOf(exported.fields),
                        Integer.valueOf(exported.files),
                        groups
                    );
                    if (exported.systemSkipped) {
                        message += "\n\n" + h.getString(R.string.backup_export_system_skipped);
                    }
                    message += "\n\n" + file.getAbsolutePath();
                    AlertDialog successDialog = new AlertDialog.Builder(h)
                        .setTitle(R.string.backup_export_success)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, null)
                        .create();
                    CompatDialogChrome.show(successDialog);
                }
            }
        );
    }

    private static void exportTo(final Home h, final Uri uri) {
        final Set<String> chosen = pendingExportLeaves;
        pendingExportLeaves = null;
        if (chosen == null || chosen.isEmpty()) {
            h.toast(R.string.backup_none_selected);
            return;
        }
        AsyncPool.ioToMain(
            new AsyncPool.Producer<BackupArchive.ExportResult>() {
                @Override
                public BackupArchive.ExportResult run() {
                    OutputStream out = null;
                    try {
                        SharedPreferences privatePrefs = h.getSharedPreferences("weather_private", Context.MODE_PRIVATE);
                        out = h.getContentResolver().openOutputStream(uri);
                        if (out == null) return null;
                        return BackupArchive.export(h, h.p, privatePrefs, chosen, out);
                    } catch (Throwable t) {
                        return null;
                    } finally {
                        if (out != null) {
                            try { out.close(); } catch (Throwable ignored) {}
                        }
                    }
                }
            },
            new AsyncPool.Consumer<BackupArchive.ExportResult>() {
                @Override
                public void accept(BackupArchive.ExportResult exported) {
                    if (isHostDestroyed(h)) return;
                    if (exported == null) {
                        h.toast(R.string.backup_export_failed);
                        return;
                    }
                    String groups = groupTitles(h, exported.leafIds);
                    String message = h.getString(
                        R.string.backup_export_summary,
                        Integer.valueOf(exported.fields),
                        Integer.valueOf(exported.files),
                        groups
                    );
                    if (exported.systemSkipped) {
                        message += "\n\n" + h.getString(R.string.backup_export_system_skipped);
                    }
                    AlertDialog successDialog = new AlertDialog.Builder(h)
                        .setTitle(R.string.backup_export_success)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, null)
                        .create();
                    CompatDialogChrome.show(successDialog);
                }
            }
        );
    }

    private static void inspectAndSelect(final Home h, final Uri uri) {
        AsyncPool.ioToMain(
            new AsyncPool.Producer<BackupArchive.Preview>() {
                @Override
                public BackupArchive.Preview run() {
                    try {
                        return BackupArchive.inspect(h, uri);
                    } catch (Throwable t) {
                        return null;
                    }
                }
            },
            new AsyncPool.Consumer<BackupArchive.Preview>() {
                @Override
                public void accept(BackupArchive.Preview preview) {
                    if (isHostDestroyed(h)) return;
                    if (preview == null || preview.leaves == null || preview.leaves.isEmpty()) {
                        h.toast(R.string.backup_import_invalid);
                        return;
                    }
                    String hint = h.getString(R.string.backup_restore_hint);
                    if (preview.legacy) {
                        hint += "\n" + h.getString(R.string.backup_legacy_note);
                    }
                    boolean hasSensitive = false;
                    boolean hasSystem = false;
                    for (String leafId : preview.leaves) {
                        BackupLeaf leaf = BackupCatalog.leaves.get(leafId);
                        if (leaf != null) {
                            if (leaf.sensitive) hasSensitive = true;
                            if (leaf.assets != null && leaf.assets.contains(BackupAsset.SYSTEM_WALL)) {
                                hasSystem = true;
                            }
                        }
                    }
                    new BackupTreeDialog(
                        h,
                        h.getString(R.string.backup_restore_select_title),
                        hint,
                        preview.choices,
                        preview.choices,
                        R.string.backup_restore_confirm,
                        hasSensitive,
                        hasSystem,
                        new SelectionCallback() {
                            @Override
                            public void onConfirm(Set<String> chosen) {
                                restoreSelected(h, uri, chosen);
                            }
                        }
                    ).show();
                }
            }
        );
    }

    private static void restoreSelected(final Home h, final Uri uri, final Set<String> chosen) {
        String lang = h.p.getString("lang", "");
        final String previousLanguage = lang != null ? lang : "";
        AsyncPool.ioToMain(
            new AsyncPool.Producer<BackupArchive.RestoreResult>() {
                @Override
                public BackupArchive.RestoreResult run() {
                    try {
                        SharedPreferences privatePrefs = h.getSharedPreferences("weather_private", Context.MODE_PRIVATE);
                        return BackupArchive.restore(h, h.p, privatePrefs, uri, chosen);
                    } catch (Throwable t) {
                        return null;
                    }
                }
            },
            new AsyncPool.Consumer<BackupArchive.RestoreResult>() {
                @Override
                public void accept(BackupArchive.RestoreResult restored) {
                    if (isHostDestroyed(h)) return;
                    if (restored == null) {
                        h.toast(R.string.backup_restore_failed);
                        return;
                    }
                    String groups = groupTitles(h, restored.leaves);
                    String message = h.getString(
                        R.string.backup_restore_summary,
                        Integer.valueOf(restored.fields),
                        Integer.valueOf(restored.files),
                        groups
                    );
                    if (restored.legacy) {
                        message += "\n\n" + h.getString(R.string.backup_restore_legacy);
                    }
                    if (restored.systemFailed) {
                        message += "\n\n" + h.getString(R.string.backup_restore_system_failed);
                    }
                    h.afterRestore(previousLanguage, message);
                }
            }
        );
    }

    private static String groupTitles(Home h, Collection<String> leafIds) {
        HashSet<String> ids = new HashSet<String>();
        if (leafIds != null) ids.addAll(leafIds);
        StringBuilder sb = new StringBuilder();
        List<BackupGroup> groups = BackupCatalog.groups;
        for (int i = 0; i < groups.size(); i++) {
            BackupGroup group = groups.get(i);
            boolean matched = false;
            for (int j = 0; j < group.leaves.size(); j++) {
                if (ids.contains(group.leaves.get(j).id)) {
                    matched = true;
                    break;
                }
            }
            if (matched) {
                if (sb.length() > 0) sb.append(" \u00B7 ");
                sb.append(h.getString(group.title));
            }
        }
        return sb.length() == 0 ? h.getString(R.string.backup_no_modules) : sb.toString();
    }

    private static final class GroupEntry {
        final BackupGroup group;
        final List<BackupLeaf> leaves;

        GroupEntry(BackupGroup group, List<BackupLeaf> leaves) {
            this.group = group;
            this.leaves = leaves;
        }
    }

    /**
     * Full-tree multi-select dialog with parent/child linkage. All available leaves start
     * selected; Select all / Invert / Clear operate on the available set only.
     */
    private static final class BackupTreeDialog extends Dialog {
        private final Home host;
        private final float density;
        private final int ink;
        private final boolean light;
        private final int paper;
        private final int accent;
        private final int muted;
        private final Set<String> available;
        private final LinkedHashSet<String> chosen = new LinkedHashSet<String>();
        private final HashMap<String, CheckBox> leafChecks = new HashMap<String, CheckBox>();
        private final HashMap<String, CheckBox> groupChecks = new HashMap<String, CheckBox>();
        private final HashMap<String, TextView> groupCounts = new HashMap<String, TextView>();
        private final HashMap<String, Runnable> deferredGroups = new HashMap<String, Runnable>();
        private final HashMap<String, TextView> groupArrows = new HashMap<String, TextView>();
        private final HashMap<String, LinearLayout> groupChildren = new HashMap<String, LinearLayout>();
        private final HashMap<String, List<BackupLeaf>> groupLeaves = new HashMap<String, List<BackupLeaf>>();
        private final HashSet<String> expanded = new HashSet<String>();
        private final TextView selectionLabel;

        BackupTreeDialog(
            final Home host,
            String heading,
            String hint,
            final Set<String> available,
            Set<String> initial,
            int confirmLabel,
            boolean showSensitiveNote,
            boolean showSystemNote,
            final SelectionCallback onConfirm
        ) {
            super(host);
            this.host = host;
            this.density = host.getResources().getDisplayMetrics().density;
            Material theme = new Material(host.p, density, host);
            this.ink = theme.ink;
            this.light = ColorMath.calculateLuminance(ink) < 0.4;
            this.paper = light ? 0xFFF7F8FA : 0xFF22252B;
            this.accent = ColorMath.calculateContrast(theme.accent, paper) > 2.1 ? theme.accent : ink;
            this.muted = ColorMath.setAlphaComponent(ink, 158);
            this.available = available;

            for (String id : initial) {
                if (available.contains(id)) chosen.add(id);
            }

            LinkedHashMap<String, ArrayList<String>> choices = new LinkedHashMap<String, ArrayList<String>>();
            for (String id : available) {
                String parent = BackupParts.parent(id);
                ArrayList<String> bucket = choices.get(parent);
                if (bucket == null) {
                    bucket = new ArrayList<String>();
                    choices.put(parent, bucket);
                }
                bucket.add(id);
            }

            ArrayList<GroupEntry> shown = new ArrayList<GroupEntry>();
            List<BackupGroup> catalogGroups = BackupCatalog.groups;
            for (int g = 0; g < catalogGroups.size(); g++) {
                BackupGroup group = catalogGroups.get(g);
                ArrayList<BackupLeaf> leaves = new ArrayList<BackupLeaf>();
                for (int l = 0; l < group.leaves.size(); l++) {
                    BackupLeaf leaf = group.leaves.get(l);
                    ArrayList<String> subIds = choices.get(leaf.id);
                    if (subIds == null) continue;
                    for (int k = 0; k < subIds.size(); k++) {
                        String id = subIds.get(k);
                        if (id.equals(leaf.id)) {
                            leaves.add(leaf);
                        } else {
                            String afterHash = substringAfter(id, '#');
                            String partSec = leaf.id + "#" + substringBefore(afterHash, '.');
                            leaves.add(new BackupLeaf(
                                id, leaf.title, leaf.keys, leaf.assets, leaf.sensitive, partSec
                            ));
                        }
                    }
                }
                if (!leaves.isEmpty()) {
                    shown.add(new GroupEntry(group, leaves));
                }
            }

            requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout root = new LinearLayout(host);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(20), dp(14), dp(20), dp(12));
            GradientDrawable rootBg = new GradientDrawable();
            rootBg.setColor(paper);
            rootBg.setCornerRadius(DialogCorners.radiusPx(host.p, density));
            Compat.setBackground(root, rootBg);

            TextView headingTv = titleText(heading, 22f, true);
            headingTv.setPadding(dp(6), dp(4), dp(6), dp(2));
            root.addView(headingTv);

            TextView hintTv = titleText(hint, 13f, false);
            hintTv.setTextColor(muted);
            hintTv.setPadding(dp(6), dp(2), dp(6), dp(8));
            hintTv.setLineSpacing((float) dp(2), 1f);
            root.addView(hintTv);

            if (showSensitiveNote) {
                TextView sensTv = titleText(host.getString(R.string.backup_sensitive), 12f, false);
                sensTv.setTextColor(accent);
                sensTv.setPadding(dp(6), 0, dp(6), dp(5));
                sensTv.setLineSpacing((float) dp(2), 1f);
                root.addView(sensTv);
            }
            if (showSystemNote) {
                TextView sysTv = titleText(host.getString(R.string.backup_system_wall_note), 12f, false);
                sysTv.setTextColor(muted);
                sysTv.setPadding(dp(6), 0, dp(6), dp(6));
                sysTv.setLineSpacing((float) dp(2), 1f);
                root.addView(sysTv);
            }

            LinearLayout quick = new LinearLayout(host);
            quick.setOrientation(LinearLayout.HORIZONTAL);
            quick.setGravity(Gravity.CENTER_VERTICAL);
            quick.addView(quickButton(R.string.backup_all, new Runnable() {
                @Override
                public void run() {
                    chosen.clear();
                    chosen.addAll(available);
                    sync();
                }
            }), new LinearLayout.LayoutParams(0, dp(46), 1f));
            quick.addView(quickButton(R.string.backup_invert, new Runnable() {
                @Override
                public void run() {
                    LinkedHashSet<String> next = new LinkedHashSet<String>();
                    for (String id : available) {
                        if (!chosen.contains(id)) next.add(id);
                    }
                    chosen.clear();
                    chosen.addAll(next);
                    sync();
                }
            }), new LinearLayout.LayoutParams(0, dp(46), 1f));
            quick.addView(quickButton(R.string.backup_clear, new Runnable() {
                @Override
                public void run() {
                    chosen.clear();
                    sync();
                }
            }), new LinearLayout.LayoutParams(0, dp(46), 1f));
            root.addView(quick);

            selectionLabel = titleText("", 12f, false);
            selectionLabel.setTextColor(muted);
            selectionLabel.setPadding(dp(8), dp(1), dp(8), dp(4));
            root.addView(selectionLabel);

            LinearLayout tree = new LinearLayout(host);
            tree.setOrientation(LinearLayout.VERTICAL);
            tree.setPadding(0, dp(2), 0, dp(8));
            for (int i = 0; i < shown.size(); i++) {
                GroupEntry entry = shown.get(i);
                buildGroup(tree, entry.group.id, host.getString(entry.group.title), entry.leaves);
            }

            ScrollView scroll = new ScrollView(host);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(tree, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ));
            root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ));

            LinearLayout footer = new LinearLayout(host);
            footer.setOrientation(LinearLayout.HORIZONTAL);
            footer.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            footer.addView(actionButton(host.getString(android.R.string.cancel), false, new Runnable() {
                @Override
                public void run() {
                    dismiss();
                }
            }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
            footer.addView(actionButton(host.getString(confirmLabel), true, new Runnable() {
                @Override
                public void run() {
                    if (chosen.isEmpty()) {
                        Toast.makeText(host, R.string.backup_none_selected, Toast.LENGTH_SHORT).show();
                    } else {
                        LinkedHashSet<String> result = new LinkedHashSet<String>(chosen);
                        dismiss();
                        if (onConfirm != null) onConfirm.onConfirm(result);
                    }
                }
            }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
            root.addView(footer);

            setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));
            Window w = getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                if (Build.VERSION.SDK_INT >= 14) {
                    Compat.setDimAmount(w, 0.36f);
                } else {
                    WindowManager.LayoutParams lp = w.getAttributes();
                    lp.dimAmount = 0.36f;
                    w.setAttributes(lp);
                }
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                w.setGravity(Gravity.CENTER);
            }
            sync();
        }

        private int dp(int n) {
            return (int) (n * density + 0.5f);
        }

        @Override
        public void show() {
            boolean hideStatus = host.p.getBoolean("status", true);
            boolean hideNav = host.p.getBoolean("nav", true);
            Window w = getWindow();
            if (w != null && (hideStatus || hideNav)) {
                w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
                Compat.applySystemBars(w, hideStatus, hideNav);
            }
            super.show();
            CompatDialogChrome.applyWindowFix(this);
            if (w != null && (hideStatus || hideNav)) {
                Compat.applySystemBars(w, hideStatus, hideNav);
                w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            }
            DisplayMetrics dm = host.getResources().getDisplayMetrics();
            int width = Math.min(dp(760), (int) (dm.widthPixels * 0.94f));
            int height = Math.min(dp(780), (int) (dm.heightPixels * 0.90f));
            if (w != null) {
                w.setLayout(width, height);
            }
            CompatDialogChrome.applyWindowFix(this);
        }

        private TextView titleText(String value, float size, boolean bold) {
            TextView tv = new TextView(host);
            tv.setText(value);
            tv.setTextSize(size);
            tv.setTextColor(ink);
            tv.setTypeface(bold ? Typeface.create(FontManager.current, Typeface.BOLD) : FontManager.current);
            tv.setGravity(Gravity.CENTER_VERTICAL);
            return tv;
        }

        private TextView quickButton(int labelRes, final Runnable click) {
            TextView tv = new TextView(host);
            tv.setText(host.getString(labelRes));
            tv.setTextSize(14f);
            tv.setTextColor(accent);
            tv.setTypeface(FontManager.current);
            tv.setGravity(Gravity.CENTER);
            tv.setClickable(true);
            tv.setFocusable(true);
            tv.setMinHeight(dp(46));
            tv.setPadding(dp(6), 0, dp(6), 0);
            Compat.setBackground(
                tv,
                Compat.createSelectableBg(Color.TRANSPARENT, ColorMath.setAlphaComponent(accent, 44), (float) dp(10))
            );
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (click != null) click.run();
                }
            });
            return tv;
        }

        private Button actionButton(String label, boolean primary, final Runnable click) {
            Button btn = (Build.VERSION.SDK_INT >= 11)
                ? new Button(host, null, android.R.attr.borderlessButtonStyle)
                : new Button(host);
            btn.setText(label);
            Compat.setAllCaps(btn, false);
            btn.setTypeface(FontManager.current);
            btn.setTextSize(15f);
            btn.setTextColor(primary ? accent : ink);
            btn.setMinHeight(dp(48));
            btn.setPadding(dp(16), 0, dp(16), 0);
            Compat.setBackground(
                btn,
                Compat.createSelectableBg(
                    Color.TRANSPARENT,
                    ColorMath.setAlphaComponent(primary ? accent : ink, 36),
                    (float) dp(10)
                )
            );
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (click != null) click.run();
                }
            });
            return btn;
        }

        private void buildGroup(LinearLayout parent, final String id, String title, final List<BackupLeaf> leaves) {
            groupLeaves.put(id, leaves);

            LinearLayout header = new LinearLayout(host);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setMinimumHeight(dp(48));
            header.setPadding(dp(2), dp(2), dp(4), dp(2));

            TextView arrow = new TextView(host);
            arrow.setText("\u25B8");
            arrow.setTextSize(18f);
            arrow.setTextColor(accent);
            arrow.setTypeface(FontManager.current);
            arrow.setGravity(Gravity.CENTER);
            arrow.setClickable(true);
            arrow.setFocusable(true);
            arrow.setMinWidth(dp(36));
            arrow.setMinHeight(dp(48));
            arrow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleGroup(id);
                }
            });
            groupArrows.put(id, arrow);

            final CheckBox check = createCheckBox(title);
            groupChecks.put(id, check);
            check.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean on = check.isChecked();
                    for (int i = 0; i < leaves.size(); i++) {
                        String leafId = leaves.get(i).id;
                        if (on) chosen.add(leafId);
                        else chosen.remove(leafId);
                    }
                    sync();
                }
            });

            TextView label = titleText(title, 15f, true);
            label.setPadding(dp(6), 0, dp(4), 0);
            label.setClickable(true);
            label.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleGroup(id);
                }
            });

            TextView count = titleText("", 12f, false);
            count.setTextColor(muted);
            count.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            count.setMinWidth(dp(44));
            groupCounts.put(id, count);

            header.addView(arrow);
            header.addView(check);
            header.addView(label, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ));
            header.addView(count);
            parent.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ));

            final LinearLayout child = new LinearLayout(host);
            child.setOrientation(LinearLayout.VERTICAL);
            child.setVisibility(View.GONE);

            // A compact header is enough until this branch is first opened.
            deferredGroups.put(id, new Runnable() {
                @Override
                public void run() {
                    LinkedHashMap<String, ArrayList<BackupLeaf>> sections =
                        new LinkedHashMap<String, ArrayList<BackupLeaf>>();
                    for (int i = 0; i < leaves.size(); i++) {
                        BackupLeaf leaf = leaves.get(i);
                        ArrayList<BackupLeaf> list = sections.get(leaf.section);
                        if (list == null) {
                            list = new ArrayList<BackupLeaf>();
                            sections.put(leaf.section, list);
                        }
                        list.add(leaf);
                    }
                    HashSet<String> rendered = new HashSet<String>();
                    for (int i = 0; i < leaves.size(); i++) {
                        final BackupLeaf leaf = leaves.get(i);
                        String family = leaf.section;
                        if (family != null) {
                            if (rendered.add(family)) {
                                String name = host.getString(leaf.title);
                                String sub;
                                if (family.endsWith("#edge")) {
                                    String singleKey = leaf.keys.get(0);
                                    sub = name + " \u00B7 " + substringAfterLast(singleKey, '.');
                                } else if (family.endsWith("#item")) {
                                    sub = name;
                                } else if (family.indexOf('#') >= 0) {
                                    int idx = 0;
                                    try {
                                        idx = Integer.parseInt(substringAfter(family, '#'));
                                    } catch (NumberFormatException ignored) {}
                                    sub = name + " \u00B7 " + (idx + 1);
                                } else if (family.indexOf('/') >= 0) {
                                    sub = name + " \u00B7 " + substringAfter(substringAfter(family, '/'), '.');
                                } else {
                                    sub = name;
                                }
                                ArrayList<BackupLeaf> groupList = sections.get(family);
                                ArrayList<BackupLeaf> stripped = new ArrayList<BackupLeaf>(groupList.size());
                                for (int j = 0; j < groupList.size(); j++) {
                                    BackupLeaf src = groupList.get(j);
                                    stripped.add(new BackupLeaf(
                                        src.id, src.title, src.keys, src.assets, src.sensitive, null
                                    ));
                                }
                                buildGroup(child, family, sub, stripped);
                            }
                            continue;
                        }

                        LinearLayout row = new LinearLayout(host);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setMinimumHeight(dp(44));
                        row.setPadding(dp(36), 0, dp(4), 0);

                        String baseTitle;
                        if (leaf.id.indexOf("#item.") >= 0) {
                            baseTitle = substringAfter(leaf.id, "#item.");
                        } else if (leaf.id.indexOf('#') >= 0) {
                            baseTitle = fieldName(substringAfterLast(leaf.id, '.'));
                        } else if (leaf.id.indexOf('/') >= 0) {
                            baseTitle = fieldName(leaf.keys.get(0));
                        } else {
                            baseTitle = host.getString(leaf.title);
                        }
                        String leafTitle = leaf.sensitive
                            ? (baseTitle + "  \u00B7  " + host.getString(R.string.backup_sensitive_short))
                            : baseTitle;

                        final CheckBox box = createCheckBox(leafTitle);
                        leafChecks.put(leaf.id, box);

                        TextView leafLabel = titleText(leafTitle, 14f, false);
                        leafLabel.setTextColor(leaf.sensitive ? accent : ink);
                        leafLabel.setPadding(dp(6), 0, dp(6), 0);
                        leafLabel.setLineSpacing((float) dp(1), 1f);
                        leafLabel.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                box.performClick();
                            }
                        });

                        box.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                if (box.isChecked()) chosen.add(leaf.id);
                                else chosen.remove(leaf.id);
                                sync();
                            }
                        });

                        row.addView(box);
                        row.addView(leafLabel, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                        ));
                        child.addView(row, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ));
                    }
                }
            });

            groupChildren.put(id, child);
            parent.addView(child, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ));
        }

        private String fieldName(String key) {
            String tail = substringAfterLast(key, '.');
            int caption = 0;
            if ("pattern".equals(tail)) caption = R.string.widget_clock_pattern;
            else if ("size".equals(tail)) caption = R.string.widget_clock_size;
            else if ("weight".equals(tail)) caption = R.string.widget_clock_weight;
            else if ("align".equals(tail)) caption = R.string.widget_clock_align;
            else if ("spacing".equals(tail)) caption = R.string.widget_clock_space;
            else if ("opacity".equals(tail)) caption = R.string.widget_clock_opacity;
            else if ("accent".equals(tail)) caption = R.string.widget_clock_accent;
            else if ("visible".equals(tail)) caption = R.string.widget_clock_visible;
            else if ("family".equals(tail)) caption = R.string.widget_clock_family;
            else if ("direction".equals(tail)) caption = R.string.widget_clock_direction;
            else if ("language".equals(tail)) caption = R.string.widget_clock_language;
            else if ("width".equals(tail)) caption = R.string.widget_clock_width;
            else if ("yearSide".equals(tail)) caption = R.string.widget_clock_year_side;
            else if ("leading".equals(tail)) caption = R.string.widget_clock_leading;
            else if ("literal".equals(tail)) caption = R.string.widget_clock_literal;
            else if ("metric".equals(tail)) caption = R.string.clock_metrics_kind;
            else if ("metricDisplay".equals(tail)) caption = R.string.clock_metrics_display;
            else if ("ringWidth".equals(tail)) caption = R.string.clock_metrics_ring_width;
            else if ("x".equals(tail) || "fineX".equals(tail)) caption = R.string.widget_clock_x;
            else if ("y".equals(tail) || "fineY".equals(tail)) caption = R.string.widget_clock_y;
            else if ("top".equals(tail)) caption = R.string.z_top;
            else if ("bottom".equals(tail)) caption = R.string.z_bottom;
            else if ("left".equals(tail)) caption = R.string.z_left;
            else if ("right".equals(tail)) caption = R.string.z_right;
            else if ("dx".equals(tail)) caption = R.string.cal_offset_x;
            else if ("dy".equals(tail)) caption = R.string.cal_offset_y;
            else if ("icon".equals(tail)) caption = R.string.v_size;
            else if ("label".equals(tail)) caption = R.string.v_label;
            else if ("showTitle".equals(tail)) caption = R.string.ctrl_music_text;
            else if ("wall".equals(tail)) caption = R.string.v_flat;
            else if ("dynamicWall".equals(tail)) caption = R.string.v_dynamic;
            else if ("darkMode".equals(tail)) caption = R.string.v_dark_mode;
            else if ("wallDim".equals(tail)) caption = R.string.v_wall_dim;
            else if ("enabled".equals(tail)) caption = R.string.lock_screen_title;

            String field = key;
            if (field.startsWith("wp:")) field = field.substring(3);
            if (field.startsWith("widgets.")) field = field.substring(8);
            if (field.startsWith("lockscreen.")) field = field.substring(11);
            if (caption == 0) {
                return field.replace(".", " \u203A ");
            }
            return host.getString(caption) + "  \u00B7  " + field;
        }

        private CheckBox createCheckBox(String description) {
            StyledCheckBox box = new StyledCheckBox(host, accent, density);
            box.setContentDescription(description);
            box.setMinimumWidth(dp(40));
            box.setMinimumHeight(dp(40));
            box.setPadding(dp(4), 0, dp(4), 0);
            return box;
        }

        private void toggleGroup(String id) {
            boolean willExpand = expanded.add(id);
            if (willExpand) {
                Runnable build = deferredGroups.remove(id);
                if (build != null) build.run();
                sync();
            } else {
                expanded.remove(id);
            }
            LinearLayout child = groupChildren.get(id);
            if (child != null) child.setVisibility(willExpand ? View.VISIBLE : View.GONE);
            TextView arrow = groupArrows.get(id);
            if (arrow != null) {
                arrow.setText(willExpand ? "\u25BE" : "\u25B8");
                arrow.setContentDescription(
                    host.getString(willExpand ? R.string.backup_collapse : R.string.backup_expand)
                );
            }
        }

        private void sync() {
            for (HashMap.Entry<String, List<BackupLeaf>> entry : groupLeaves.entrySet()) {
                String id = entry.getKey();
                List<BackupLeaf> leaves = entry.getValue();
                int selected = 0;
                for (int i = 0; i < leaves.size(); i++) {
                    if (chosen.contains(leaves.get(i).id)) selected++;
                }
                CheckBox gBox = groupChecks.get(id);
                if (gBox != null) gBox.setChecked(selected == leaves.size() && !leaves.isEmpty());
                TextView gCount = groupCounts.get(id);
                if (gCount != null) gCount.setText(selected + "/" + leaves.size());
            }
            for (HashMap.Entry<String, CheckBox> entry : leafChecks.entrySet()) {
                entry.getValue().setChecked(chosen.contains(entry.getKey()));
            }
            selectionLabel.setText(host.getString(
                R.string.backup_selected_count,
                Integer.valueOf(chosen.size()),
                Integer.valueOf(available.size())
            ));
        }

        private static String substringAfter(String s, char delimiter) {
            int idx = s.indexOf(delimiter);
            return idx >= 0 ? s.substring(idx + 1) : s;
        }

        private static String substringAfter(String s, String delimiter) {
            int idx = s.indexOf(delimiter);
            return idx >= 0 ? s.substring(idx + delimiter.length()) : s;
        }

        private static String substringBefore(String s, char delimiter) {
            int idx = s.indexOf(delimiter);
            return idx >= 0 ? s.substring(0, idx) : s;
        }

        private static String substringAfterLast(String s, char delimiter) {
            int idx = s.lastIndexOf(delimiter);
            return idx >= 0 ? s.substring(idx + 1) : s;
        }
    }

    /** API 1-19 pure CheckBox with crisp rounded checkmark box tinted in accent. */
    private static final class StyledCheckBox extends CheckBox {
        private final CheckBoxDrawable mark;

        StyledCheckBox(Context ctx, int accent, float density) {
            super(ctx);
            this.mark = new CheckBoxDrawable(this, accent, density);
            setButtonDrawable(mark);
        }

        @Override
        public void setChecked(boolean checked) {
            super.setChecked(checked);
            if (mark != null) mark.invalidateSelf();
        }
    }

    private static final class CheckBoxDrawable extends Drawable {
        private final CheckBox owner;
        private final int accent;
        private final int checkColor;
        private final float density;
        private final int sizePx;
        private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF boxRect = new RectF();
        private final Path checkPath = new Path();

        CheckBoxDrawable(CheckBox owner, int accent, float density) {
            this.owner = owner;
            this.accent = accent;
            this.checkColor = ColorMath.calculateLuminance(accent) > 0.55 ? 0xFF15171A : Color.WHITE;
            this.density = density;
            this.sizePx = Math.round(22f * density);

            boxPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(Math.max(1.5f, 1.8f * density));
            strokePaint.setColor(0xFF969CA5);
            checkPaint.setStyle(Paint.Style.STROKE);
            checkPaint.setStrokeCap(Paint.Cap.ROUND);
            checkPaint.setStrokeJoin(Paint.Join.ROUND);
            checkPaint.setStrokeWidth(Math.max(2f, 2.2f * density));
            checkPaint.setColor(checkColor);
        }

        @Override
        public int getIntrinsicWidth() {
            return sizePx;
        }

        @Override
        public int getIntrinsicHeight() {
            return sizePx;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float side = Math.min(b.width(), b.height()) - 3f * density;
            if (side <= 0f) return;
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float half = side * 0.5f;
            float r = 4f * density;
            boxRect.set(cx - half, cy - half, cx + half, cy + half);
            if (owner.isChecked()) {
                boxPaint.setColor(accent);
                canvas.drawRoundRect(boxRect, r, r, boxPaint);
                checkPath.rewind();
                checkPath.moveTo(cx - side * 0.25f, cy + side * 0.02f);
                checkPath.lineTo(cx - side * 0.06f, cy + side * 0.22f);
                checkPath.lineTo(cx + side * 0.27f, cy - side * 0.18f);
                canvas.drawPath(checkPath, checkPaint);
            } else {
                canvas.drawRoundRect(boxRect, r, r, strokePaint);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            boxPaint.setAlpha(alpha);
            strokePaint.setAlpha(alpha);
            checkPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            boxPaint.setColorFilter(cf);
            strokePaint.setColorFilter(cf);
            checkPaint.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
