package zes.grh.ui.settings;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BulletSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import zes.grh.BuildConfig;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.Home;

/**
 * Collapsible, scrollable reading pages in the same theme, accent and typeface as every other Panel.
 * Text lives in the guide.xml resource files so the page follows the in-app language immediately.
 */
public final class Guide {
    private static final Runnable NO_RESIZE = new Runnable() {
        @Override
        public void run() {}
    };

    private Guide() {}

    public static void showGuide(Home h) {
        showManual(
            h, R.string.z_guide, R.string.guide_lead, R.array.guide_titles, R.array.guide_bodies
        );
    }

    public static void showOverview(Home h) {
        showManual(
            h, R.string.z_overview, R.string.overview_lead, R.array.overview_titles, R.array.overview_bodies
        );
    }

    /** Manual/overview content reusable inline in the settings right column. */
    public static void guideBody(
        final Panel panel,
        final Home h,
        int titleRes,
        int leadRes,
        int titlesRes,
        int bodiesRes
    ) {
        String[] titles = h.getResources().getStringArray(titlesRes);
        String[] bodies = h.getResources().getStringArray(bodiesRes);
        int count = Math.min(titles.length, bodies.length);
        TextView lead = panel.text(h.getString(leadRes), 15f);
        Compat.setViewAlpha(lead, 0.86f);
        lead.setLineSpacing((float) panel.dp(3), 1f);
        lead.setPadding(panel.dp(10), panel.dp(6), panel.dp(10), panel.dp(12));
        for (int index = 0; index < count; index++) {
            chapter(panel, index, titles[index], bodies[index], index == 0, NO_RESIZE);
        }
        TextView footer = panel.note(h.getString(R.string.guide_footer, BuildConfig.VERSION_NAME));
        footer.setPadding(panel.dp(12), panel.dp(14), panel.dp(12), panel.dp(4));
    }

    private static void showManual(
        final Home h,
        int titleRes,
        int leadRes,
        int titlesRes,
        int bodiesRes
    ) {
        final Panel panel = new Panel(h, h.getString(titleRes));
        panel.noDraft();
        String[] titles = h.getResources().getStringArray(titlesRes);
        String[] bodies = h.getResources().getStringArray(bodiesRes);
        int count = Math.min(titles.length, bodies.length);
        DisplayMetrics metrics = h.getResources().getDisplayMetrics();
        final int width = Math.min(panel.dp(520), (int) (metrics.widthPixels * 0.93f));
        final int maxHeight = (int) (metrics.heightPixels * 0.90f);

        // Grow or shrink the dialog with its content, up to the same 90% limit as Panel.show().
        final Runnable fit = new Runnable() {
            @Override
            public void run() {
                if (!panel.isShowing()) return;
                panel.column().measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                );
                Window window = panel.getWindow();
                if (window != null) {
                    window.setLayout(
                        width,
                        Math.min(panel.column().getMeasuredHeight() + panel.dp(2), maxHeight)
                    );
                }
            }
        };

