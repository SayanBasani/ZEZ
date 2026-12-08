package com.zez.app.games.tictactoe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Lightweight non-interactive overlay drawing an animated strike-through line
 * across the 3 winning Tic-Tac-Toe cells.
 */
public class TicTacToeWinningLineView extends View {

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator animator;
    private int startCell = -1;
    private int endCell = -1;
    private float progress = 0f;

    public TicTacToeWinningLineView(Context context) {
        super(context);
        init();
    }

    public TicTacToeWinningLineView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TicTacToeWinningLineView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        float d = getResources().getDisplayMetrics().density;
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStrokeWidth(14f * d);
        glowPaint.setColor(Color.argb(95, 16, 185, 129));

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeWidth(6f * d);
        linePaint.setColor(Color.parseColor("#10B981"));
    }

    public void animateWinningLine(@Nullable int[] winningLine) {
        if (winningLine == null || winningLine.length < 3) {
            clearLine();
            return;
        }
        int s = winningLine[0];
        int e = winningLine[2];
        if (s == startCell && e == endCell && getVisibility() == View.VISIBLE) {
            return;
        }
        clearLine();
        startCell = s;
        endCell = e;
        setVisibility(View.VISIBLE);

        if (areSystemAnimationsDisabled()) {
            progress = 1f;
            invalidate();
            return;
        }

        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(280L);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(anim -> {
            progress = (float) anim.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    public void clearLine() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        startCell = -1;
        endCell = -1;
        progress = 0f;
        setVisibility(View.GONE);
        invalidate();
    }

    private boolean areSystemAnimationsDisabled() {
        try {
            float scale = Settings.Global.getFloat(
                    getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f);
            return scale <= 0.0f;
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (startCell < 0 || endCell < 0 || progress <= 0f) return;

        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float cellW = w / 3f;
        float cellH = h / 3f;
        float x0 = (startCell % 3 + 0.5f) * cellW;
        float y0 = (startCell / 3 + 0.5f) * cellH;
        float x1 = (endCell % 3 + 0.5f) * cellW;
        float y1 = (endCell / 3 + 0.5f) * cellH;

        float curX = x0 + (x1 - x0) * progress;
        float curY = y0 + (y1 - y0) * progress;

        canvas.drawLine(x0, y0, curX, curY, glowPaint);
        canvas.drawLine(x0, y0, curX, curY, linePaint);
    }
}
