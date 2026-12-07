package com.zez.app.games.trianglechain;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * Triangular token rack matching the Triango reference corner trays.
 * Displays 21 triangular wedge tokens (6 rows: 1+2+3+4+5+6) that deplete
 * as the player claims triangles on the board.
 */
public class TriangleChainTokenTrayView extends View {

    private static final int TOTAL_TOKENS = TriangleChainBoardConfig.TARGET_SCORE; // 21

    private int accentColor = Color.parseColor("#22B8FF");
    private int remainingCount = TOTAL_TOKENS;
    private boolean invertVertical = false;

    private final Paint trayBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trayBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenSlotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path trayPath = new Path();
    private final Path tokenPath = new Path();

    public TriangleChainTokenTrayView(Context context) {
        super(context);
        init(context, null);
    }

    public TriangleChainTokenTrayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context, attrs);
    }

    public TriangleChainTokenTrayView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context, attrs);
    }

    private void init(Context context, @Nullable AttributeSet attrs) {
        float d = getResources().getDisplayMetrics().density;
        if (attrs != null) {
            TypedArray a = context.obtainStyledAttributes(attrs, new int[]{android.R.attr.tint});
            // Keep defaults if not specified via XML
            a.recycle();
        }

        trayBgPaint.setStyle(Paint.Style.FILL);
        trayBgPaint.setColor(Color.parseColor("#161E31"));
        trayBgPaint.setPathEffect(new CornerPathEffect(10f * d));

        trayBorderPaint.setStyle(Paint.Style.STROKE);
        trayBorderPaint.setStrokeWidth(1.5f * d);
        trayBorderPaint.setPathEffect(new CornerPathEffect(10f * d));

        tokenShadowPaint.setStyle(Paint.Style.FILL);
        tokenShadowPaint.setColor(Color.parseColor("#080C16"));
        tokenShadowPaint.setPathEffect(new CornerPathEffect(2f * d));

        tokenFillPaint.setStyle(Paint.Style.FILL);
        tokenFillPaint.setPathEffect(new CornerPathEffect(2f * d));

        tokenSlotPaint.setStyle(Paint.Style.FILL);
        tokenSlotPaint.setColor(Color.parseColor("#0E1422"));
        tokenSlotPaint.setPathEffect(new CornerPathEffect(2f * d));

        applyAccentColor(accentColor);
    }

    public void setAccentColor(int color) {
        this.accentColor = color;
        applyAccentColor(color);
        invalidate();
    }

    public void setInvertVertical(boolean invert) {
        this.invertVertical = invert;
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
        trayBorderPaint.setColor(Color.argb(120, Color.red(color), Color.green(color), Color.blue(color)));
        tokenFillPaint.setColor(color);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 4f || h <= 4f) return;

        float pad = Math.min(w, h) * 0.08f;
        trayPath.reset();
        if (!invertVertical) {
            // Top-left style: wide at top, pointing down
            trayPath.moveTo(pad, pad);
            trayPath.lineTo(w - pad, pad);
            trayPath.lineTo(w * 0.5f, h - pad);
        } else {
            // Bottom-right style: pointing up, wide at bottom
            trayPath.moveTo(w * 0.5f, pad);
            trayPath.lineTo(w - pad, h - pad);
            trayPath.lineTo(pad, h - pad);
        }
        trayPath.close();

        canvas.drawPath(trayPath, trayBgPaint);
        canvas.drawPath(trayPath, trayBorderPaint);

        // Draw 21 triangular token slots in 6 rows (6+5+4+3+2+1 or 1+2+3+4+5+6)
        int rows = 6;
        float innerTop = pad + h * 0.10f;
        float innerH = h - pad * 2f - h * 0.16f;
        float rowH = innerH / rows;
        float tokR = Math.min(w / 14f, rowH * 0.44f);
        float colStep = tokR * 2.15f;

        int index = 0;
        for (int r = 0; r < rows; r++) {
            int countInRow = invertVertical ? (r + 1) : (rows - r);
            float cy = innerTop + (r + 0.5f) * rowH;
            float rowWidth = (countInRow - 1) * colStep;
            float startX = (w - rowWidth) * 0.5f;

            for (int c = 0; c < countInRow; c++) {
                float cx = startX + c * colStep;
                boolean filled = index < remainingCount;
                drawSmallTriangle(canvas, cx, cy + 1.5f, tokR, tokenShadowPaint, !invertVertical);
                drawSmallTriangle(canvas, cx, cy, tokR, filled ? tokenFillPaint : tokenSlotPaint, !invertVertical);
                index++;
            }
        }
    }

    private void drawSmallTriangle(Canvas canvas, float cx, float cy, float r, Paint paint, boolean pointDown) {
        tokenPath.reset();
        float dir = pointDown ? 1f : -1f;
        tokenPath.moveTo(cx - r * 0.88f, cy - dir * r * 0.55f);
        tokenPath.lineTo(cx + r * 0.88f, cy - dir * r * 0.55f);
        tokenPath.lineTo(cx, cy + dir * r * 0.78f);
        tokenPath.close();
        canvas.drawPath(tokenPath, paint);
    }
}
