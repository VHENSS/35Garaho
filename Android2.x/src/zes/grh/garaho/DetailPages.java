package zes.grh.garaho;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Calendar;
import java.util.Locale;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.core.anim.PanelMotion;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.core.theme.FontManager;
import zes.grh.widget.weather.Weather;

/** Pure-Java API 4+ Calendar Detail & Weather Detail Pages. */
public final class DetailPages {

    public static void showCalendarDetail(final Activity activity, final GarahoKey.KeyConfig keyConfig,
                                          final int surfaceColor, final int inkColor, final int accentColor) {
        final float d = activity.getResources().getDisplayMetrics().density;
        final Calendar cal = Calendar.getInstance();
        final int[] ymd = new int[] { cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH) };
        final int todayY = ymd[0], todayM = ymd[1], todayD = ymd[2];
        final boolean[] sawDown = new boolean[] { false };
        final TextView monthTv = new TextView(activity);
        final TextView infoTv = new TextView(activity);
        final LinearLayout gridBox = new LinearLayout(activity);
        gridBox.setOrientation(LinearLayout.VERTICAL);

        final Runnable rebuild = new Runnable() {
            @Override public void run() {
                Calendar vc = Calendar.getInstance();
                vc.set(ymd[0], ymd[1], 1);
                int maxDay = vc.getActualMaximum(Calendar.DAY_OF_MONTH);
                if (ymd[2] > maxDay) ymd[2] = maxDay;
                if (ymd[2] < 1) ymd[2] = 1;
                monthTv.setText(String.format(Locale.US, "%04d-%02d", Integer.valueOf(ymd[0]), Integer.valueOf(ymd[1] + 1)));
                infoTv.setText(ymd[0] + "-" + (ymd[1] + 1) + "-" + ymd[2] + (ymd[0] == todayY && ymd[1] == todayM && ymd[2] == todayD ? "  (Today)" : ""));
                gridBox.removeAllViews();
                String[] wk = new String[] { "Su", "Mo", "Tu", "We", "Th", "Fr", "Sa" };
                LinearLayout hr = new LinearLayout(activity);
                hr.setOrientation(LinearLayout.HORIZONTAL);
                for (int i = 0; i < 7; i++) {
                    TextView tv = new TextView(activity);
                    tv.setText(wk[i]); tv.setTextSize(11f); tv.setGravity(Gravity.CENTER);
                    tv.setTextColor(ColorMath.setAlpha(inkColor, 165)); tv.setTypeface(FontManager.current);
                    hr.addView(tv, new LinearLayout.LayoutParams(0, Math.round(22 * d), 1f));
                }
                gridBox.addView(hr);
                int first = vc.get(Calendar.DAY_OF_WEEK) - 1;
                int day = 1;
                for (int r = 0; r < 6 && day <= maxDay; r++) {
                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    for (int c = 0; c < 7; c++) {
                        int cell = r * 7 + c;
                        TextView tv = new TextView(activity);
                        tv.setTextSize(12.5f); tv.setGravity(Gravity.CENTER); tv.setTypeface(FontManager.current);
                        if (cell >= first && day <= maxDay) {
                            int cur = day++;
                            tv.setText(String.valueOf(cur));
                            if (cur == ymd[2]) { tv.setBackgroundColor(accentColor); tv.setTextColor(Color.WHITE); }
                            else if (ymd[0] == todayY && ymd[1] == todayM && cur == todayD) { tv.setTextColor(accentColor); }
                            else { tv.setTextColor(inkColor); }
                        }
                        row.addView(tv, new LinearLayout.LayoutParams(0, Math.round(30 * d), 1f));
                    }
                    gridBox.addView(row);
                }
            }
        };

