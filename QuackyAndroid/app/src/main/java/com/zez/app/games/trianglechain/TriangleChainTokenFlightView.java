package com.zez.app.games.trianglechain;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight, non-interactive overlay view that animates 1..N reserve Y-tokens
 * flying from their exact tray slots to claimed triangles on the hexagonal board.
 * Pre-allocates all Paints and cancels cleanly on lifecycle teardown.
 */
public class TriangleChainTokenFlightView extends View {

    public static final long SINGLE_FLIGHT_DURATION_MS = 380L;
    public static final long MULTI_FLIGHT_STAGGER_MS = 65L;

    private static final float COS_60 = 0.5f;
    private static final float SIN_60 = 0.8660254f;

    public static final class FlightSpec {
        public final float startWinX;
        public final float startWinY;
        public final float endWinX;
        public final float endWinY;
        public final float startArmPx;
        public final float endArmPx;
        @ColorInt
        public final int color;
        public final boolean pointRight;

        public FlightSpec(float startWinX,
                          float startWinY,
                          float endWinX,
                          float endWinY,
                          float startArmPx,
                          float endArmPx,
                          @ColorInt int color,
                          boolean pointRight) {
            this.startWinX = startWinX;
            this.startWinY = startWinY;
            this.endWinX = endWinX;
            this.endWinY = endWinY;
            this.startArmPx = startArmPx;
            this.endArmPx = endArmPx;
            this.color = color;
            this.pointRight = pointRight;
        }
    }

    private static final class ActiveFlight {
        final float sx, sy, cx, cy, ex, ey;
        final float startArm, endArm;
        @ColorInt final int color;
        final boolean pointRight;
        final long startOffsetMs;
        final long durationMs;

        ActiveFlight(float sx, float sy, float cx, float cy, float ex, float ey,
                     float startArm, float endArm, int color, boolean pointRight,
                     long startOffsetMs, long durationMs) {
            this.sx = sx;
            this.sy = sy;
            this.cx = cx;
            this.cy = cy;
            this.ex = ex;
            this.ey = ey;
            this.startArm = startArm;
            this.endArm = endArm;
            this.color = color;
            this.pointRight = pointRight;
            this.startOffsetMs = startOffsetMs;
            this.durationMs = durationMs;
        }
    }

    private final List<ActiveFlight> flights = new ArrayList<>();
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint landingRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final AccelerateDecelerateInterpolator interpolator = new AccelerateDecelerateInterpolator();

    private ValueAnimator animator;
    private long elapsedMs = 0L;
    private long totalDurationMs = 0L;
    private Runnable pendingOnComplete;

    public TriangleChainTokenFlightView(Context context) {
        super(context);
        init();
    }

    public TriangleChainTokenFlightView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TriangleChainTokenFlightView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        shadowPaint.setStyle(Paint.Style.STROKE);
        shadowPaint.setStrokeCap(Paint.Cap.ROUND);
        shadowPaint.setColor(Color.argb(190, 8, 12, 22));

        fillPaint.setStyle(Paint.Style.STROKE);
        fillPaint.setStrokeCap(Paint.Cap.ROUND);

        highlightPaint.setStyle(Paint.Style.STROKE);
        highlightPaint.setStrokeCap(Paint.Cap.ROUND);
        highlightPaint.setColor(Color.argb(110, 255, 255, 255));

