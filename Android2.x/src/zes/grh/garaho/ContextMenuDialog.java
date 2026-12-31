package zes.grh.garaho;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import zes.grh.compat.ColorMath;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.theme.FontManager;

/**
 * Pure-Java API 4+ Vertical-List Keypad Context Menu.
 * Includes anti-bleedthrough (ignores stray ACTION_UP without fresh DOWN),
 * 1-9 direct numeric shortcuts, destructive confirmation prompt, and CompatDialogChrome.
 */
public final class ContextMenuDialog {
    public static final class Item {
        public final String label;
        public final boolean destructive;
        public final String confirmPrompt;
        public final Runnable action;
        public Item(String label, boolean destructive, String confirmPrompt, Runnable action) {
            this.label = label; this.destructive = destructive;
            this.confirmPrompt = confirmPrompt; this.action = action;
        }
    }

    private final Activity activity;
    private final GarahoKey.KeyConfig keyConfig;
    private final String title;
    private final int surfaceColor, inkColor, accentColor;
    private final Runnable onDismiss;
    private final List<Item> items = new ArrayList<Item>();
    private final List<TextView> rowViews = new ArrayList<TextView>();
    private int selectedIdx = 0;
    private boolean sawDown = false;
    private ScrollView scrollView;

    public ContextMenuDialog(Activity activity, GarahoKey.KeyConfig keyConfig, String title,
                             int surfaceColor, int inkColor, int accentColor, Runnable onDismiss) {
        this.activity = activity;
        this.keyConfig = keyConfig;
        this.title = title;
        this.surfaceColor = surfaceColor;
        this.inkColor = inkColor;
        this.accentColor = accentColor;
        this.onDismiss = onDismiss;
    }

    public ContextMenuDialog add(String label, Runnable action) {
        items.add(new Item(label, false, null, action));
        return this;
    }

    public ContextMenuDialog add(String label, boolean destructive, String confirmPrompt, Runnable action) {
        items.add(new Item(label, destructive, confirmPrompt, action));
        return this;
    }

    public void show() {
        if (items.isEmpty()) return;
        final float d = activity.getResources().getDisplayMetrics().density;
        final Dialog dlg = new Dialog(activity) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    sawDown = true;
                    if (key == GarahoKey.DPAD_UP) {
                        selectedIdx = (selectedIdx - 1 + items.size()) % items.size();
                        syncHighlight();
                        return true;
                    }
                    if (key == GarahoKey.DPAD_DOWN) {
                        selectedIdx = (selectedIdx + 1) % items.size();
                        syncHighlight();
                        return true;
                    }
                    if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) {
                        dismiss();
                        return true;
                    }
                    if (key == GarahoKey.OK) return true;
                    int digit = key.digitValue();
                    if (digit >= 1 && digit <= 9 && (digit - 1) < items.size()) {
                        selectedIdx = digit - 1;
                        syncHighlight();
                        triggerItem(this, items.get(selectedIdx));
                        return true;
                    }
                    return false;
                }
                if (!sawDown) return true;
                if (event.getAction() == KeyEvent.ACTION_UP && key == GarahoKey.OK) {
                    triggerItem(this, items.get(selectedIdx));
                    return true;
                }
                return false;
            }
        };
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(surfaceColor);

        TextView head = new TextView(activity);
        head.setText(title);
        head.setTextSize(15f);
        head.setTextColor(accentColor);
        head.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        int p10 = Math.round(10 * d);
        head.setPadding(p10, p10, p10, Math.round(8 * d));
        head.setBackgroundColor(ColorMath.setAlpha(inkColor, 18));
        root.addView(head, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout listBox = new LinearLayout(activity);
        listBox.setOrientation(LinearLayout.VERTICAL);
        rowViews.clear();
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            final Item it = items.get(i);
            TextView tv = new TextView(activity);
            String num = i < 9 ? ((i + 1) + ". ") : "· ";
            tv.setText(num + it.label);
            tv.setTextSize(13.5f);
            tv.setTypeface(FontManager.current);
            tv.setTextColor(it.destructive ? 0xFFDC2626 : inkColor);
            tv.setPadding(p10, Math.round(9 * d), p10, Math.round(9 * d));
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    selectedIdx = idx;
                    syncHighlight();
                    triggerItem(dlg, it);
                }
            });
            rowViews.add(tv);
            listBox.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        }

        scrollView = new ScrollView(activity);
        scrollView.addView(listBox, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1f));

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            int maxW = (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.92f);
            dlg.getWindow().setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface dIf) {
                if (onDismiss != null) onDismiss.run();
            }
        });
        syncHighlight();
        CompatDialogChrome.show(dlg);
    }

    private void syncHighlight() {
        for (int i = 0; i < rowViews.size(); i++) {
            rowViews.get(i).setBackgroundColor(i == selectedIdx ? ColorMath.setAlpha(accentColor, 62) : Color.TRANSPARENT);
        }
        if (scrollView != null && selectedIdx >= 0 && selectedIdx < rowViews.size()) {
            final View v = rowViews.get(selectedIdx);
            scrollView.post(new Runnable() {
                @Override public void run() {
                    if (v.getTop() < scrollView.getScrollY()) scrollView.scrollTo(0, v.getTop());
                    else if (v.getBottom() > scrollView.getScrollY() + scrollView.getHeight()) {
                        scrollView.scrollTo(0, Math.max(0, v.getBottom() - scrollView.getHeight()));
                    }
                }
            });
        }
    }

    private void triggerItem(final Dialog dlg, final Item item) {
        dlg.dismiss();
        if (item.confirmPrompt != null && item.confirmPrompt.length() > 0) {
            ContextMenuDialog confirm = new ContextMenuDialog(activity, keyConfig, item.confirmPrompt,
                surfaceColor, inkColor, accentColor, null);
            confirm.add("Cancel / 取消", new Runnable() { @Override public void run() {} });
            confirm.add("Confirm / 确认", true, null, item.action);
            confirm.show();
        } else if (item.action != null) {
            item.action.run();
        }
    }
}
