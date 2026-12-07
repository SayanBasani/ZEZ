package com.zez.app.games.trianglechain;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * Tilted corner triangular token rack matching the Triango reference:
 * - Top-left tray (pointRight = true): vertical left edge, apex pointing right.
 * - Bottom-right tray (pointRight = false): vertical right edge, apex pointing left.
 * Displays 21 Y-shaped wedge token slots (6 columns: 6+5+4+3+2+1) that deplete as triangles are claimed.
 */
public class TriangleChainTokenTrayView extends View {

    private static final int TOTAL_TOKENS = TriangleChainBoardConfig.TARGET_SCORE; // 21
    private static final float COS_60 = 0.5f;
    private static final float SIN_60 = 0.8660254f;

    private int accentColor = Color.parseColor("#22B8FF");
    private int remainingCount = TOTAL_TOKENS;
    private boolean pointRight = true;

    private final Paint trayShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trayBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trayBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenSlotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path trayShadowPath = new Path();
    private final Path trayPath = new Path();

    public TriangleChainTokenTrayView(Context context) {
        super(context);
        init();
    }

    public TriangleChainTokenTrayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TriangleChainTokenTrayView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        float d = getResources().getDisplayMetrics().density;
        CornerPathEffect trayCorner = new CornerPathEffect(12f * d);

        trayShadowPaint.setStyle(Paint.Style.FILL);
        trayShadowPaint.setColor(Color.parseColor("#080B14"));
        trayShadowPaint.setPathEffect(trayCorner);

        trayBgPaint.setStyle(Paint.Style.FILL);
        trayBgPaint.setColor(Color.parseColor("#182034"));
        trayBgPaint.setPathEffect(trayCorner);

        trayBorderPaint.setStyle(Paint.Style.STROKE);
        trayBorderPaint.setStrokeWidth(1.6f * d);
        trayBorderPaint.setPathEffect(trayCorner);

        tokenShadowPaint.setStyle(Paint.Style.STROKE);
        tokenShadowPaint.setStrokeCap(Paint.Cap.ROUND);
        tokenShadowPaint.setColor(Color.parseColor("#080C16"));

        tokenFillPaint.setStyle(Paint.Style.STROKE);
        tokenFillPaint.setStrokeCap(Paint.Cap.ROUND);

        tokenHighlightPaint.setStyle(Paint.Style.STROKE);
        tokenHighlightPaint.setStrokeCap(Paint.Cap.ROUND);
        tokenHighlightPaint.setColor(Color.argb(90, 255, 255, 255));

        tokenSlotPaint.setStyle(Paint.Style.STROKE);
        tokenSlotPaint.setStrokeCap(Paint.Cap.ROUND);
        tokenSlotPaint.setColor(Color.parseColor("#0D1322"));

        applyAccentColor(accentColor);
    }

    public void setAccentColor(int color) {
        this.accentColor = color;
        applyAccentColor(color);
        invalidate();
    }

    /**
     * @param invert true for bottom-right tray (pointing left); false for top-left tray (pointing right).
     */
    public void setInvertVertical(boolean invert) {
        this.pointRight = !invert;
        invalidate();
    }

    public void setRemainingCount(int remaining) {
        int clamped = Math.max(0, Math.min(TOTAL_TOKENS, remaining));
        if (this.remainingCount != clamped) {
            this.remainingCount = clamped;
            invalidate();
        }
    }

    private void applyAccentColor(int color) {
        trayBorderPaint.setColor(Color.argb(175, Color.red(color), Color.green(color), Color.blue(color)));
        tokenFillPaint.setColor(color);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 4f || h <= 4f) return;

        float pad = Math.min(w, h) * 0.06f;
        float d = getResources().getDisplayMetrics().density;

        buildTrianglePath(trayShadowPath, w, h, pad, 4f * d);
        buildTrianglePath(trayPath, w, h, pad, 0f);

        canvas.drawPath(trayShadowPath, trayShadowPaint);
        canvas.drawPath(trayPath, trayBgPaint);
        canvas.drawPath(trayPath, trayBorderPaint);

        // Draw 21 Y-shaped token slots in 6 vertical columns (6+5+4+3+2+1 or 1+2+3+4+5+6)
        int cols = 6;
        float innerW = w - pad * 2f - w * 0.14f;
        float innerLeft = pointRight ? (pad + w * 0.04f) : (pad + w * 0.10f);
        float colStep = innerW / cols;
        float tokArm = Math.min(colStep * 0.25f, h / 23f);

        tokenShadowPaint.setStrokeWidth(tokArm * 0.72f);
        tokenFillPaint.setStrokeWidth(tokArm * 0.58f);
        tokenSlotPaint.setStrokeWidth(tokArm * 0.58f);
        tokenHighlightPaint.setStrokeWidth(tokArm * 0.20f);

        int index = 0;
        for (int c = 0; c < cols; c++) {
            int countInCol = pointRight ? (cols - c) : (c + 1);
            float cx = innerLeft + (c + 0.5f) * colStep;
            float rowStep = tokArm * 2.85f;
            float colHeight = (countInCol - 1) * rowStep;
            float startY = (h - colHeight) * 0.5f;

            for (int r = 0; r < countInCol; r++) {
                float cy = startY + r * rowStep;
                boolean filled = index < remainingCount;
                if (filled) {
                    drawYToken(canvas, cx, cy + 1.5f, tokArm, tokenShadowPaint);
                    drawYToken(canvas, cx, cy, tokArm, tokenFillPaint);
                    drawYToken(canvas, cx, cy - 0.8f, tokArm * 0.85f, tokenHighlightPaint);
                } else {
                    drawYToken(canvas, cx, cy, tokArm, tokenSlotPaint);
                }
                index++;
            }
        }
    }

    private void buildTrianglePath(Path path, float w, float h, float pad, float yOffset) {
        path.reset();
        if (pointRight) {
            path.moveTo(pad, pad + yOffset);
            path.lineTo(w - pad, h * 0.5f + yOffset);
            path.lineTo(pad, h - pad + yOffset);
        } else {
            path.moveTo(w - pad, pad + yOffset);
            path.lineTo(w - pad, h - pad + yOffset);
            path.lineTo(pad, h * 0.5f + yOffset);
        }
        path.close();
    }

    private void drawYToken(Canvas canvas, float cx, float cy, float arm, Paint paint) {
        float dir = pointRight ? 1f : -1f;
        canvas.drawLine(cx, cy, cx - dir * arm, cy, paint);
        canvas.drawLine(cx, cy, cx + dir * arm * COS_60, cy - arm * SIN_60, paint);
        canvas.drawLine(cx, cy, cx + dir * arm * COS_60, cy + arm * SIN_60, paint);
    }
}
