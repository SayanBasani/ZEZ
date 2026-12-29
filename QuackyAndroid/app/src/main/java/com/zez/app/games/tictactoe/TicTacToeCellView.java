package com.zez.app.games.tictactoe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;

/**
 * Custom Tic-Tac-Toe board cell rendering smooth animated vector X and O strokes
 * with a pooled GradientDrawable background (zero per-move or per-frame allocations).
 */
public class TicTacToeCellView extends AppCompatTextView {

    private String mark = "";
    @ColorInt
    private int markColor = Color.parseColor("#38BDF8");
    private float drawProgress = 1f;
    private ValueAnimator drawAnimator;

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ovalRect = new RectF();
    private GradientDrawable pooledBg;
    private int lastBgFill = Integer.MIN_VALUE;
    private int lastBgStroke = Integer.MIN_VALUE;
    private int lastBgStrokeWidth = -1;

    public TicTacToeCellView(@NonNull Context context) {
        super(context);
        init();
    }

    public TicTacToeCellView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TicTacToeCellView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStrokeJoin(Paint.Join.ROUND);

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void applyPooledAppearance(@ColorInt int fillColor, @ColorInt int strokeColor, int strokePx, float cornerRadiusPx) {
        if (pooledBg == null) {
            pooledBg = new GradientDrawable();
            pooledBg.setCornerRadius(cornerRadiusPx);
            setBackgroundTintList(null);
            setBackground(pooledBg);
        }
        if (lastBgFill != fillColor) {
            lastBgFill = fillColor;
            pooledBg.setColor(fillColor);
        }
        if (lastBgStroke != strokeColor || lastBgStrokeWidth != strokePx) {
            lastBgStroke = strokeColor;
            lastBgStrokeWidth = strokePx;
            pooledBg.setStroke(strokePx, strokeColor);
        }
    }

    public void setMark(@Nullable String nextMark, @ColorInt int color, boolean animate) {
        String clean = nextMark != null ? nextMark.trim() : "";
        boolean changed = !clean.equals(this.mark);
        this.mark = clean;
        this.markColor = color;

        strokePaint.setColor(color);
        glowPaint.setColor(Color.argb(48, Color.red(color), Color.green(color), Color.blue(color)));

        if (clean.isEmpty()) {
            cancelDrawAnimator();
            drawProgress = 0f;
            setText("");
            invalidate();
            return;
        }

        // Keep text empty so vector strokes draw cleanly without duplicating ASCII font glyphs
        if (getText().length() > 0) setText("");

        if (changed && animate && !areSystemAnimationsDisabled()) {
            cancelDrawAnimator();
            drawProgress = 0f;
            drawAnimator = ValueAnimator.ofFloat(0f, 1f);
            drawAnimator.setDuration(220L);
            drawAnimator.setInterpolator(new DecelerateInterpolator(1.3f));
            drawAnimator.addUpdateListener(anim -> {
                drawProgress = (float) anim.getAnimatedValue();
                invalidate();
            });
            drawAnimator.start();
        } else if (changed || drawProgress <= 0f) {
            cancelDrawAnimator();
            drawProgress = 1f;
            invalidate();
        } else {
            invalidate();
        }
    }

    private void cancelDrawAnimator() {
        if (drawAnimator != null) {
            drawAnimator.cancel();
            drawAnimator = null;
        }
    }

    private boolean areSystemAnimationsDisabled() {
        if (!ValueAnimator.areAnimatorsEnabled()) return true;
        try {
            return Settings.Global.getFloat(
                    getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f) <= 0.0f;
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mark.isEmpty() || drawProgress <= 0f) return;

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float size = Math.min(w, h);
        float strokeW = Math.max(4f, size * 0.105f);
        strokePaint.setStrokeWidth(strokeW);
        glowPaint.setStrokeWidth(strokeW * 1.95f);

        float pad = size * 0.27f;
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float half = (size * 0.5f) - pad;

        if ("X".equals(mark)) {
            float x0 = cx - half;
            float y0 = cy - half;
            float x1 = cx + half;
            float y1 = cy + half;

            // Stroke 1: top-left -> bottom-right over progress [0 .. 0.5]
            float p1 = Math.min(1f, drawProgress / 0.5f);
            float e1x = x0 + (x1 - x0) * p1;
            float e1y = y0 + (y1 - y0) * p1;
            canvas.drawLine(x0, y0, e1x, e1y, glowPaint);
            canvas.drawLine(x0, y0, e1x, e1y, strokePaint);

            // Stroke 2: top-right -> bottom-left over progress [0.5 .. 1.0]
            if (drawProgress > 0.5f) {
                float p2 = Math.min(1f, (drawProgress - 0.5f) / 0.5f);
                float e2x = x1 + (x0 - x1) * p2;
                float e2y = y0 + (y1 - y0) * p2;
                canvas.drawLine(x1, y0, e2x, e2y, glowPaint);
                canvas.drawLine(x1, y0, e2x, e2y, strokePaint);
            }
        } else if ("O".equals(mark)) {
            ovalRect.set(cx - half, cy - half, cx + half, cy + half);
            float sweep = 360f * Math.min(1f, drawProgress);
            canvas.drawArc(ovalRect, -90f, sweep, false, glowPaint);
            canvas.drawArc(ovalRect, -90f, sweep, false, strokePaint);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelDrawAnimator();
        super.onDetachedFromWindow();
    }
}