        TextView lead = panel.text(h.getString(leadRes), 15f);
        Compat.setViewAlpha(lead, 0.86f);
        lead.setLineSpacing((float) panel.dp(3), 1f);
        lead.setPadding(panel.dp(10), panel.dp(6), panel.dp(10), panel.dp(12));
        for (int index = 0; index < count; index++) {
            chapter(panel, index, titles[index], bodies[index], index == 0, fit);
        }
        TextView footer = panel.note(h.getString(R.string.guide_footer, BuildConfig.VERSION_NAME));
        footer.setPadding(panel.dp(12), panel.dp(14), panel.dp(12), panel.dp(4));
        panel.show();
        fit.run();
    }

    private static void chapter(
        final Panel panel,
        int index,
        final String title,
        String source,
        boolean initiallyOpen,
        final Runnable resize
    ) {
        final Home h = panel.home;
        final int accent = panel.accent;
        final int ink = panel.ink;
        final boolean light = panel.light;

        final LinearLayout card = new LinearLayout(h);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(light ? Color.WHITE : 0xFF2B2E35);
        cardBg.setCornerRadius((float) panel.dp(14));
        Compat.setBackground(card, cardBg);

        final LinearLayout header = new LinearLayout(h);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(panel.dp(60));
        header.setPadding(panel.dp(12), panel.dp(4), panel.dp(10), panel.dp(4));
        header.setClickable(true);
        header.setFocusable(true);
        Compat.setBackground(header, Compat.createSelectableBg(
            Color.TRANSPARENT,
            ColorMath.setAlphaComponent(accent, 0x30),
            (float) panel.dp(14)
        ));

        final TextView number = new TextView(h);
        number.setText(String.format(Locale.US, "%02d", index + 1));
        number.setTextSize(13f);
        number.setTextColor(accent);
        number.setTypeface(FontManager.current, Typeface.BOLD);
        number.setGravity(Gravity.CENTER_VERTICAL);
        number.setPadding(0, 0, panel.dp(8), 0);
        hideFromAccessibility(number);

        final TextView titleView = new TextView(h);
        titleView.setText(title);
        titleView.setTextSize(17f);
        titleView.setTextColor(ink);
        titleView.setTypeface(FontManager.current, Typeface.BOLD);
        titleView.setLineSpacing((float) panel.dp(2), 1f);
        titleView.setPadding(0, panel.dp(9), panel.dp(8), panel.dp(9));
        hideFromAccessibility(titleView);

        final TextView state = new TextView(h);
        state.setTextSize(12f);
        state.setTextColor(accent);
        state.setTypeface(FontManager.current);
        state.setGravity(Gravity.CENTER_VERTICAL);
        hideFromAccessibility(state);

        final TextView indicator = new TextView(h);
        indicator.setTextSize(18f);
        indicator.setTextColor(accent);
        indicator.setTypeface(FontManager.current);
        indicator.setGravity(Gravity.CENTER);
        hideFromAccessibility(indicator);
        GradientDrawable indicatorBg = new GradientDrawable();
        indicatorBg.setShape(GradientDrawable.OVAL);
        indicatorBg.setColor(ColorMath.setAlphaComponent(accent, 0x24));
        Compat.setBackground(indicator, indicatorBg);

        final LinearLayout trailing = new LinearLayout(h);
        trailing.setOrientation(LinearLayout.HORIZONTAL);
        trailing.setGravity(Gravity.CENTER_VERTICAL);
        trailing.addView(state);
        LinearLayout.LayoutParams indicatorLp = new LinearLayout.LayoutParams(panel.dp(30), panel.dp(30));
        Compat.setMarginStart(indicatorLp, panel.dp(8));
        trailing.addView(indicator, indicatorLp);

        header.addView(number, new LinearLayout.LayoutParams(panel.dp(34), ViewGroup.LayoutParams.WRAP_CONTENT));
        header.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(trailing, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        final TextView body = chapterBody(panel, source);
        card.addView(header, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        card.addView(body, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        final boolean[] open = new boolean[]{ initiallyOpen };
        final Runnable paintState = new Runnable() {
            @Override
            public void run() {
                body.setVisibility(open[0] ? View.VISIBLE : View.GONE);
                String stateText = h.getString(open[0] ? R.string.guide_state_open : R.string.guide_state_closed);
                state.setText(stateText);
                indicator.setText(open[0] ? "\u2212" : "+");
                String action = h.getString(open[0] ? R.string.guide_collapse_action : R.string.guide_expand_action);
                header.setContentDescription(h.getString(R.string.guide_a11y, title, stateText, action));
            }
        };
        paintState.run();
        setAccessibilityHeading(header);
        header.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open[0] = !open[0];
                paintState.run();
                if (resize != null) resize.run();
            }
        });
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        cardLp.setMargins(0, panel.dp(4), 0, panel.dp(6));
        panel.column().addView(card, cardLp);
    }

    /** Turns the small markup used in guide bodies into headings and bullet paragraphs. */
    private static TextView chapterBody(final Panel panel, String source) {
        final Home h = panel.home;
        final int accent = panel.accent;
        final int ink = panel.ink;
        SpannableStringBuilder out = new SpannableStringBuilder();
        boolean first = true;
        String[] blocks = source.split("\\n\\s*\\n");
        for (int b = 0; b < blocks.length; b++) {
            String text = trim(blocks[b]);
            if (text.length() == 0) continue;
            if (!first) out.append('\n');
            first = false;
            if (text.startsWith("## ")) {
                int start = out.length();
                out.append(text.substring(3));
                out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(accent), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(1.06f), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.append('\n');
            } else if (text.startsWith("- ")) {
                String[] rawItems = text.split("\n");
                List<String> items = new ArrayList<String>();
                for (int i = 0; i < rawItems.length; i++) {
                    String item = trim(rawItems[i]);
                    if (item.length() > 0) items.add(item);
                }
                for (int i = 0; i < items.size(); i++) {
                    if (i > 0) out.append('\n');
                    int start = out.length();
                    out.append(trim(stripPrefix(items.get(i), "- ")));
                    out.setSpan(new BulletSpan(panel.dp(8)), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                out.append('\n');
            } else if (text.startsWith("! ")) {
                int start = out.length();
                out.append(text.substring(2));
                out.setSpan(
                    new ForegroundColorSpan(ColorMath.setAlphaComponent(ink, 0xC0)),
                    start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
                out.append('\n');
            } else {
                out.append(text.replace('\n', ' '));
                out.append('\n');
            }
        }
        if (out.length() > 0 && out.charAt(out.length() - 1) == '\n') {
            out.delete(out.length() - 1, out.length());
        }
        TextView body = new TextView(h);
        body.setText(out);
        body.setTextSize(15f);
        body.setTextColor(ink);
        body.setTypeface(FontManager.current);
        body.setLineSpacing((float) panel.dp(4), 1f);
        body.setPadding(panel.dp(14), panel.dp(2), panel.dp(14), panel.dp(16));
        return body;
    }

    private static void hideFromAccessibility(View view) {
        Compat.setImportantForAccessibility(view, View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** ViewCompat.setAccessibilityHeading without the AndroidX dependency (API 28+ only). */
    private static void setAccessibilityHeading(View view) {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                View.class.getMethod("setAccessibilityHeading", boolean.class)
                    .invoke(view, Boolean.TRUE);
            } catch (Throwable ignored) {}
        }
    }

    private static String stripPrefix(String value, String prefix) {
        return value.startsWith(prefix) ? value.substring(prefix.length()) : value;
    }

    /** Kotlin-style trim: Character.isWhitespace OR Character.isSpaceChar. */
    private static String trim(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && isKotlinWhitespace(value.charAt(start))) start++;
        while (end > start && isKotlinWhitespace(value.charAt(end - 1))) end--;
        return value.substring(start, end);
    }

    private static boolean isKotlinWhitespace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }
}
