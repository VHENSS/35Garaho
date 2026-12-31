package zes.grh.ui.launcher;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import zes.grh.R;
import zes.grh.compat.Compat;
import zes.grh.core.grid.Board;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.settings.SettingsHistory;

/** A scaled, live viewport leaves both selection edges and actions in sight. */
public final class SpacePicker extends FrameLayout implements ViewTreeObserver.OnPreDrawListener {
    private final Home home;
    private final Board board;
    private final View hosts;
    private final Runnable finish;

    private final float d;
    private final RectF frame = new RectF();
    private final RectF candidate = new RectF();
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix inverse = new Matrix();
    private final Matrix boardMatrix = new Matrix();
    private Boolean valid = null;
    private final String grid;

    private final TextView hint;
    private final Button confirm;
    private final LinearLayout actions;

    public SpacePicker(final Home home, final Board board, View hosts, final Runnable finish) {
        super(home);
        this.home = home;
        this.board = board;
        this.hosts = hosts;
        this.finish = finish;
        this.d = getResources().getDisplayMetrics().density;
        this.stroke.setStyle(Paint.Style.STROKE);
        this.grid = home.model.layout.cols + " \u00d7 " + home.model.layout.rows;

        this.hint = new TextView(home);
        this.hint.setTypeface(FontManager.current);
        this.hint.setGravity(Gravity.CENTER);
        this.hint.setTextSize(14f);
        this.hint.setTextColor(home.getInk());
        this.hint.setBackgroundColor(home.visuals.getSurface());
        this.hint.setPadding(dp(12), dp(6), dp(12), dp(6));

        this.confirm = action(R.string.board_set_space_home);
        Button cancel = action(R.string.z_cancel);
        cancel.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (SpacePicker.this.finish != null) SpacePicker.this.finish.run();
            }
        });

        this.actions = new LinearLayout(home);
        this.actions.setBackgroundColor(home.visuals.getSurface());
        this.actions.setGravity(Gravity.CENTER);
        this.actions.addView(cancel);
        this.actions.addView(confirm);

        setWillNotDraw(false);
        addView(hint, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));
        addView(actions, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        confirm.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (board.spaceHomeBounds(candidate)) {
                    SettingsHistory.recordCurrent(home);
                    if (board.setSpaceHome()) {
                        if (SpacePicker.this.finish != null) SpacePicker.this.finish.run();
                        home.toast(R.string.board_space_home_saved);
                    }
                } else {
                    home.toast(R.string.board_space_home_invalid);
                }
            }
        });
    }

    private int dp(int v) {
        return (int) (d * v + 0.5f);
    }

    private Button action(int label) {
        Button b = new Button(home, null, android.R.attr.borderlessButtonStyle);
        b.setTypeface(FontManager.current);
        Compat.setAllCaps(b, false);
        b.setText(label);
        b.setTextColor(home.getInk());
        return b;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        board.choosingHome = true;
        getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        ViewTreeObserver vto = getViewTreeObserver();
        if (vto.isAlive()) {
            vto.removeOnPreDrawListener(this);
        }
        board.choosingHome = false;
        if (Compat.supportsViewTransforms()) {
            Compat.setViewScale(board, 1f, 1f);
            Compat.setViewTranslation(board, Compat.getViewTranslationX(board), 0f);
            Compat.setViewScale(hosts, 1f, 1f);
            Compat.setViewTranslation(hosts, Compat.getViewTranslationX(hosts), 0f);
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        int h = getHeight();
        float denom = (float) Math.max(1, h);
        float rawFactor = (float) (h - actions.getHeight() - hint.getHeight() - dp(24)) / denom;
        float factor = Compat.clamp(Math.min(0.94f, rawFactor), 0.3f, 0.94f);
        float ty = (hint.getHeight() - actions.getHeight()) * 0.5f;
        // API<=10 has no View scale/translation: leave the board at its natural size and let
        // the frame/confirm controls work against the live viewport (graceful fallback).
        if (Compat.supportsViewTransforms()) {
            Compat.setViewScale(board, factor, factor);
            Compat.setViewTranslation(board, Compat.getViewTranslationX(board), ty);
            Compat.setViewScale(hosts, factor, factor);
            Compat.setViewTranslation(hosts, Compat.getViewTranslationX(hosts), ty);
        }
    }

    @Override
    public boolean onPreDraw() {
        boolean ok = board.spaceHomeBounds(candidate);
        Compat.getViewMatrix(board, boardMatrix);
        boardMatrix.mapRect(candidate);
        if (valid == null || valid.booleanValue() != ok) {
            valid = Boolean.valueOf(ok);
            confirm.setEnabled(ok);
            Compat.setViewAlpha(confirm, ok ? 1f : 0.38f);
            hint.setText(grid + "    " + home.getString(
                ok ? R.string.board_space_home_hint : R.string.board_space_home_invalid
            ));
            invalidate();
        }
        if (!candidate.equals(frame)) {
            frame.set(candidate);
            invalidate();
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        stroke.setStrokeWidth(4f * d);
        stroke.setColor(Color.WHITE);
        canvas.drawRect(frame, stroke);
        stroke.setStrokeWidth(2f * d);
        stroke.setColor(Boolean.TRUE.equals(valid) ? home.getAccent() : 0xffc85a5a);
        canvas.drawRect(frame, stroke);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        Compat.getViewMatrix(board, boardMatrix);
        if (boardMatrix.invert(inverse)) {
            MotionEvent copy = MotionEvent.obtain(event);
            try {
                Compat.transformMotionEvent(copy, inverse);
                board.dispatchTouchEvent(copy);
            } finally {
                copy.recycle();
            }
        }
        return true;
    }
}
