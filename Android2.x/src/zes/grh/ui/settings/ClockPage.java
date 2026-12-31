package zes.grh.ui.settings;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import zes.grh.R;
import zes.grh.core.grid.Tile;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.Home;
import zes.grh.widget.clock.Clock;

/** Each preview uses the corresponding saved clock, not a fixed example. */
public final class ClockPage {
    private ClockPage() {}

    private static final int[] SIZES = new int[]{ 4, 4, 4, 2, 2, 2 };

    private static Tile liveClock(Home h) {
        for (int i = 0; i < h.model.tiles.size(); i++) {
            Tile t = h.model.tiles.get(i);
            if ("clock".equals(t.id)) return t;
        }
        return null;
    }

    public static void clockPage(final Home h) {
        final Panel panel = new Panel(h, h.getString(R.string.z_customclock));
        panel.noDraft();
        panel.note(h.getString(R.string.z_clockhint));
        for (int idx = 0; idx < SIZES.length; idx += 2) {
            final int cols = SIZES[idx];
            final int rows = SIZES[idx + 1];
            final Tile live = liveClock(h);
            final boolean selected = live != null && live.w == cols && live.h == rows;
            panel.text((selected ? "\u2713    " : "") + cols + " \u00d7 " + rows, 18f)
                .setTextColor(panel.accent);
            final Clock clock = new Clock(cols, rows, h.getResources().getConfiguration().locale, h);
            clock.load(h.p);
            clock.tick(System.currentTimeMillis(), true);
            final View.OnClickListener edit = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    panel.dismiss();
                    h.widgets.editClock(cols, rows);
                }
            };
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(h.visuals.getSurface());
            final RectF box = new RectF();
            View preview = new View(h) {
                @Override
                protected void onDraw(Canvas canvas) {
                    box.set(0f, 0f, getWidth(), getHeight());
                    float radius = Math.min((float) panel.dp(12), h.visuals.getRadius());
                    canvas.drawRoundRect(box, radius, radius, paint);
                    clock.draw(
                        canvas, getWidth(), getHeight(),
                        panel.ink, h.getAccent(), FontManager.current
                    );
                }
            };
            preview.setContentDescription(h.getString(R.string.z_editclock) + " " + cols + " \u00d7 " + rows);
            preview.setOnClickListener(edit);
            final int side = Math.min(panel.dp(236), h.getResources().getDisplayMetrics().widthPixels * 2 / 3);
            LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(side, side * rows / cols);
            previewLp.gravity = Gravity.CENTER_HORIZONTAL;
            panel.column().addView(preview, previewLp);
            panel.row(h.getString(R.string.z_editclock), R.drawable.ic_clock, new Runnable() {
                @Override
                public void run() {
                    panel.dismiss();
                    h.widgets.editClock(cols, rows);
                }
            });
            if (!selected && !h.isLocked()) {
                panel.row(h.getString(R.string.z_useclock), R.drawable.ic_grid, new Runnable() {
                    @Override
                    public void run() {
                        Tile tile = live;
                        if (tile == null) {
                            tile = new Tile("clock");
                            h.model.tiles.add(tile);
                        }
                        tile.w = cols;
                        tile.h = rows;
                        if (live != null) h.model.replaceAtCurrentPosition(tile);
                        h.focus(tile);
                    }
                });
            }
        }
        panel.row(h.getString(R.string.reset_default), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(h, Reset.Group.CLOCK, new Runnable() {
                    @Override
                    public void run() {
                        panel.dismiss();
                    }
                });
            }
        });
        panel.show();
    }

    /** Clock customize hub reusable inline in the settings right column. */
    public static void clockBody(final Panel panel, final Home h, final Runnable rebuild) {
        panel.note(h.getString(R.string.z_clockhint));
        for (int idx = 0; idx < SIZES.length; idx += 2) {
            final int cols = SIZES[idx];
            final int rows = SIZES[idx + 1];
            final Tile live = liveClock(h);
            final boolean selected = live != null && live.w == cols && live.h == rows;
            panel.text((selected ? "\u2713    " : "") + cols + " \u00d7 " + rows, 18f)
                .setTextColor(panel.accent);
            final Clock clock = new Clock(cols, rows, h.getResources().getConfiguration().locale, h);
            clock.load(h.p);
            clock.tick(System.currentTimeMillis(), true);
            final View.OnClickListener edit = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    h.widgets.editClock(cols, rows);
                }
            };
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(h.visuals.getSurface());
            final RectF box = new RectF();
            View preview = new View(h) {
                @Override
                protected void onDraw(Canvas canvas) {
                    box.set(0f, 0f, getWidth(), getHeight());
                    float radius = Math.min((float) panel.dp(12), h.visuals.getRadius());
                    canvas.drawRoundRect(box, radius, radius, paint);
                    clock.draw(
                        canvas, getWidth(), getHeight(),
                        panel.ink, h.getAccent(), FontManager.current
                    );
                }
            };
            preview.setContentDescription(h.getString(R.string.z_editclock) + " " + cols + " \u00d7 " + rows);
            preview.setOnClickListener(edit);
            final int side = Math.min(panel.dp(236), h.getResources().getDisplayMetrics().widthPixels * 2 / 3);
            LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(side, side * rows / cols);
            previewLp.gravity = Gravity.CENTER_HORIZONTAL;
            panel.column().addView(preview, previewLp);
            panel.row(h.getString(R.string.z_editclock), R.drawable.ic_clock, new Runnable() {
                @Override
                public void run() {
                    h.widgets.editClock(cols, rows);
                }
            });
            if (!selected && !h.isLocked()) {
                panel.row(h.getString(R.string.z_useclock), R.drawable.ic_grid, new Runnable() {
                    @Override
                    public void run() {
                        Tile tile = live;
                        if (tile == null) {
                            tile = new Tile("clock");
                            h.model.tiles.add(tile);
                        }
                        tile.w = cols;
                        tile.h = rows;
                        if (live != null) h.model.replaceAtCurrentPosition(tile);
                        h.focus(tile);
                    }
                });
            }
        }
        panel.row(h.getString(R.string.reset_default), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(h, Reset.Group.CLOCK, new Runnable() {
                    @Override
                    public void run() {
                        if (rebuild != null) rebuild.run();
                    }
                });
            }
        });
    }
}
