package com.zez.app.games.trianglechain;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Custom Canvas board for Triangle Chain inspired by the Triango reference:
 * dark-navy beveled hex board, recessed Y-shaped peg sockets, glowing cyan & coral-red bands,
 * pulsing destination peg rings, and authoritative-diff triangle pop + band snap animations.
 */
public class TriangleChainBoardView extends View {

    public interface OnBandSelectedListener {
        void onBandSelected(int startPegId, int endPegId);
    }

    public static final int COLOR_P1_CYAN = Color.parseColor("#22B8FF");
    public static final int COLOR_P2_CORAL = Color.parseColor("#FF4D4D");

    private TriangleChainBoardConfig.Topology topology =
            TriangleChainBoardConfig.getTopology(TriangleChainBoardConfig.BOARD_STANDARD_61);
    private TriangleChainModels.SessionState sessionState;
    private boolean interactionEnabled = false;
    private OnBandSelectedListener bandListener;

    private float[] pegScreenX;
    private float[] pegScreenY;
    private float boardScale = 1f;
    private float boardCenterX = 0f;
    private float boardCenterY = 0f;
    private float pegRadiusPx = 12f;

    private int selectedStartPegId = -1;
    private Set<Integer> validTargetPegIds = Collections.emptySet();
    private boolean isDragging = false;
    private float dragX = 0f;
    private float dragY = 0f;
    private int hoverTargetPegId = -1;

    // Animation state (purely visual, driven by authoritative diffs)
    private final Set<Integer> animatingTriangleIds = new HashSet<>();
    private float triAnimProgress = 1f;
    private ValueAnimator claimAnimator;
    private int animatingBandIndex = -1;
    private float bandAnimProgress = 1f;
    private ValueAnimator bandAnimator;
    private float targetPulsePhase = 0f;
    private ValueAnimator pulseAnimator;

    // Pre-allocated Paints & Paths (zero allocations in onDraw)
    private final Paint hexShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hexOuterBevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hexInnerBoardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hexRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint triShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p1TriTokenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p2TriTokenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint triHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint p1GlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p2GlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p1BandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p2BandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bandCoreHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint previewValidGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint previewValidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint previewInvalidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint pegYBevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegYGroovePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegTargetGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegTargetPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegSelectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path hexPathShadow = new Path();
    private final Path hexPathOuter = new Path();
    private final Path hexPathInner = new Path();
    private final Path triPath = new Path();

    private static final float COS_30 = 0.8660254f;
    private static final float SIN_30 = 0.5f;

    public TriangleChainBoardView(Context context) {
        super(context);
        init();
    }

    public TriangleChainBoardView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TriangleChainBoardView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        float d = getResources().getDisplayMetrics().density;
        CornerPathEffect hexCorner = new CornerPathEffect(14f * d);
        CornerPathEffect triCorner = new CornerPathEffect(3.2f * d);

        hexShadowPaint.setStyle(Paint.Style.FILL);
        hexShadowPaint.setColor(Color.parseColor("#080C16"));
        hexShadowPaint.setPathEffect(hexCorner);

        hexOuterBevelPaint.setStyle(Paint.Style.FILL);
        hexOuterBevelPaint.setColor(Color.parseColor("#161E32"));
        hexOuterBevelPaint.setPathEffect(hexCorner);

        hexInnerBoardPaint.setStyle(Paint.Style.FILL);
        hexInnerBoardPaint.setColor(Color.parseColor("#212A42"));
        hexInnerBoardPaint.setPathEffect(hexCorner);

        hexRimPaint.setStyle(Paint.Style.STROKE);
        hexRimPaint.setStrokeWidth(1.5f * d);
        hexRimPaint.setColor(Color.parseColor("#384666"));
        hexRimPaint.setPathEffect(hexCorner);

        triShadowPaint.setStyle(Paint.Style.FILL);
        triShadowPaint.setColor(Color.argb(185, 8, 12, 22));
        triShadowPaint.setPathEffect(triCorner);

        p1TriTokenPaint.setStyle(Paint.Style.FILL);
        p1TriTokenPaint.setColor(COLOR_P1_CYAN);
        p1TriTokenPaint.setPathEffect(triCorner);

        p2TriTokenPaint.setStyle(Paint.Style.FILL);
        p2TriTokenPaint.setColor(COLOR_P2_CORAL);
        p2TriTokenPaint.setPathEffect(triCorner);

        triHighlightPaint.setStyle(Paint.Style.FILL);
        triHighlightPaint.setColor(Color.argb(55, 255, 255, 255));
        triHighlightPaint.setPathEffect(triCorner);