        landingRingPaint.setStyle(Paint.Style.STROKE);
    }

    public boolean isAnimating() {
        return animator != null && animator.isRunning();
    }

    public void launchFlights(@NonNull List<FlightSpec> specs, @Nullable Runnable onComplete) {
        cancelAll();
        if (specs.isEmpty() || areSystemAnimationsDisabled()) {
            if (onComplete != null) onComplete.run();
            return;
        }

        int[] myLoc = new int[2];
        getLocationInWindow(myLoc);
        float d = getResources().getDisplayMetrics().density;
        float arcLift = 28f * d;

        flights.clear();
        totalDurationMs = 0L;
        for (int i = 0; i < specs.size(); i++) {
            FlightSpec s = specs.get(i);
            float sx = s.startWinX - myLoc[0];
            float sy = s.startWinY - myLoc[1];
            float ex = s.endWinX - myLoc[0];
            float ey = s.endWinY - myLoc[1];
            float midX = (sx + ex) * 0.5f;
            float midY = Math.min(sy, ey) - arcLift;
            long offset = i * MULTI_FLIGHT_STAGGER_MS;
            long end = offset + SINGLE_FLIGHT_DURATION_MS;
            if (end > totalDurationMs) totalDurationMs = end;
            flights.add(new ActiveFlight(sx, sy, midX, midY, ex, ey,
                    s.startArmPx, s.endArmPx, s.color, s.pointRight,
                    offset, SINGLE_FLIGHT_DURATION_MS));
        }

        pendingOnComplete = onComplete;
        elapsedMs = 0L;
        setVisibility(View.VISIBLE);

        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(totalDurationMs);
        animator.addUpdateListener(anim -> {
            float frac = (float) anim.getAnimatedValue();
            elapsedMs = Math.round(frac * totalDurationMs);
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled) return;
                Runnable done = pendingOnComplete;
                pendingOnComplete = null;
                flights.clear();
                setVisibility(View.GONE);
                if (done != null) done.run();
            }
        });
        animator.start();
    }

    public void cancelAll() {
        pendingOnComplete = null;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        flights.clear();
        setVisibility(View.GONE);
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
        cancelAll();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (flights.isEmpty()) return;

        float d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < flights.size(); i++) {
            ActiveFlight f = flights.get(i);
            long localMs = elapsedMs - f.startOffsetMs;
            if (localMs < 0L) continue;
            float rawT = Math.min(1f, (float) localMs / (float) f.durationMs);
            float t = interpolator.getInterpolation(rawT);

            // Quadratic Bezier position
            float u = 1f - t;
            float px = u * u * f.sx + 2f * u * t * f.cx + t * t * f.ex;
            float py = u * u * f.sy + 2f * u * t * f.cy + t * t * f.ey;

            // Reference-matched lift-off scale (1.0 -> 1.28 -> 1.0)
            float liftCurve = (float) Math.sin(Math.PI * t);
            float baseArm = f.startArm + (f.endArm - f.startArm) * t;
            float arm = baseArm * (1f + 0.28f * liftCurve);
            float shadowOffset = (2.5f + 9f * liftCurve) * d;

            shadowPaint.setStrokeWidth(arm * 0.72f);
            fillPaint.setStrokeWidth(arm * 0.58f);
            fillPaint.setColor(f.color);
            highlightPaint.setStrokeWidth(arm * 0.20f);

            drawYToken(canvas, px, py + shadowOffset, arm, f.pointRight, shadowPaint);
            drawYToken(canvas, px, py, arm, f.pointRight, fillPaint);
            drawYToken(canvas, px, py - 0.9f * d, arm * 0.85f, f.pointRight, highlightPaint);

            // Subtle arrival pulse ring on landing
            if (t >= 0.82f) {
                float ringT = (t - 0.82f) / 0.18f;
                int alpha = Math.round(160 * (1f - ringT));
                landingRingPaint.setColor(Color.argb(alpha, Color.red(f.color), Color.green(f.color), Color.blue(f.color)));
                landingRingPaint.setStrokeWidth(2.2f * d);
                canvas.drawCircle(f.ex, f.ey, f.endArm * (0.85f + 0.75f * ringT), landingRingPaint);
            }
        }
    }

    private static void drawYToken(Canvas canvas, float cx, float cy, float arm, boolean pointRight, Paint paint) {
        float dir = pointRight ? 1f : -1f;
        canvas.drawLine(cx, cy, cx - dir * arm, cy, paint);
        canvas.drawLine(cx, cy, cx + dir * arm * COS_60, cy - arm * SIN_60, paint);
        canvas.drawLine(cx, cy, cx + dir * arm * COS_60, cy + arm * SIN_60, paint);
    }
}
