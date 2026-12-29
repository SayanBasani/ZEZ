package com.zez.app.games.trianglechain;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.Bundle;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import com.zez.app.games.GameAudioManager;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Custom Canvas board for Triangle Chain inspired by the Triango reference:
 * dark-navy beveled hex board cached to an offscreen Bitmap, raised 3D peg caps over bands,
 * translucent triangle interior fills + colorblind symbols, P1/P2 turn-colored drag previews,
 * enlarged >=24dp peg hit targets, hover-snap haptics, and ANIMATOR_DURATION_SCALE support.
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
    private int activeTurnPlayerIndex = 0;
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
    private final Set<Integer> inFlightHiddenTriangleIds = new HashSet<>();
    private float triAnimProgress = 1f;
    private ValueAnimator claimAnimator;
    private int animatingBandIndex = -1;
    private float bandAnimProgress = 1f;
    private ValueAnimator bandAnimator;
    private float targetPulsePhase = 0f;
    private ValueAnimator pulseAnimator;

    // Pre-allocated Paints, Paths & buffers (zero allocations in onDraw)
    private final Paint hexShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hexOuterBevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hexInnerBoardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hexRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint latticeGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegSocketRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint p1TriFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p2TriFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint triTokenShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p1TriTokenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p2TriTokenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint triTokenHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint colorblindSymbolPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint p1GlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p2GlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p1BandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p2BandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bandInnerHollowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint previewValidGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint previewValidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint previewInvalidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint pegYBevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegYGroovePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegCapShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegCapBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegCapRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegTargetGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegTargetPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegSelectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path hexPathShadow = new Path();
    private final Path hexPathOuter = new Path();
    private final Path hexPathInner = new Path();
    private final Path triPath = new Path();
    private final Path symbolPath = new Path();
    private final int[] tempWinLoc = new int[2];
    private final Set<Integer> fallbackEmptyEdges = Collections.emptySet();
    private PegTouchHelper pegTouchHelper;

    private Bitmap staticBoardBitmap;
    private Canvas staticBoardCanvas;
    private Bitmap staticPegCapsBitmap;
    private Canvas staticPegCapsCanvas;
    private boolean staticBoardDirty = true;

    private static final float COS_60 = 0.5f;
    private static final float SIN_60 = 0.8660254f;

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
        CornerPathEffect hexCorner = new CornerPathEffect(16f * d);

        hexShadowPaint.setStyle(Paint.Style.FILL);
        hexShadowPaint.setColor(Color.parseColor("#080B14"));
        hexShadowPaint.setPathEffect(hexCorner);

        hexOuterBevelPaint.setStyle(Paint.Style.FILL);
        hexOuterBevelPaint.setColor(Color.parseColor("#1B2338"));
        hexOuterBevelPaint.setPathEffect(hexCorner);

        hexInnerBoardPaint.setStyle(Paint.Style.FILL);
        hexInnerBoardPaint.setColor(Color.parseColor("#232C44"));
        hexInnerBoardPaint.setPathEffect(hexCorner);

        hexRimPaint.setStyle(Paint.Style.STROKE);
        hexRimPaint.setStrokeWidth(1.6f * d);
        hexRimPaint.setColor(Color.parseColor("#475569"));
        hexRimPaint.setPathEffect(hexCorner);

        latticeGridPaint.setStyle(Paint.Style.STROKE);
        latticeGridPaint.setStrokeCap(Paint.Cap.ROUND);
        latticeGridPaint.setStrokeWidth(1.15f * d);
        latticeGridPaint.setColor(Color.argb(40, 148, 163, 184));

        pegSocketRimPaint.setStyle(Paint.Style.STROKE);
        pegSocketRimPaint.setStrokeWidth(1.2f * d);
        pegSocketRimPaint.setColor(Color.parseColor("#3B4A6B"));

        p1TriFillPaint.setStyle(Paint.Style.FILL);
        p1TriFillPaint.setColor(Color.argb(44, 34, 184, 255));

        p2TriFillPaint.setStyle(Paint.Style.FILL);
        p2TriFillPaint.setColor(Color.argb(44, 255, 77, 77));

        triTokenShadowPaint.setStyle(Paint.Style.STROKE);
        triTokenShadowPaint.setStrokeCap(Paint.Cap.ROUND);
        triTokenShadowPaint.setColor(Color.argb(200, 8, 12, 22));

        p1TriTokenPaint.setStyle(Paint.Style.STROKE);
        p1TriTokenPaint.setStrokeCap(Paint.Cap.ROUND);
        p1TriTokenPaint.setColor(COLOR_P1_CYAN);

        p2TriTokenPaint.setStyle(Paint.Style.STROKE);
        p2TriTokenPaint.setStrokeCap(Paint.Cap.ROUND);
        p2TriTokenPaint.setColor(COLOR_P2_CORAL);

        triTokenHighlightPaint.setStyle(Paint.Style.STROKE);
        triTokenHighlightPaint.setStrokeCap(Paint.Cap.ROUND);
        triTokenHighlightPaint.setColor(Color.argb(95, 255, 255, 255));

        colorblindSymbolPaint.setStyle(Paint.Style.STROKE);
        colorblindSymbolPaint.setStrokeCap(Paint.Cap.ROUND);
        colorblindSymbolPaint.setStrokeJoin(Paint.Join.ROUND);
        colorblindSymbolPaint.setColor(Color.argb(225, 248, 250, 252));
        colorblindSymbolPaint.setStrokeWidth(1.6f * d);

        p1GlowPaint.setStyle(Paint.Style.STROKE);
        p1GlowPaint.setStrokeCap(Paint.Cap.ROUND);
        p1GlowPaint.setStrokeWidth(12f * d);
        p1GlowPaint.setColor(Color.argb(80, 34, 184, 255));

        p2GlowPaint.setStyle(Paint.Style.STROKE);
        p2GlowPaint.setStrokeCap(Paint.Cap.ROUND);
        p2GlowPaint.setStrokeWidth(12f * d);
        p2GlowPaint.setColor(Color.argb(80, 255, 77, 77));

        p1BandPaint.setStyle(Paint.Style.STROKE);
        p1BandPaint.setStrokeCap(Paint.Cap.ROUND);
        p1BandPaint.setStrokeWidth(6.6f * d);
        p1BandPaint.setColor(COLOR_P1_CYAN);

        p2BandPaint.setStyle(Paint.Style.STROKE);
        p2BandPaint.setStrokeCap(Paint.Cap.ROUND);
        p2BandPaint.setStrokeWidth(6.6f * d);
        p2BandPaint.setColor(COLOR_P2_CORAL);

        bandInnerHollowPaint.setStyle(Paint.Style.STROKE);
        bandInnerHollowPaint.setStrokeCap(Paint.Cap.ROUND);
        bandInnerHollowPaint.setStrokeWidth(3.0f * d);
        bandInnerHollowPaint.setColor(Color.parseColor("#0B101C"));

        previewValidGlowPaint.setStyle(Paint.Style.STROKE);
        previewValidGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        previewValidGlowPaint.setStrokeWidth(13f * d);

        previewValidPaint.setStyle(Paint.Style.STROKE);
        previewValidPaint.setStrokeCap(Paint.Cap.ROUND);
        previewValidPaint.setStrokeWidth(6.6f * d);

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

        pegCapShadowPaint.setStyle(Paint.Style.FILL);
        pegCapShadowPaint.setColor(Color.argb(145, 5, 8, 18));

        pegCapBodyPaint.setStyle(Paint.Style.FILL);
        pegCapBodyPaint.setColor(Color.parseColor("#334155"));

        pegCapRimPaint.setStyle(Paint.Style.STROKE);
        pegCapRimPaint.setStrokeWidth(1.25f * d);
        pegCapRimPaint.setColor(Color.parseColor("#64748B"));

        pegTargetGlowPaint.setStyle(Paint.Style.STROKE);
        pegTargetGlowPaint.setStrokeWidth(6.5f * d);

        pegTargetPaint.setStyle(Paint.Style.STROKE);
        pegTargetPaint.setStrokeWidth(2.6f * d);

        pegSelectedPaint.setStyle(Paint.Style.FILL);

        applyTurnPreviewColors(0);

        pegTouchHelper = new PegTouchHelper(this);
        ViewCompat.setAccessibilityDelegate(this, pegTouchHelper);
        setFocusable(true);
    }

    @Override
    protected boolean dispatchHoverEvent(MotionEvent event) {
        return (pegTouchHelper != null && pegTouchHelper.dispatchHoverEvent(event))
                || super.dispatchHoverEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return (pegTouchHelper != null && pegTouchHelper.dispatchKeyEvent(event))
                || super.dispatchKeyEvent(event);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, @Nullable Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        if (pegTouchHelper != null) {
            pegTouchHelper.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        }
    }

    private void applyTurnPreviewColors(int playerIndex) {
        int base = (playerIndex == 1) ? COLOR_P2_CORAL : COLOR_P1_CYAN;
        int r = Color.red(base), g = Color.green(base), b = Color.blue(base);
        previewValidGlowPaint.setColor(Color.argb(95, r, g, b));
        previewValidPaint.setColor(base);
        pegTargetGlowPaint.setColor(Color.argb(95, r, g, b));
        pegTargetPaint.setColor(base);
        pegSelectedPaint.setColor(base);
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

    public void setBoardSize(@Nullable String boardSize) {
        TriangleChainBoardConfig.Topology nextTopo = TriangleChainBoardConfig.getTopology(boardSize);
        if (nextTopo != topology) {
            topology = nextTopo;
            recomputePegCoordinates(getWidth(), getHeight());
            staticBoardDirty = true;
            invalidate();
        }
    }

    public void setSessionState(TriangleChainModels.SessionState state) {
        this.sessionState = state;
        int turnIndex = 0;
        if (state != null) {
            TriangleChainBoardConfig.Topology nextTopo = TriangleChainBoardConfig.getTopology(state.boardSize);
            if (nextTopo != topology) {
                topology = nextTopo;
                recomputePegCoordinates(getWidth(), getHeight());
                staticBoardDirty = true;
            }
            if (state.currentTurnPlayerId != null && state.players != null && state.players.size() > 1) {
                if (state.currentTurnPlayerId.equals(state.players.get(1).userId)) {
                    turnIndex = 1;
                }
            }
        }
        if (this.activeTurnPlayerIndex != turnIndex) {
            this.activeTurnPlayerIndex = turnIndex;
            applyTurnPreviewColors(turnIndex);
        }
        clearSelection();
        invalidate();
    }

    public void setInFlightHiddenTriangles(@Nullable Set<Integer> hiddenIds) {
        inFlightHiddenTriangleIds.clear();
        if (hiddenIds != null && !hiddenIds.isEmpty()) {
            inFlightHiddenTriangleIds.addAll(hiddenIds);
        }
        invalidate();
    }

    public boolean getTriangleCenterInWindow(int triangleId, int[] outXY) {
        if (outXY == null || outXY.length < 2 || pegScreenX == null || topology == null) return false;
        if (triangleId < 0 || triangleId >= topology.triangles.size()) return false;
        TriangleChainBoardConfig.Triangle tri = topology.triangles.get(triangleId);
        float cx = (pegScreenX[tri.p0] + pegScreenX[tri.p1] + pegScreenX[tri.p2]) / 3f;
        float cy = (pegScreenY[tri.p0] + pegScreenY[tri.p1] + pegScreenY[tri.p2]) / 3f;
        getLocationInWindow(tempWinLoc);
        outXY[0] = Math.round(tempWinLoc[0] + cx);
        outXY[1] = Math.round(tempWinLoc[1] + cy);
        return true;
    }

    public float getTriangleTokenArmPx() {
        if (pegScreenX == null || topology == null || topology.triangles.isEmpty()) {
            return Math.max(10f, pegRadiusPx * 1.1f);
        }
        TriangleChainBoardConfig.Triangle tri = topology.triangles.get(0);
        float x0 = pegScreenX[tri.p0], y0 = pegScreenY[tri.p0];
        float x1 = pegScreenX[tri.p1], y1 = pegScreenY[tri.p1];
        float x2 = pegScreenX[tri.p2], y2 = pegScreenY[tri.p2];
        float cx = (x0 + x1 + x2) / 3f;
        float cy = (y0 + y1 + y2) / 3f;
        return (float) Math.hypot(x0 - cx, y0 - cy) * 0.42f;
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

    /**
     * Triggers non-blocking visual animations for newly claimed triangles and latest placed band
     * when authoritative state advances, honoring ANIMATOR_DURATION_SCALE.
     */
    public void animateAuthoritativeUpdate(@Nullable Set<Integer> newlyClaimedIds, boolean animateLatestBand) {
        if (areSystemAnimationsDisabled()) {
            animatingTriangleIds.clear();
            triAnimProgress = 1f;
            animatingBandIndex = -1;
            bandAnimProgress = 1f;
            invalidate();
            return;
        }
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

    public void restartPulseIfNeeded() {
        if (interactionEnabled && selectedStartPegId >= 0) {
            startTargetPulse();
            invalidate();
        }
    }

    private void startTargetPulse() {
        if (areSystemAnimationsDisabled()) {
            targetPulsePhase = 0.7f;
            return;
        }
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
        recycleStaticBitmaps();
    }

    private void allocateStaticBitmaps(int w, int h) {
        recycleStaticBitmaps();
        staticBoardBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        staticBoardCanvas = new Canvas(staticBoardBitmap);
        staticPegCapsBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        staticPegCapsCanvas = new Canvas(staticPegCapsBitmap);
    }

    private void recycleStaticBitmaps() {
        if (staticBoardBitmap != null) {
            staticBoardBitmap.recycle();
            staticBoardBitmap = null;
            staticBoardCanvas = null;
        }
        if (staticPegCapsBitmap != null) {
            staticPegCapsBitmap.recycle();
            staticPegCapsBitmap = null;
            staticPegCapsCanvas = null;
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        int desiredH = Math.round(w * 1.12f);
        if (h > 0 && desiredH > h) {
            desiredH = h;
        }
        setMeasuredDimension(w, desiredH);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            allocateStaticBitmaps(w, h);
            staticBoardDirty = true;
            recomputePegCoordinates(w, h);
            ensureStaticBoardBitmap();
        }
    }

    private void recomputePegCoordinates(int w, int h) {
        if (w <= 0 || h <= 0 || topology == null) return;
        float pad = Math.min(w, h) * 0.088f;
        float usableW = Math.max(1f, w - pad * 2f);
        float usableH = Math.max(1f, h - pad * 2f);
        float scaleX = usableW / Math.max(1f, topology.maxAbsY * 2f);
        float scaleY = usableH / Math.max(1f, topology.maxAbsX * 2f);
        boardScale = Math.min(scaleX, scaleY);
        boardCenterX = w / 2f;
        boardCenterY = h / 2f;
        pegRadiusPx = Math.max(9.5f, boardScale * 0.21f);
        pegYBevelPaint.setStrokeWidth(pegRadiusPx * 0.72f);
        pegYGroovePaint.setStrokeWidth(pegRadiusPx * 0.56f);

        float tokStroke = Math.max(5f, boardScale * 0.145f);
        triTokenShadowPaint.setStrokeWidth(tokStroke + 2.2f);
        p1TriTokenPaint.setStrokeWidth(tokStroke);
        p2TriTokenPaint.setStrokeWidth(tokStroke);
        triTokenHighlightPaint.setStrokeWidth(tokStroke * 0.36f);

        int count = topology.pegs.size();
        pegScreenX = new float[count];
        pegScreenY = new float[count];
        for (int i = 0; i < count; i++) {
            TriangleChainBoardConfig.Peg peg = topology.pegs.get(i);
            pegScreenX[i] = boardCenterX + peg.y * boardScale;
            pegScreenY[i] = boardCenterY - peg.x * boardScale;
        }

        float outerR = Math.min(w / (float) Math.sqrt(3.0) * 0.99f, h * 0.492f);
        float innerR = outerR * 0.935f;
        float d = getResources().getDisplayMetrics().density;
        buildHexPath(hexPathShadow, boardCenterX, boardCenterY + 9f * d, outerR);
        buildHexPath(hexPathOuter, boardCenterX, boardCenterY + 3f * d, outerR);
        buildHexPath(hexPathInner, boardCenterX, boardCenterY, innerR);
        hexInnerBoardPaint.setShader(new RadialGradient(
                boardCenterX, boardCenterY, Math.max(10f, innerR),
                new int[]{Color.parseColor("#2B3858"), Color.parseColor("#1B2338")},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP
        ));
        staticBoardDirty = true;
    }

    private void buildHexPath(Path path, float cx, float cy, float radius) {
        path.reset();
        for (int i = 0; i < 6; i++) {
            double angle = Math.toRadians(60.0 * i + 30.0);
            float vx = cx + (float) (radius * Math.cos(angle));
            float vy = cy + (float) (radius * Math.sin(angle));
            if (i == 0) path.moveTo(vx, vy);
            else path.lineTo(vx, vy);
        }
        path.close();
    }

    private void ensureStaticBoardBitmap() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || pegScreenX == null || topology == null) return;
        if (staticBoardBitmap == null || staticPegCapsBitmap == null
                || staticBoardBitmap.getWidth() != w || staticBoardBitmap.getHeight() != h) {
            allocateStaticBitmaps(w, h);
            staticBoardDirty = true;
        }
        if (!staticBoardDirty || staticBoardCanvas == null || staticPegCapsCanvas == null) return;

        staticBoardBitmap.eraseColor(Color.TRANSPARENT);
        staticPegCapsBitmap.eraseColor(Color.TRANSPARENT);

        // 0. 3D-beveled rounded hexagonal board base
        staticBoardCanvas.drawPath(hexPathShadow, hexShadowPaint);
        staticBoardCanvas.drawPath(hexPathOuter, hexOuterBevelPaint);
        staticBoardCanvas.drawPath(hexPathInner, hexInnerBoardPaint);
        staticBoardCanvas.drawPath(hexPathInner, hexRimPaint);

        // 0.5 Triangular guide lattice
        for (int i = 0; i < topology.edges.size(); i++) {
            TriangleChainBoardConfig.Edge edge = topology.edges.get(i);
            if (edge.a < pegScreenX.length && edge.b < pegScreenX.length) {
                staticBoardCanvas.drawLine(pegScreenX[edge.a], pegScreenY[edge.a],
                        pegScreenX[edge.b], pegScreenY[edge.b], latticeGridPaint);
            }
        }

        // 1. Recessed 3-pronged Y-shaped peg sockets
        float grooveLen = pegRadiusPx * 0.92f;
        for (int i = 0; i < topology.pegs.size(); i++) {
            float px = pegScreenX[i];
            float py = pegScreenY[i];
            staticBoardCanvas.drawCircle(px, py, pegRadiusPx * 0.98f, pegSocketRimPaint);
            staticBoardCanvas.drawLine(px, py + 1.5f, px - grooveLen, py + 1.5f, pegYBevelPaint);
            staticBoardCanvas.drawLine(px, py + 1.5f, px + grooveLen * COS_60, py - grooveLen * SIN_60 + 1.5f, pegYBevelPaint);
            staticBoardCanvas.drawLine(px, py + 1.5f, px + grooveLen * COS_60, py + grooveLen * SIN_60 + 1.5f, pegYBevelPaint);
            staticBoardCanvas.drawLine(px, py, px - grooveLen, py, pegYGroovePaint);
            staticBoardCanvas.drawLine(px, py, px + grooveLen * COS_60, py - grooveLen * SIN_60, pegYGroovePaint);
            staticBoardCanvas.drawLine(px, py, px + grooveLen * COS_60, py + grooveLen * SIN_60, pegYGroovePaint);
        }

        // Pre-bake raised physical peg caps into separate overlay bitmap (drawn over bands in Step 5)
        float capR = pegRadiusPx * 0.42f;
        for (int i = 0; i < pegScreenX.length; i++) {
            float px = pegScreenX[i];
            float py = pegScreenY[i];
            staticPegCapsCanvas.drawCircle(px, py + 1.5f, capR, pegCapShadowPaint);
            staticPegCapsCanvas.drawCircle(px, py, capR, pegCapBodyPaint);
            staticPegCapsCanvas.drawCircle(px, py, capR, pegCapRimPaint);
        }
        staticBoardDirty = false;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (pegScreenX == null || topology == null) return;

        // 0-1. Cached hex base, lattice & sockets
        ensureStaticBoardBitmap();
        if (staticBoardBitmap != null) {
            canvas.drawBitmap(staticBoardBitmap, 0f, 0f, null);
        }

        // 2. Claimed triangles with translucent fill, 3D Y-token, and colorblind symbol
        if (sessionState != null && !sessionState.triangleOwners.isEmpty()) {
            for (int tIdx = 0; tIdx < topology.triangles.size(); tIdx++) {
                TriangleChainBoardConfig.Triangle tri = topology.triangles.get(tIdx);
                Integer owner = sessionState.triangleOwners.get(tri.id);
                if (owner == null || inFlightHiddenTriangleIds.contains(tri.id)) continue;
                float x0 = pegScreenX[tri.p0], y0 = pegScreenY[tri.p0];
                float x1 = pegScreenX[tri.p1], y1 = pegScreenY[tri.p1];
                float x2 = pegScreenX[tri.p2], y2 = pegScreenY[tri.p2];
                float cx = (x0 + x1 + x2) / 3f;
                float cy = (y0 + y1 + y2) / 3f;

                float scale = animatingTriangleIds.contains(tri.id) ? triAnimProgress : 1.0f;

                // Translucent interior triangle fill
                triPath.reset();
                triPath.moveTo(cx + (x0 - cx) * scale, cy + (y0 - cy) * scale);
                triPath.lineTo(cx + (x1 - cx) * scale, cy + (y1 - cy) * scale);
                triPath.lineTo(cx + (x2 - cx) * scale, cy + (y2 - cy) * scale);
                triPath.close();
                canvas.drawPath(triPath, owner == 0 ? p1TriFillPaint : p2TriFillPaint);

                float armScale = scale * 0.42f;
                float ax0 = cx + (x0 - cx) * armScale, ay0 = cy + (y0 - cy) * armScale;
                float ax1 = cx + (x1 - cx) * armScale, ay1 = cy + (y1 - cy) * armScale;
                float ax2 = cx + (x2 - cx) * armScale, ay2 = cy + (y2 - cy) * armScale;

                canvas.drawLine(cx, cy + 2.5f, ax0, ay0 + 2.5f, triTokenShadowPaint);
                canvas.drawLine(cx, cy + 2.5f, ax1, ay1 + 2.5f, triTokenShadowPaint);
                canvas.drawLine(cx, cy + 2.5f, ax2, ay2 + 2.5f, triTokenShadowPaint);

                Paint tokPaint = owner == 0 ? p1TriTokenPaint : p2TriTokenPaint;
                canvas.drawLine(cx, cy, ax0, ay0, tokPaint);
                canvas.drawLine(cx, cy, ax1, ay1, tokPaint);
                canvas.drawLine(cx, cy, ax2, ay2, tokPaint);

                canvas.drawLine(cx, cy - 1f, ax0, ay0 - 1f, triTokenHighlightPaint);
                canvas.drawLine(cx, cy - 1f, ax1, ay1 - 1f, triTokenHighlightPaint);
                canvas.drawLine(cx, cy - 1f, ax2, ay2 - 1f, triTokenHighlightPaint);

                // Colorblind distinction mark at Y-token hub (P1 circle ring vs P2 rotated diamond)
                float symR = Math.max(2.5f, pegRadiusPx * 0.24f) * Math.min(1f, scale);
                if (owner == 0) {
                    canvas.drawCircle(cx, cy, symR, colorblindSymbolPaint);
                } else {
                    symbolPath.reset();
                    symbolPath.moveTo(cx, cy - symR * 1.15f);
                    symbolPath.lineTo(cx + symR * 1.15f, cy);
                    symbolPath.lineTo(cx, cy + symR * 1.15f);
                    symbolPath.lineTo(cx - symR * 1.15f, cy);
                    symbolPath.close();
                    canvas.drawPath(symbolPath, colorblindSymbolPaint);
                }
            }
        }

        // 3. Placed 4-peg hollow twin-rail glowing neon rubber bands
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
                canvas.drawLine(sx, sy, ex, ey, bandInnerHollowPaint);
            }
        }

        // 4. Interactive drag / selection preview (turn-colored: Cyan for P1, Coral for P2)
        if (interactionEnabled && selectedStartPegId >= 0) {
            float sx = pegScreenX[selectedStartPegId];
            float sy = pegScreenY[selectedStartPegId];
            if (hoverTargetPegId >= 0 && validTargetPegIds.contains(hoverTargetPegId)) {
                float ex = pegScreenX[hoverTargetPegId];
                float ey = pegScreenY[hoverTargetPegId];
                canvas.drawLine(sx, sy, ex, ey, previewValidGlowPaint);
                canvas.drawLine(sx, sy, ex, ey, previewValidPaint);
                canvas.drawLine(sx, sy, ex, ey, bandInnerHollowPaint);
            } else if (isDragging) {
                canvas.drawLine(sx, sy, dragX, dragY, previewInvalidPaint);
            }
        }

        // 5. Blit pre-baked raised physical peg caps OVER bands for crisp depth
        if (staticPegCapsBitmap != null) {
            canvas.drawBitmap(staticPegCapsBitmap, 0f, 0f, null);
        }

        // 6. Active selection & pulsing destination peg halos (above peg caps)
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
        float density = getResources().getDisplayMetrics().density;
        float hitRadius = Math.max(24f * density, boardScale * 0.58f);
        int nearest = findNearestPeg(x, y, hitRadius);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (selectedStartPegId >= 0 && nearest >= 0 && validTargetPegIds.contains(nearest)) {
                    int start = selectedStartPegId;
                    GameAudioManager.performHaptic(this, GameAudioManager.HapticEvent.MOVE_PLACE);
                    clearSelection();
                    if (bandListener != null) bandListener.onBandSelected(start, nearest);
                    if (pegTouchHelper != null) pegTouchHelper.invalidateRoot();
                    return true;
                }
                if (nearest >= 0) {
                    Set<Integer> covered = sessionState != null ? sessionState.coveredEdges : fallbackEmptyEdges;
                    Set<Integer> targets = topology.findValidTargetsForPeg(nearest, covered);
                    if (!targets.isEmpty()) {
                        selectedStartPegId = nearest;
                        validTargetPegIds = targets;
                        isDragging = true;
                        dragX = x;
                        dragY = y;
                        hoverTargetPegId = -1;
                        GameAudioManager.performHaptic(this, GameAudioManager.HapticEvent.PEG_SELECT);
                        startTargetPulse();
                        invalidate();
                        if (pegTouchHelper != null) pegTouchHelper.invalidateRoot();
                        return true;
                    }
                    GameAudioManager.performHaptic(this, GameAudioManager.HapticEvent.INVALID_REJECT);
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
                    int nextHover = (nearest >= 0 && validTargetPegIds.contains(nearest)) ? nearest : -1;
                    if (nextHover != hoverTargetPegId && nextHover >= 0) {
                        GameAudioManager.performHaptic(this, GameAudioManager.HapticEvent.HOVER_SNAP);
                    }
                    hoverTargetPegId = nextHover;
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
                        GameAudioManager.performHaptic(this, GameAudioManager.HapticEvent.MOVE_PLACE);
                        clearSelection();
                        if (bandListener != null) bandListener.onBandSelected(start, end);
                        if (pegTouchHelper != null) pegTouchHelper.invalidateRoot();
                        return true;
                    }
                    invalidate();
                    return true;
                }
                break;
        }
        return super.onTouchEvent(event);
    }

    private final class PegTouchHelper extends ExploreByTouchHelper {
        PegTouchHelper(@NonNull View host) {
            super(host);
        }

        @Override
        protected int getVirtualViewAt(float x, float y) {
            if (pegScreenX == null) return INVALID_ID;
            float density = getResources().getDisplayMetrics().density;
            float hitRadius = Math.max(24f * density, boardScale * 0.58f);
            int nearest = findNearestPeg(x, y, hitRadius);
            return nearest >= 0 ? nearest : INVALID_ID;
        }

        @Override
        protected void getVisibleVirtualViews(List<Integer> virtualViewIds) {
            if (pegScreenX == null || topology == null) return;
            for (int i = 0; i < topology.pegs.size(); i++) {
                virtualViewIds.add(i);
            }
        }

        @Override
        protected void onPopulateNodeForVirtualView(int virtualViewId, @NonNull AccessibilityNodeInfoCompat node) {
            if (pegScreenX == null || virtualViewId < 0 || virtualViewId >= pegScreenX.length) {
                node.setContentDescription("Board peg");
                node.setBoundsInParent(new Rect(0, 0, 1, 1));
                return;
            }
            float d = getResources().getDisplayMetrics().density;
            int half = Math.round(Math.max(24f * d, pegRadiusPx * 1.4f));
            int cx = Math.round(pegScreenX[virtualViewId]);
            int cy = Math.round(pegScreenY[virtualViewId]);
            node.setBoundsInParent(new Rect(cx - half, cy - half, cx + half, cy + half));
            node.setClickable(interactionEnabled);
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);

            if (virtualViewId == selectedStartPegId) {
                node.setContentDescription("Peg " + (virtualViewId + 1) + ", selected start peg");
            } else if (selectedStartPegId >= 0 && validTargetPegIds.contains(virtualViewId)) {
                node.setContentDescription("Peg " + (virtualViewId + 1) + ", valid 4-peg target");
            } else {
                node.setContentDescription("Peg " + (virtualViewId + 1));
            }
        }

        @Override
        protected boolean onPerformActionForVirtualView(int virtualViewId, int action, @Nullable Bundle arguments) {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK || !interactionEnabled) return false;
            if (pegScreenX == null || virtualViewId < 0 || virtualViewId >= pegScreenX.length) return false;
            if (selectedStartPegId >= 0 && validTargetPegIds.contains(virtualViewId)) {
                int start = selectedStartPegId;
                GameAudioManager.performHaptic(TriangleChainBoardView.this, GameAudioManager.HapticEvent.MOVE_PLACE);
                clearSelection();
                if (bandListener != null) bandListener.onBandSelected(start, virtualViewId);
                invalidateRoot();
                return true;
            }
            Set<Integer> covered = sessionState != null ? sessionState.coveredEdges : fallbackEmptyEdges;
            Set<Integer> targets = topology.findValidTargetsForPeg(virtualViewId, covered);
            if (!targets.isEmpty()) {
                selectedStartPegId = virtualViewId;
                validTargetPegIds = targets;
                isDragging = false;
                GameAudioManager.performHaptic(TriangleChainBoardView.this, GameAudioManager.HapticEvent.PEG_SELECT);
                startTargetPulse();
                invalidate();
                invalidateRoot();
                return true;
            }
            GameAudioManager.performHaptic(TriangleChainBoardView.this, GameAudioManager.HapticEvent.INVALID_REJECT);
            return false;
        }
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