        p1GlowPaint.setStyle(Paint.Style.STROKE);
        p1GlowPaint.setStrokeCap(Paint.Cap.ROUND);
        p1GlowPaint.setStrokeWidth(11.5f * d);
        p1GlowPaint.setColor(Color.argb(75, 34, 184, 255));

        p2GlowPaint.setStyle(Paint.Style.STROKE);
        p2GlowPaint.setStrokeCap(Paint.Cap.ROUND);
        p2GlowPaint.setStrokeWidth(11.5f * d);
        p2GlowPaint.setColor(Color.argb(75, 255, 77, 77));

        p1BandPaint.setStyle(Paint.Style.STROKE);
        p1BandPaint.setStrokeCap(Paint.Cap.ROUND);
        p1BandPaint.setStrokeWidth(4.8f * d);
        p1BandPaint.setColor(COLOR_P1_CYAN);

        p2BandPaint.setStyle(Paint.Style.STROKE);
        p2BandPaint.setStrokeCap(Paint.Cap.ROUND);
        p2BandPaint.setStrokeWidth(4.8f * d);
        p2BandPaint.setColor(COLOR_P2_CORAL);

        bandCoreHighlightPaint.setStyle(Paint.Style.STROKE);
        bandCoreHighlightPaint.setStrokeCap(Paint.Cap.ROUND);
        bandCoreHighlightPaint.setStrokeWidth(1.5f * d);
        bandCoreHighlightPaint.setColor(Color.argb(145, 255, 255, 255));

        previewValidGlowPaint.setStyle(Paint.Style.STROKE);
        previewValidGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        previewValidGlowPaint.setStrokeWidth(13f * d);
        previewValidGlowPaint.setColor(Color.argb(95, 34, 184, 255));

        previewValidPaint.setStyle(Paint.Style.STROKE);
        previewValidPaint.setStrokeCap(Paint.Cap.ROUND);
        previewValidPaint.setStrokeWidth(5.2f * d);
        previewValidPaint.setColor(COLOR_P1_CYAN);

        previewInvalidPaint.setStyle(Paint.Style.STROKE);
        previewInvalidPaint.setStrokeCap(Paint.Cap.ROUND);
        previewInvalidPaint.setStrokeWidth(3.5f * d);
        previewInvalidPaint.setColor(Color.argb(165, 245, 158, 11));

        pegYBevelPaint.setStyle(Paint.Style.STROKE);
        pegYBevelPaint.setStrokeCap(Paint.Cap.ROUND);
        pegYBevelPaint.setColor(Color.parseColor("#2E3A54"));

        pegYGroovePaint.setStyle(Paint.Style.STROKE);
        pegYGroovePaint.setStrokeCap(Paint.Cap.ROUND);
        pegYGroovePaint.setColor(Color.parseColor("#0A0F1A"));

        pegTargetGlowPaint.setStyle(Paint.Style.STROKE);
        pegTargetGlowPaint.setStrokeWidth(6.5f * d);
        pegTargetGlowPaint.setColor(Color.argb(95, 34, 184, 255));

        pegTargetPaint.setStyle(Paint.Style.STROKE);
        pegTargetPaint.setStrokeWidth(2.6f * d);
        pegTargetPaint.setColor(COLOR_P1_CYAN);