        final Dialog dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    sawDown[0] = true;
                    Calendar cur = Calendar.getInstance();
                    cur.set(ymd[0], ymd[1], ymd[2]);
                    if (key == GarahoKey.DPAD_LEFT) { cur.add(Calendar.DAY_OF_MONTH, -1); }
                    else if (key == GarahoKey.DPAD_RIGHT) { cur.add(Calendar.DAY_OF_MONTH, 1); }
                    else if (key == GarahoKey.DPAD_UP) { cur.add(Calendar.DAY_OF_MONTH, -7); }
                    else if (key == GarahoKey.DPAD_DOWN) { cur.add(Calendar.DAY_OF_MONTH, 7); }
                    else if (key == GarahoKey.SOFT_LEFT_BOTTOM) { cur.add(Calendar.MONTH, -1); }
                    else if (key == GarahoKey.SOFT_RIGHT_TOP) { cur.add(Calendar.MONTH, 1); }
                    else if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) { dismiss(); return true; }
                    else if (key == GarahoKey.OK) return true;
                    else return false;
                    ymd[0] = cur.get(Calendar.YEAR); ymd[1] = cur.get(Calendar.MONTH); ymd[2] = cur.get(Calendar.DAY_OF_MONTH);
                    rebuild.run();
                    return true;
                }
                if (!sawDown[0]) return true;
                if (event.getAction() == KeyEvent.ACTION_UP && key == GarahoKey.OK) {
                    ymd[0] = todayY; ymd[1] = todayM; ymd[2] = todayD;
                    rebuild.run(); return true;
                }
                return false;
            }
        };
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(surfaceColor);
        int p10 = Math.round(10 * d);
        monthTv.setTextSize(16f); monthTv.setTextColor(accentColor); monthTv.setPadding(p10, p10, p10, Math.round(4 * d));
        monthTv.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        infoTv.setTextSize(12.5f); infoTv.setTextColor(inkColor); infoTv.setPadding(p10, 0, p10, p10); infoTv.setTypeface(FontManager.current);
        root.addView(monthTv); root.addView(infoTv);
        ScrollView sv = new ScrollView(activity);
        sv.addView(gridBox, new ViewGroup.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        SoftkeyBarView soft = new SoftkeyBarView(activity, activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE));
        soft.applyTheme(surfaceColor, inkColor, accentColor);
        soft.setLabels(SoftkeyBarView.SCENE_SETTINGS, "", "Prev Mo", "Today", "Next Mo", "Back");
        root.addView(soft, new LinearLayout.LayoutParams(-1, -2));
        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        rebuild.run();
        dlg.show();
    }

    public static void showWeatherDetail(final Activity activity, final GarahoKey.KeyConfig keyConfig,
                                         final Weather weather, final int surfaceColor, final int inkColor,
                                         final int accentColor, final Runnable onConfigure) {
        final float d = activity.getResources().getDisplayMetrics().density;
        final boolean[] sawDown = new boolean[] { false };
        final boolean blocked = weather.isJmaComplianceBlocked();
        final SharedPreferences prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE);
        final View[] motionBody = new View[1];
        final Dialog dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override public void dismiss() {
                View body = motionBody[0];
                if (body != null && PanelMotion.isExiting(body)) return;
                if (body != null && PanelMotion.exit(body, prefs, new Runnable() {
                    @Override public void run() { dismissNow(); }
                })) return;
                super.dismiss();
            }
            void dismissNow() { super.dismiss(); }
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                if (motionBody[0] != null && PanelMotion.isExiting(motionBody[0])) return true;
                GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    sawDown[0] = true;
                    if (key == GarahoKey.SOFT_LEFT_BOTTOM) { dismiss(); if (onConfigure != null) onConfigure.run(); return true; }
                    if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) { dismiss(); return true; }
                    return key == GarahoKey.OK;
                }
                if (!sawDown[0]) return true;
                if (event.getAction() == KeyEvent.ACTION_UP && key == GarahoKey.OK) {
                    // When Japan is paired with a non-JMA source, OK is the one-step
                    // compliant switch to the nearest official JMA forecast office.
                    if (blocked) weather.switchToJmaAndRefresh(); else weather.refreshNow();
                    dismiss();
                    return true;
                }
                return false;
            }
        };
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(surfaceColor);
        int p12 = Math.round(12 * d);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL); body.setPadding(p12, p12, p12, p12);
        TextView head = new TextView(activity);
        head.setText(R.string.wx_title); head.setTextSize(16f); head.setTextColor(accentColor);
        head.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        body.addView(head);
        TextView sum = new TextView(activity);
        sum.setText(weather.statusSummary()); sum.setTextSize(14f); sum.setTextColor(inkColor);
        sum.setTypeface(FontManager.current); sum.setPadding(0, p12, 0, p12);
        body.addView(sum);

        if (!blocked && weather.lastRefreshTlsFailure()) {
            // Calm, actionable TLS notice; never suggest disabling verification.
            TextView tls = new TextView(activity);
            tls.setText(R.string.dsh_wx_tls_failure);
            tls.setTextSize(13.5f); tls.setTextColor(inkColor); tls.setTypeface(FontManager.current);
            tls.setLineSpacing(2.5f * d, 1f);
            body.addView(tls);
        }

        if (blocked) {
            // 気象業務法: Japan locations accept the official JMA forecast only. Calm notice,
            // no foreign forecast values, with a one-step switch (OK / middle softkey).
            body.addView(sectionHead(activity, R.string.dsh_wx_jma_only_title, accentColor, d));
            TextView notice = new TextView(activity);
            notice.setText(R.string.dsh_wx_jma_only_notice);
            notice.setTextSize(14f); notice.setTextColor(inkColor); notice.setTypeface(FontManager.current);
            notice.setLineSpacing(2.5f * d, 1f);
            body.addView(notice);
        } else {
            int source = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE).getInt("weather.source", 0);
            if (source == 1) {
                // JMA detail: strict separation of 実況（アメダス） and 予報（気象庁）.
                // Every field is shown exactly as received; missing values are "—".
                zes.grh.widget.weather.WeatherModels.Report report = weather.currentReport();
                if (report == null) {
                    report = new zes.grh.widget.weather.WeatherModels.Report(
                        "", null, null, null, null, null, null, null, "");
                }
                body.addView(sectionHead(activity, R.string.wx_jma_obs, accentColor, d));
                addMetric(body, activity, activity.getString(R.string.dsh_wx_obs_temp),
                    report.temp != null ? report.temp.intValue() + "\u00b0" : "\u2014", inkColor, d);
                addMetric(body, activity, activity.getString(R.string.dsh_wx_obs_humidity),
                    report.humidity != null ? report.humidity.intValue() + "%" : "\u2014", inkColor, d);
                addMetric(body, activity, activity.getString(R.string.dsh_wx_obs_high),
                    report.high != null ? report.high.intValue() + "\u00b0" : "\u2014", inkColor, d);
                addMetric(body, activity, activity.getString(R.string.dsh_wx_obs_low),
                    report.low != null ? report.low.intValue() + "\u00b0" : "\u2014", inkColor, d);

                body.addView(sectionHead(activity, R.string.wx_jma_verbatim, accentColor, d));
                addMetric(body, activity, activity.getString(R.string.dsh_wx_jma_publishing_office),
                    orDash(report.publishingOffice), inkColor, d);
                addMetric(body, activity, activity.getString(R.string.dsh_wx_jma_report_datetime),
                    orDash(zes.grh.widget.weather.WeatherModels.humanizeJmaDate(report.reportDatetime)),
                    inkColor, d);
                addMetric(body, activity, activity.getString(R.string.dsh_wx_jma_target_area),
                    orDash(report.overviewArea), inkColor, d);
                if (report.days != null && !report.days.isEmpty()) {
                    for (int i = 0; i < report.days.size(); i++) {
                        zes.grh.widget.weather.WeatherModels.Day day = report.days.get(i);
                        TextView tv = new TextView(activity);
                        tv.setText((day.date != null
                            ? zes.grh.widget.weather.WeatherModels.humanizeJmaDate(day.date) : "\u2014") + "   "
                            + degrees(day.high) + " / " + degrees(day.low));
                        tv.setTextSize(13.5f); tv.setTextColor(inkColor); tv.setTypeface(FontManager.current);
                        tv.setPadding(0, Math.round(2 * d), 0, Math.round(2 * d));
                        body.addView(tv);
                    }
                } else {
                    TextView none = new TextView(activity);
                    none.setText("\u2014"); none.setTextSize(13.5f); none.setTextColor(inkColor);
                    none.setTypeface(FontManager.current);
                    body.addView(none);
                }

                body.addView(sectionHead(activity, R.string.dsh_wx_jma_overview, accentColor, d));
                if (report.overviewHeadline != null && report.overviewHeadline.length() > 0) {
                    TextView hl = new TextView(activity);
                    hl.setText(report.overviewHeadline);
                    hl.setTextSize(14f); hl.setTextColor(inkColor);
                    hl.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
                    hl.setPadding(0, Math.round(2 * d), 0, Math.round(4 * d));
                    body.addView(hl);
                }
                TextView overview = new TextView(activity);
                overview.setText(report.overview != null && report.overview.length() > 0
                    ? report.overview : "\u2014");
                overview.setTextSize(13.5f); overview.setTextColor(inkColor);
                overview.setTypeface(FontManager.current);
                overview.setLineSpacing(2.5f * d, 1f);
                body.addView(overview);

                TextView jma = new TextView(activity);
                jma.setText(R.string.wx_jma);
                jma.setTextSize(11f); jma.setTextColor(ColorMath.setAlpha(inkColor, 165)); jma.setTypeface(FontManager.current);
                jma.setPadding(0, p12, 0, 0);
                body.addView(jma);
            }
        }
        ScrollView sv = new ScrollView(activity);
        sv.addView(body, new ViewGroup.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        motionBody[0] = sv;
        SoftkeyBarView soft = new SoftkeyBarView(activity, activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE));
        soft.applyTheme(surfaceColor, inkColor, accentColor);
        if (blocked) {
            soft.setLabels(SoftkeyBarView.SCENE_SETTINGS, "", "Config",
                activity.getString(R.string.dsh_wx_jma_switch), "", "Back");
        } else {
            soft.setLabels(SoftkeyBarView.SCENE_SETTINGS, "", "Config", "Refresh", "", "Back");
        }
        root.addView(soft, new LinearLayout.LayoutParams(-1, -2));
        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        dlg.show();
        PanelMotion.enter(motionBody[0], prefs);
    }

    private static TextView sectionHead(Activity activity, int textId, int accentColor, float d) {
        TextView tv = new TextView(activity);
        tv.setText(activity.getString(textId));
        tv.setTextSize(12.5f); tv.setTextColor(accentColor);
        tv.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        tv.setPadding(0, Math.round(12 * d), 0, Math.round(2 * d));
        return tv;
    }

    private static void addMetric(LinearLayout body, Activity activity, String label, String value,
                                  int inkColor, float d) {
        TextView tv = new TextView(activity);
        tv.setText(label + ": " + value);
        tv.setTextSize(13.5f); tv.setTextColor(inkColor); tv.setTypeface(FontManager.current);
        tv.setPadding(0, Math.round(2 * d), 0, Math.round(2 * d));
        body.addView(tv);
    }

    private static String orDash(String value) {
        return value == null || value.trim().length() == 0 ? "\u2014" : value;
    }

    private static String degrees(Integer value) {
        return value != null ? value.intValue() + "\u00b0" : "\u2014";
    }
}
