package zes.grh.compat;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Environment;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;

/**
 * Pure-Java in-app file browser dialog (API 4-19) replacing Android SAF
 * (ACTION_OPEN_DOCUMENT / ACTION_CREATE_DOCUMENT) so backup export/import,
 * custom font, custom icon, and wallpaper picking work cleanly across 4.x, 2.x, and 1.x.
 */
public final class CompatFilePicker {
    public interface FileCallback {
        void onPicked(File file);
    }

    private CompatFilePicker() {}

    public static void pickFile(
            final Context ctx,
            final String title,
            final File startDir,
            final String[] extensions,
            final FileCallback callback
    ) {
        final File[] currentDir = new File[]{ resolveStartDir(ctx, startDir) };
        final ArrayList<File> entries = new ArrayList<File>();
        final ArrayList<String> labels = new ArrayList<String>();

        final LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(12f * ctx.getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad / 2, pad, pad / 2);

        final TextView pathView = new TextView(ctx);
        pathView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        pathView.setSingleLine(true);
        pathView.setEllipsize(TextUtils.TruncateAt.START);
        pathView.setPadding(0, 0, 0, pad / 2);
        root.addView(pathView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final ListView listView = new ListView(ctx);
        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(ctx, android.R.layout.simple_list_item_1, labels);
        listView.setAdapter(adapter);
        int listHeight = Math.round(320f * ctx.getResources().getDisplayMetrics().density);
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, listHeight));

        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                entries.clear();
                labels.clear();
                File dir = currentDir[0];
                pathView.setText(dir.getAbsolutePath());
                File parent = dir.getParentFile();
                if (parent != null && parent.canRead()) {
                    entries.add(parent);
                    labels.add("../");
                }
                File[] children = dir.listFiles();
                ArrayList<File> dirs = new ArrayList<File>();
                ArrayList<File> files = new ArrayList<File>();
                if (children != null) {
                    for (int i = 0; i < children.length; i++) {
                        File f = children[i];
                        if (f == null || f.getName().startsWith(".")) continue;
                        if (f.isDirectory()) {
                            dirs.add(f);
                        } else if (matchesExt(f.getName(), extensions)) {
                            files.add(f);
                        }
                    }
                }
                Comparator<File> byName = new Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return a.getName().compareToIgnoreCase(b.getName());
                    }
                };
                Collections.sort(dirs, byName);
                Collections.sort(files, byName);
                for (int i = 0; i < dirs.size(); i++) {
                    entries.add(dirs.get(i));
                    labels.add("[DIR] " + dirs.get(i).getName());
                }
                for (int i = 0; i < files.size(); i++) {
                    entries.add(files.get(i));
                    labels.add(files.get(i).getName());
                }
                if (dirs.isEmpty() && files.isEmpty()) {
                    entries.add(null);
                    labels.add("(empty)");
                }
                adapter.notifyDataSetChanged();
            }
        };
        refresh.run();

        final AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= entries.size()) return;
                File target = entries.get(position);
                if (target == null) return;
                if (target.isDirectory()) {
                    currentDir[0] = target;
                    refresh.run();
                } else {
                    dialog.dismiss();
                    if (callback != null) callback.onPicked(target);
                }
            }
        });
        CompatDialogChrome.show(dialog);
    }

    public static void pickSaveFile(
            final Context ctx,
            final String title,
            final File defaultDir,
            final String defaultName,
            final FileCallback callback
    ) {
        final File dir = resolveStartDir(ctx, defaultDir);
        final LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16f * ctx.getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad / 2, pad, pad / 2);

        TextView folderLabel = new TextView(ctx);
        folderLabel.setText(dir.getAbsolutePath());
        folderLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        folderLabel.setGravity(Gravity.LEFT);
        root.addView(folderLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText nameInput = new EditText(ctx);
        nameInput.setSingleLine(true);
        nameInput.setText(defaultName != null ? defaultName : "backup.vhlbackup");
        root.addView(nameInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog saveDialog = new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String raw = nameInput.getText() != null ? nameInput.getText().toString().trim() : "";
                        if (raw.length() == 0) raw = defaultName != null ? defaultName : "backup.vhlbackup";
                        raw = raw.replace('/', '_').replace('\\', '_');
                        if (!dir.exists()) dir.mkdirs();
                        if (callback != null) callback.onPicked(new File(dir, raw));
                    }
                })
                .create();
        CompatDialogChrome.show(saveDialog);
    }

    private static File resolveStartDir(Context ctx, File requested) {
        if (requested != null && requested.exists() && requested.isDirectory() && requested.canRead()) {
            return requested;
        }
        File backup = Compat.backupDir(ctx);
        if (backup != null && backup.exists() && backup.canRead()) return backup;
        try {
            File ext = Environment.getExternalStorageDirectory();
            if (ext != null && ext.exists() && ext.canRead()) return ext;
        } catch (Throwable ignored) {}
        return ctx.getFilesDir();
    }

    private static boolean matchesExt(String name, String[] extensions) {
        if (extensions == null || extensions.length == 0) return true;
        String lower = name.toLowerCase(Locale.US);
        for (int i = 0; i < extensions.length; i++) {
            String ext = extensions[i];
            if (ext == null || ext.length() == 0 || "*".equals(ext)) return true;
            if (lower.endsWith(ext.toLowerCase(Locale.US))) return true;
        }
        return false;
    }
}