        pegSelectedPaint.setStyle(Paint.Style.FILL);
        pegSelectedPaint.setColor(COLOR_P1_CYAN);
    }

    public void setOnBandSelectedListener(OnBandSelectedListener listener) {
        this.bandListener = listener;
    }

    public void setInteractionEnabled(boolean enabled) {
        this.interactionEnabled = enabled;
        if (!enabled) {
            clearSelection();
        }
    }

    public void setSessionState(TriangleChainModels.SessionState state) {
        this.sessionState = state;
        if (state != null) {
            TriangleChainBoardConfig.Topology nextTopo = TriangleChainBoardConfig.getTopology(state.boardSize);
            if (nextTopo != topology) {
                topology = nextTopo;
                recomputePegCoordinates(getWidth(), getHeight());
            }
        }
        clearSelection();
        invalidate();
    }

    /**
     * Triggers non-blocking visual animations for newly claimed triangles and latest placed band
     * when authoritative state advances.
     */
    public void animateAuthoritativeUpdate(@Nullable Set<Integer> newlyClaimedIds, boolean animateLatestBand) {
        if (newlyClaimedIds != null && !newlyClaimedIds.isEmpty()) {
            animatingTriangleIds.clear();
            animatingTriangleIds.addAll(newlyClaimedIds);
            if (claimAnimator != null) claimAnimator.cancel();
            claimAnimator = ValueAnimator.ofFloat(0.25f, 1.0f);
            claimAnimator.setDuration(300);
            claimAnimator.setInterpolator(new OvershootInterpolator(1.35f));
            claimAnimator.addUpdateListener(anim -> {
                triAnimProgress = (float) anim.getAnimatedValue();
                invalidate();
            });
            claimAnimator.start();
        }
        if (animateLatestBand && sessionState != null && !sessionState.placedBands.isEmpty()) {
            animatingBandIndex = sessionState.placedBands.size() - 1;
            if (bandAnimator != null) bandAnimator.cancel();
            bandAnimator = ValueAnimator.ofFloat(0.15f, 1.0f);
            bandAnimator.setDuration(210);
            bandAnimator.setInterpolator(new DecelerateInterpolator());
            bandAnimator.addUpdateListener(anim -> {
                bandAnimProgress = (float) anim.getAnimatedValue();
                invalidate();
            });
            bandAnimator.start();
        }
    }

    private void startTargetPulse() {
        if (pulseAnimator != null && pulseAnimator.isRunning()) return;
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f);
        pulseAnimator.setDuration(900);
        pulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnimator.addUpdateListener(anim -> {
            targetPulsePhase = (float) anim.getAnimatedValue();
            invalidate();
        });
        pulseAnimator.start();
    }

    private void stopTargetPulse() {
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
            pulseAnimator = null;
        }
        targetPulsePhase = 0f;
    }

    private void clearSelection() {
        selectedStartPegId = -1;
        validTargetPegIds = Collections.emptySet();
        isDragging = false;
        hoverTargetPegId = -1;
        stopTargetPulse();
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopTargetPulse();
        if (claimAnimator != null) {
            claimAnimator.cancel();
            claimAnimator = null;
        }
        if (bandAnimator != null) {
            bandAnimator.cancel();
            bandAnimator = null;
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        int size = (h > 0) ? Math.min(w, h) : w;
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        recomputePegCoordinates(w, h);
    }

    private void recomputePegCoordinates(int w, int h) {
        if (w <= 0 || h <= 0 || topology == null) return;
        float pad = Math.min(w, h) * 0.088f;
        float usableW = Math.max(1f, w - pad * 2f);
        float usableH = Math.max(1f, h - pad * 2f);
        float scaleX = usableW / Math.max(1f, topology.maxAbsX * 2f);
        float scaleY = usableH / Math.max(1f, topology.maxAbsY * 2f);
        boardScale = Math.min(scaleX, scaleY);
        boardCenterX = w / 2f;
        boardCenterY = h / 2f;
        pegRadiusPx = Math.max(9.5f, boardScale * 0.21f);
        pegYBevelPaint.setStrokeWidth(pegRadiusPx * 0.72f);
        pegYGroovePaint.setStrokeWidth(pegRadiusPx * 0.56f);

        int count = topology.pegs.size();
        pegScreenX = new float[count];
        pegScreenY = new float[count];
        for (int i = 0; i < count; i++) {
            TriangleChainBoardConfig.Peg peg = topology.pegs.get(i);
            pegScreenX[i] = boardCenterX + peg.x * boardScale;
            pegScreenY[i] = boardCenterY + peg.y * boardScale;
        }

        // Build 3D beveled rounded hexagonal board paths (pointy-left/right, flat-top/bottom)
        float outerR = Math.min(w, h) * 0.492f;
        float innerR = outerR * 0.94f;
        float d = getResources().getDisplayMetrics().density;
        buildHexPath(hexPathShadow, boardCenterX, boardCenterY + 8f * d, outerR);
        buildHexPath(hexPathOuter, boardCenterX, boardCenterY + 3f * d, outerR);
        buildHexPath(hexPathInner, boardCenterX, boardCenterY, innerR);
    }

    private void buildHexPath(Path path, float cx, float cy, float radius) {
        path.reset();
        for (int i = 0; i < 6; i++) {
            double angle = Math.toRadians(60.0 * i);
            float vx = cx + (float) (radius * Math.cos(angle));
            float vy = cy + (float) (radius * Math.sin(angle));
            if (i == 0) path.moveTo(vx, vy);
            else path.lineTo(vx, vy);
        }
        path.close();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (pegScreenX == null || topology == null) return;

        // 0. 3D-beveled rounded hexagonal board base (clean surface matching Triango)
        canvas.drawPath(hexPathShadow, hexShadowPaint);
        canvas.drawPath(hexPathOuter, hexOuterBevelPaint);
        canvas.drawPath(hexPathInner, hexInnerBoardPaint);
        canvas.drawPath(hexPathInner, hexRimPaint);

        // 1. Recessed 3-pronged Y-shaped peg sockets (drawn below bands & tokens)
        float grooveLen = pegRadiusPx * 0.92f;
        for (int i = 0; i < topology.pegs.size(); i++) {
            float px = pegScreenX[i];
            float py = pegScreenY[i];
            // Subtle bevel rim behind Y-slot
            canvas.drawLine(px, py + 1.5f, px, py - grooveLen + 1.5f, pegYBevelPaint);
            canvas.drawLine(px, py + 1.5f, px + grooveLen * COS_30, py + grooveLen * SIN_30 + 1.5f, pegYBevelPaint);
            canvas.drawLine(px, py + 1.5f, px - grooveLen * COS_30, py + grooveLen * SIN_30 + 1.5f, pegYBevelPaint);
            // Deep recessed Y-groove
            canvas.drawLine(px, py, px, py - grooveLen, pegYGroovePaint);
            canvas.drawLine(px, py, px + grooveLen * COS_30, py + grooveLen * SIN_30, pegYGroovePaint);
            canvas.drawLine(px, py, px - grooveLen * COS_30, py + grooveLen * SIN_30, pegYGroovePaint);
        }

        // 2. Claimed triangles with 3D rounded wedge tokens & pop animation
        if (sessionState != null && !sessionState.triangleOwners.isEmpty()) {
            for (TriangleChainBoardConfig.Triangle tri : topology.triangles) {
                Integer owner = sessionState.triangleOwners.get(tri.id);
                if (owner == null) continue;
                float x0 = pegScreenX[tri.p0], y0 = pegScreenY[tri.p0];
                float x1 = pegScreenX[tri.p1], y1 = pegScreenY[tri.p1];
                float x2 = pegScreenX[tri.p2], y2 = pegScreenY[tri.p2];
                float cx = (x0 + x1 + x2) / 3f;
                float cy = (y0 + y1 + y2) / 3f;

                float scale = animatingTriangleIds.contains(tri.id) ? triAnimProgress : 1.0f;
                float tokScale = scale * 0.56f;

                // Drop shadow beneath token
                triPath.reset();
                triPath.moveTo(cx + (x0 - cx) * tokScale, cy + 3f + (y0 - cy) * tokScale);
                triPath.lineTo(cx + (x1 - cx) * tokScale, cy + 3f + (y1 - cy) * tokScale);
                triPath.lineTo(cx + (x2 - cx) * tokScale, cy + 3f + (y2 - cy) * tokScale);
                triPath.close();
                canvas.drawPath(triPath, triShadowPaint);

                // Crisp 3D wedge token
                triPath.reset();
                triPath.moveTo(cx + (x0 - cx) * tokScale, cy + (y0 - cy) * tokScale);
                triPath.lineTo(cx + (x1 - cx) * tokScale, cy + (y1 - cy) * tokScale);
                triPath.lineTo(cx + (x2 - cx) * tokScale, cy + (y2 - cy) * tokScale);
                triPath.close();
                canvas.drawPath(triPath, owner == 0 ? p1TriTokenPaint : p2TriTokenPaint);

                // Subtle top highlight facet
                float hiScale = tokScale * 0.55f;
                triPath.reset();
                triPath.moveTo(cx + (x0 - cx) * hiScale, cy - 1.5f + (y0 - cy) * hiScale);
                triPath.lineTo(cx + (x1 - cx) * hiScale, cy - 1.5f + (y1 - cy) * hiScale);
                triPath.lineTo(cx + (x2 - cx) * hiScale, cy - 1.5f + (y2 - cy) * hiScale);
                triPath.close();
                canvas.drawPath(triPath, triHighlightPaint);
            }
        }

        // 3. Placed 4-peg glowing neon bands
        if (sessionState != null) {
            for (int b = 0; b < sessionState.placedBands.size(); b++) {
                TriangleChainModels.PlacedBand band = sessionState.placedBands.get(b);
                if (band.startPegId < 0 || band.startPegId >= pegScreenX.length) continue;
                if (band.endPegId < 0 || band.endPegId >= pegScreenX.length) continue;

                float sx = pegScreenX[band.startPegId];
                float sy = pegScreenY[band.startPegId];
                float ex = pegScreenX[band.endPegId];
                float ey = pegScreenY[band.endPegId];
                if (b == animatingBandIndex && bandAnimProgress < 1.0f) {
                    ex = sx + (ex - sx) * bandAnimProgress;
                    ey = sy + (ey - sy) * bandAnimProgress;
                }
                Paint glow = band.playerIndex == 0 ? p1GlowPaint : p2GlowPaint;
                Paint core = band.playerIndex == 0 ? p1BandPaint : p2BandPaint;
                canvas.drawLine(sx, sy, ex, ey, glow);
                canvas.drawLine(sx, sy, ex, ey, core);
                canvas.drawLine(sx, sy, ex, ey, bandCoreHighlightPaint);
            }
        }

        // 4. Interactive drag / selection preview
        if (interactionEnabled && selectedStartPegId >= 0) {
            float sx = pegScreenX[selectedStartPegId];
            float sy = pegScreenY[selectedStartPegId];
            if (hoverTargetPegId >= 0 && validTargetPegIds.contains(hoverTargetPegId)) {
                float ex = pegScreenX[hoverTargetPegId];
                float ey = pegScreenY[hoverTargetPegId];
                canvas.drawLine(sx, sy, ex, ey, previewValidGlowPaint);
                canvas.drawLine(sx, sy, ex, ey, previewValidPaint);
                canvas.drawLine(sx, sy, ex, ey, bandCoreHighlightPaint);
            } else if (isDragging) {
                canvas.drawLine(sx, sy, dragX, dragY, previewInvalidPaint);
            }
        }

        // 5. Active selection & pulsing destination peg halos (matching Triango 00:03)
        if (interactionEnabled && selectedStartPegId >= 0) {
            for (int i = 0; i < topology.pegs.size(); i++) {
                float px = pegScreenX[i];
                float py = pegScreenY[i];
                if (i == selectedStartPegId) {
                    canvas.drawCircle(px, py, pegRadiusPx * 1.45f, pegTargetGlowPaint);
                    canvas.drawCircle(px, py, pegRadiusPx * 0.72f, pegSelectedPaint);
                } else if (validTargetPegIds.contains(i)) {
                    float pulseBoost = 1.22f + 0.28f * targetPulsePhase;
                    float ringR = (i == hoverTargetPegId) ? pegRadiusPx * 1.65f : pegRadiusPx * pulseBoost;
                    canvas.drawCircle(px, py, ringR + 2f, pegTargetGlowPaint);
                    canvas.drawCircle(px, py, ringR, pegTargetPaint);
                    canvas.drawCircle(px, py, pegRadiusPx * 0.48f, pegSelectedPaint);
                }
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!interactionEnabled || pegScreenX == null) {
            return super.onTouchEvent(event);
        }
        float x = event.getX();
        float y = event.getY();
        int nearest = findNearestPeg(x, y, boardScale * 0.54f);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (selectedStartPegId >= 0 && nearest >= 0 && validTargetPegIds.contains(nearest)) {
                    int start = selectedStartPegId;
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    clearSelection();
                    if (bandListener != null) bandListener.onBandSelected(start, nearest);
                    return true;
                }
                if (nearest >= 0) {
                    Set<Integer> covered = sessionState != null ? sessionState.coveredEdges : new HashSet<>();
                    Set<Integer> targets = topology.findValidTargetsForPeg(nearest, covered);
                    if (!targets.isEmpty()) {
                        selectedStartPegId = nearest;
                        validTargetPegIds = targets;
                        isDragging = true;
                        dragX = x;
                        dragY = y;
                        hoverTargetPegId = -1;
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        startTargetPulse();
                        invalidate();
                        return true;
                    }
                }
                clearSelection();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (selectedStartPegId >= 0 && isDragging) {
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    dragX = x;
                    dragY = y;
                    hoverTargetPegId = (nearest >= 0 && validTargetPegIds.contains(nearest)) ? nearest : -1;
                    invalidate();
                    return true;
                }
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (selectedStartPegId >= 0 && isDragging) {
                    isDragging = false;
                    if (hoverTargetPegId >= 0 && validTargetPegIds.contains(hoverTargetPegId)) {
                        int start = selectedStartPegId;
                        int end = hoverTargetPegId;
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        clearSelection();
                        if (bandListener != null) bandListener.onBandSelected(start, end);
                        return true;
                    }
                    invalidate();
                    return true;
                }
                break;
        }
        return super.onTouchEvent(event);
    }

    private int findNearestPeg(float x, float y, float maxDist) {
        if (pegScreenX == null) return -1;
        float bestDistSq = maxDist * maxDist;
        int bestId = -1;
        for (int i = 0; i < pegScreenX.length; i++) {
            float dx = x - pegScreenX[i];
            float dy = y - pegScreenY[i];
            float dSq = dx * dx + dy * dy;
            if (dSq <= bestDistSq) {
                bestDistSq = dSq;
                bestId = i;
            }
        }
        return bestId;
    }
}
