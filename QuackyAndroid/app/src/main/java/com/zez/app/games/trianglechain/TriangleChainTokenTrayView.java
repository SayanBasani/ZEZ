package com.zez.app.games.trianglechain;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Tilted corner triangular token rack matching the Triango reference:
 * - Top-left tray (pointRight = true): vertical left edge, apex pointing right.
 * - Bottom-right tray (pointRight = false): vertical right edge, apex pointing left.
 * Caches static triangular chassis & 21 recessed empty sockets to an offscreen Bitmap
 * so active turn glow and filled token rendering require zero allocations per frame.
 */
public class TriangleChainTokenTrayView extends View {

    public static final int TOTAL_TOKENS = TriangleChainBoardConfig.TARGET_SCORE; // 21
    private static final float COS_60 = 0.5f;
    private static final float SIN_60 = 0.8660254f;

    private int accentColor = Color.parseColor("#22B8FF");
    private int remainingCount = TOTAL_TOKENS;
    private boolean pointRight = true;
    private boolean activeTurn = false;
    private float glowPhase = 0f;
    private ValueAnimator glowAnimator;
    private final Set<Integer> inFlightHiddenSlots = new HashSet<>();

    private final Paint trayShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trayBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trayGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trayBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenSlotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path trayShadowPath = new Path();
    private final Path trayPath = new Path();
    private final float[] slotX = new float[TOTAL_TOKENS];
    private final float[] slotY = new float[TOTAL_TOKENS];
    private float cachedTokArm = 10f;
    private final int[] tempWinLoc = new int[2];

    private Bitmap staticTrayBitmap;
    private Canvas staticTrayCanvas;
    private Bitmap staticGlowBitmap;
    private Canvas staticGlowCanvas;
    private Bitmap staticActiveBorderBitmap;
    private Canvas staticActiveBorderCanvas;
    private Bitmap staticInactiveBorderBitmap;
    private Canvas staticInactiveBorderCanvas;
    private final Paint bitmapAlphaPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private boolean staticTrayDirty = true;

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

        trayGlowPaint.setStyle(Paint.Style.STROKE);
        trayGlowPaint.setStrokeWidth(6.0f * d);
        trayGlowPaint.setPathEffect(trayCorner);

        trayBorderPaint.setStyle(Paint.Style.STROKE);
        trayBorderPaint.setStrokeWidth(1.5f * d);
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
        if (this.accentColor != color) {
            this.accentColor = color;
            applyAccentColor(color);
            staticTrayDirty = true;
            invalidate();
        }
    }

    /**
     * @param invert true for bottom-right tray (pointing left); false for top-left tray (pointing right).
     */
    public void setInvertVertical(boolean invert) {
        boolean nextPointRight = !invert;
        if (this.pointRight != nextPointRight) {
            this.pointRight = nextPointRight;
            staticTrayDirty = true;
            invalidate();
        }
    }

    public void setRemainingCount(int remaining) {
        int clamped = Math.max(0, Math.min(TOTAL_TOKENS, remaining));
        if (this.remainingCount != clamped) {
            this.remainingCount = clamped;
            invalidate();
        }
    }

    public int getRemainingCount() {
        return remainingCount;
    }

    public void setInFlightHiddenSlots(@Nullable Set<Integer> hiddenSlots) {
        inFlightHiddenSlots.clear();
        if (hiddenSlots != null && !hiddenSlots.isEmpty()) {
            inFlightHiddenSlots.addAll(hiddenSlots);
        }
        invalidate();
    }

    public static boolean isSlotFilled(int slotIndex, int remainingCount, boolean pointRight) {
        int clamped = Math.max(0, Math.min(TOTAL_TOKENS, remainingCount));
        if (slotIndex < 0 || slotIndex >= TOTAL_TOKENS) return false;
        if (pointRight) {
            return slotIndex < clamped;
        } else {
            int consumed = TOTAL_TOKENS - clamped;
            return slotIndex >= consumed;
        }
    }

    public static int getConsumedSlotIndex(int previousRemaining, int stepOffset, boolean pointRight) {
        int targetRemaining = Math.max(1, Math.min(TOTAL_TOKENS, previousRemaining - stepOffset));
        if (pointRight) {
            return targetRemaining - 1;
        } else {
            return TOTAL_TOKENS - targetRemaining;
        }
    }

    public float getTokenArmPx() {
        float w = getWidth();
        float h = getHeight();
        if (w <= 4f || h <= 4f) return 10f;
        float pad = Math.min(w, h) * 0.06f;
        float innerW = w - pad * 2f - w * 0.14f;
        float colStep = innerW / 6f;
        return Math.min(colStep * 0.25f, h / 23f);
    }

    public boolean getSlotCenterInWindow(int slotIndex, int[] outXY) {
        if (outXY == null || outXY.length < 2) return false;
        float w = getWidth();
        float h = getHeight();
        if (w <= 4f || h <= 4f || slotIndex < 0 || slotIndex >= TOTAL_TOKENS) return false;

        ensureStaticTrayBitmap();
        getLocationInWindow(tempWinLoc);
        outXY[0] = Math.round(tempWinLoc[0] + slotX[slotIndex]);
        outXY[1] = Math.round(tempWinLoc[1] + slotY[slotIndex]);
        return true;
    }

    public void setActiveTurn(boolean active) {
        if (this.activeTurn == active) {
            if (active && (glowAnimator == null || !glowAnimator.isRunning())) {
                startGlowAnimator();
            }
            return;
        }
        this.activeTurn = active;
        if (active) {
            startGlowAnimator();
        } else {
            stopGlowAnimator();
        }
        invalidate();
    }

    public void restartGlowIfNeeded() {
        if (activeTurn) {
            startGlowAnimator();
            invalidate();
        }
    }

    public boolean isActiveTurn() {
        return activeTurn;
    }

    private void startGlowAnimator() {
        if (areSystemAnimationsDisabled()) {
            glowPhase = 0.7f;
            return;
        }
        if (glowAnimator != null && glowAnimator.isRunning()) return;
        glowAnimator = ValueAnimator.ofFloat(0f, 1f);
        glowAnimator.setDuration(1100L);
        glowAnimator.setRepeatCount(ValueAnimator.INFINITE);
        glowAnimator.setRepeatMode(ValueAnimator.REVERSE);
        glowAnimator.addUpdateListener(anim -> {
            glowPhase = (float) anim.getAnimatedValue();
            invalidate();
        });
        glowAnimator.start();
    }

    public void stopGlowAnimator() {
        if (glowAnimator != null) {
            glowAnimator.cancel();
            glowAnimator = null;
        }
        glowPhase = 0f;
    }

    private boolean areSystemAnimationsDisabled() {
        if (!ValueAnimator.areAnimatorsEnabled()) return true;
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
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 4 && h > 4) {
            allocateStaticBitmaps(w, h);
            staticTrayDirty = true;
            ensureStaticTrayBitmap();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopGlowAnimator();
        recycleStaticBitmaps();
    }

    private void allocateStaticBitmaps(int w, int h) {
        recycleStaticBitmaps();
        staticTrayBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        staticTrayCanvas = new Canvas(staticTrayBitmap);
        staticGlowBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        staticGlowCanvas = new Canvas(staticGlowBitmap);
        staticActiveBorderBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        staticActiveBorderCanvas = new Canvas(staticActiveBorderBitmap);
        staticInactiveBorderBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        staticInactiveBorderCanvas = new Canvas(staticInactiveBorderBitmap);
    }

    private void recycleStaticBitmaps() {
        if (staticTrayBitmap != null) {
            staticTrayBitmap.recycle();
            staticTrayBitmap = null;
            staticTrayCanvas = null;
        }
        if (staticGlowBitmap != null) {
            staticGlowBitmap.recycle();
            staticGlowBitmap = null;
            staticGlowCanvas = null;
        }
        if (staticActiveBorderBitmap != null) {
            staticActiveBorderBitmap.recycle();
            staticActiveBorderBitmap = null;
            staticActiveBorderCanvas = null;
        }
        if (staticInactiveBorderBitmap != null) {
            staticInactiveBorderBitmap.recycle();
            staticInactiveBorderBitmap = null;
            staticInactiveBorderCanvas = null;
        }
    }

    private void applyAccentColor(int color) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        int tintedBase = Color.rgb(
                Math.min(255, (int) (0x16 * 0.84f + r * 0.16f)),
                Math.min(255, (int) (0x20 * 0.84f + g * 0.16f)),
                Math.min(255, (int) (0x34 * 0.84f + b * 0.16f))
        );
        trayBgPaint.setColor(tintedBase);
        trayBorderPaint.setColor(Color.argb(175, r, g, b));
        trayGlowPaint.setColor(Color.argb(85, r, g, b));
        tokenFillPaint.setColor(color);
    }

    private void ensureStaticTrayBitmap() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 4 || h <= 4) return;
        if (staticTrayBitmap == null || staticGlowBitmap == null
                || staticActiveBorderBitmap == null || staticInactiveBorderBitmap == null
                || staticTrayBitmap.getWidth() != w || staticTrayBitmap.getHeight() != h) {
            allocateStaticBitmaps(w, h);
            staticTrayDirty = true;
        }
        if (!staticTrayDirty || staticTrayCanvas == null) return;

        staticTrayBitmap.eraseColor(Color.TRANSPARENT);
        staticGlowBitmap.eraseColor(Color.TRANSPARENT);
        staticActiveBorderBitmap.eraseColor(Color.TRANSPARENT);
        staticInactiveBorderBitmap.eraseColor(Color.TRANSPARENT);
        float pad = Math.min(w, h) * 0.06f;
        float d = getResources().getDisplayMetrics().density;

        buildTrianglePath(trayShadowPath, w, h, pad, 4f * d);
        buildTrianglePath(trayPath, w, h, pad, 0f);

        staticTrayCanvas.drawPath(trayShadowPath, trayShadowPaint);
        staticTrayCanvas.drawPath(trayPath, trayBgPaint);

        int accentR = Color.red(accentColor);
        int accentG = Color.green(accentColor);
        int accentB = Color.blue(accentColor);
        trayGlowPaint.setColor(Color.argb(255, accentR, accentG, accentB));
        staticGlowCanvas.drawPath(trayPath, trayGlowPaint);

        trayBorderPaint.setStrokeWidth(2.2f * d);
        trayBorderPaint.setColor(Color.argb(240, accentR, accentG, accentB));
        staticActiveBorderCanvas.drawPath(trayPath, trayBorderPaint);

        trayBorderPaint.setStrokeWidth(1.4f * d);
        trayBorderPaint.setColor(Color.argb(95, accentR, accentG, accentB));
        staticInactiveBorderCanvas.drawPath(trayPath, trayBorderPaint);

        int cols = 6;
        float innerW = w - pad * 2f - w * 0.14f;
        float innerLeft = pointRight ? (pad + w * 0.04f) : (pad + w * 0.10f);
        float colStep = innerW / cols;
        cachedTokArm = Math.min(colStep * 0.25f, h / 23f);

        tokenShadowPaint.setStrokeWidth(cachedTokArm * 0.72f);
        tokenFillPaint.setStrokeWidth(cachedTokArm * 0.58f);
        tokenSlotPaint.setStrokeWidth(cachedTokArm * 0.58f);
        tokenHighlightPaint.setStrokeWidth(cachedTokArm * 0.20f);

        float rowStep = cachedTokArm * 2.85f;
        int index = 0;
        for (int c = 0; c < cols; c++) {
            int countInCol = pointRight ? (cols - c) : (c + 1);
            float cx = innerLeft + (c + 0.5f) * colStep;
            float colHeight = (countInCol - 1) * rowStep;
            float startY = (h - colHeight) * 0.5f;
            for (int r = 0; r < countInCol && index < TOTAL_TOKENS; r++) {
                float cy = startY + r * rowStep;
                slotX[index] = cx;
                slotY[index] = cy;
                drawYToken(staticTrayCanvas, cx, cy, cachedTokArm, tokenSlotPaint);
                index++;
            }
        }
        staticTrayDirty = false;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 4f || h <= 4f) return;

        ensureStaticTrayBitmap();
        if (staticTrayBitmap != null) {
            canvas.drawBitmap(staticTrayBitmap, 0f, 0f, null);
        }

        if (activeTurn) {
            if (staticGlowBitmap != null) {
                bitmapAlphaPaint.setAlpha(Math.round(55 + 80 * glowPhase));
                canvas.drawBitmap(staticGlowBitmap, 0f, 0f, bitmapAlphaPaint);
            }
            if (staticActiveBorderBitmap != null) {
                canvas.drawBitmap(staticActiveBorderBitmap, 0f, 0f, null);
            }
        } else if (staticInactiveBorderBitmap != null) {
            canvas.drawBitmap(staticInactiveBorderBitmap, 0f, 0f, null);
        }

        for (int index = 0; index < TOTAL_TOKENS; index++) {
            boolean filled = isSlotFilled(index, remainingCount, pointRight)
                    && !inFlightHiddenSlots.contains(index);
            if (filled) {
                float cx = slotX[index];
                float cy = slotY[index];
                drawYToken(canvas, cx, cy + 1.5f, cachedTokArm, tokenShadowPaint);
                drawYToken(canvas, cx, cy, cachedTokArm, tokenFillPaint);
                drawYToken(canvas, cx, cy - 0.8f, cachedTokArm * 0.85f, tokenHighlightPaint);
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
