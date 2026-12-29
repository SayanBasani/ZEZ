package com.zez.app.games.snakesladders;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * High-FPS 10x10 Snakes & Ladders board renderer with offscreen static bitmap caching,
 * off-board Start Rail (Pos 0), tapered snake shadows/heads, and zero onDraw() allocations.
 */
public class SnakesLaddersBoardView extends View {

    public interface OnStepHopListener {
        void onStepHop(int squareNumber);
        void onSpecialMoveTransition(String specialMoveType);
    }

    private SnakesLaddersBoardConfig boardConfig = SnakesLaddersBoardConfig.defaultConfig();
    private final List<SnakesLaddersModels.PlayerState> players = new ArrayList<>();
    private final Map<String, PointF> animatedOverrides = new HashMap<>();
    private String activeTurnPlayerId = null;
    private OnStepHopListener stepHopListener;
    private BoardTouchHelper boardTouchHelper;

    // Pre-allocated Paints & reusable geometry (zero allocations in onDraw)
    private final Paint lightTilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pastelTilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specialBadgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerFramePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint startRailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint startRailBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint startRailLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint startSlotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint ladderRailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ladderHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ladderShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ladderRungPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint snakeShadowFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint snakeBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint snakeSpotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint snakeTonguePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint snakeEyeWhitePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint snakePupilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint tokenHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tokenTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static final int[] PASTEL_TILES = {
            Color.parseColor("#DBEAFE"), // Sky
            Color.parseColor("#DCFCE7"), // Mint
            Color.parseColor("#FEF3C7"), // Butter
            Color.parseColor("#FFE4E6")  // Rose
    };

    private static final int[][] SNAKE_PALETTES = {
            { Color.parseColor("#10B981"), Color.parseColor("#047857") }, // Emerald Viper
            { Color.parseColor("#F43F5E"), Color.parseColor("#BE123C") }, // Coral Cobra
            { Color.parseColor("#8B5CF6"), Color.parseColor("#5B21B6") }, // Violet Python
            { Color.parseColor("#06B6D4"), Color.parseColor("#0E7490") }, // Turquoise Racer
            { Color.parseColor("#F59E0B"), Color.parseColor("#B45309") }  // Amber Boa
    };

    private final RectF boardRect = new RectF();
    private final RectF startRailRect = new RectF();
    private final PointF tempCenter = new PointF();
    private final PointF tempStartPt = new PointF();
    private final PointF tempEndPt = new PointF();
    private final Path tempPath = new Path();
    private final PathMeasure tempPathMeasure = new PathMeasure();
    private final float[] tempPos = new float[2];
    private final float[] tempTan = new float[2];

    private Bitmap staticBoardBitmap;
    private Canvas staticBoardCanvas;
    private boolean staticBoardDirty = true;

    private Animator currentAnimator;

    public SnakesLaddersBoardView(Context context) {
        super(context);
        init();
    }

    public SnakesLaddersBoardView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public SnakesLaddersBoardView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        lightTilePaint.setColor(Color.parseColor("#FFFDF6"));
        pastelTilePaint.setStyle(Paint.Style.FILL);

        gridBorderPaint.setStyle(Paint.Style.STROKE);
        gridBorderPaint.setColor(Color.parseColor("#1A0F172A"));
        gridBorderPaint.setStrokeWidth(1.2f);

        outerFramePaint.setStyle(Paint.Style.STROKE);
        outerFramePaint.setColor(Color.parseColor("#92400E"));
        outerFramePaint.setStrokeWidth(5f);

        numFillPaint.setColor(Color.parseColor("#1E293B"));
        numFillPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        numFillPaint.setTextAlign(Paint.Align.LEFT);

        subLabelPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        subLabelPaint.setTextAlign(Paint.Align.CENTER);

        startRailPaint.setStyle(Paint.Style.FILL);
        startRailPaint.setColor(Color.parseColor("#3B1D0A"));
        startRailBorderPaint.setStyle(Paint.Style.STROKE);
        startRailBorderPaint.setColor(Color.parseColor("#92400E"));
        startRailBorderPaint.setStrokeWidth(2.4f);
        startRailLabelPaint.setColor(Color.parseColor("#FDE68A"));
        startRailLabelPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        startRailLabelPaint.setTextAlign(Paint.Align.RIGHT);
        startSlotPaint.setStyle(Paint.Style.STROKE);
        startSlotPaint.setColor(Color.parseColor("#66FDE68A"));
        startSlotPaint.setStrokeWidth(1.8f);

        ladderShadowPaint.setStyle(Paint.Style.STROKE);
        ladderShadowPaint.setStrokeCap(Paint.Cap.ROUND);
        ladderShadowPaint.setColor(Color.parseColor("#44000000"));

        ladderRailPaint.setStyle(Paint.Style.STROKE);
        ladderRailPaint.setStrokeCap(Paint.Cap.ROUND);
        ladderRailPaint.setColor(Color.parseColor("#B45309"));

        ladderHighlightPaint.setStyle(Paint.Style.STROKE);
        ladderHighlightPaint.setStrokeCap(Paint.Cap.ROUND);
        ladderHighlightPaint.setColor(Color.parseColor("#FDE68A"));

        ladderRungPaint.setStyle(Paint.Style.STROKE);
        ladderRungPaint.setStrokeCap(Paint.Cap.ROUND);
        ladderRungPaint.setColor(Color.parseColor("#D97706"));

        snakeShadowFillPaint.setStyle(Paint.Style.FILL);
        snakeShadowFillPaint.setColor(Color.parseColor("#38000000"));

        snakeBodyPaint.setStyle(Paint.Style.FILL);
        snakeSpotPaint.setStyle(Paint.Style.FILL);

        snakeTonguePaint.setStyle(Paint.Style.STROKE);
        snakeTonguePaint.setStrokeCap(Paint.Cap.ROUND);
        snakeTonguePaint.setColor(Color.parseColor("#EF4444"));

        snakeEyeWhitePaint.setStyle(Paint.Style.FILL);
        snakeEyeWhitePaint.setColor(Color.WHITE);

        snakePupilPaint.setStyle(Paint.Style.FILL);
        snakePupilPaint.setColor(Color.parseColor("#0F172A"));

        tokenShadowPaint.setStyle(Paint.Style.FILL);
        tokenShadowPaint.setColor(Color.parseColor("#4D000000"));

        tokenHighlightPaint.setStyle(Paint.Style.FILL);
        tokenHighlightPaint.setColor(Color.argb(100, 255, 255, 255));

        tokenRimPaint.setStyle(Paint.Style.STROKE);
        tokenRimPaint.setColor(Color.WHITE);

        tokenTextPaint.setColor(Color.WHITE);
        tokenTextPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        tokenTextPaint.setTextAlign(Paint.Align.CENTER);

        boardTouchHelper = new BoardTouchHelper(this);
        ViewCompat.setAccessibilityDelegate(this, boardTouchHelper);
        setFocusable(true);
    }

    public void setOnStepHopListener(@Nullable OnStepHopListener listener) {
        this.stepHopListener = listener;
    }

    @Override
    protected boolean dispatchHoverEvent(MotionEvent event) {
        return (boardTouchHelper != null && boardTouchHelper.dispatchHoverEvent(event))
                || super.dispatchHoverEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return (boardTouchHelper != null && boardTouchHelper.dispatchKeyEvent(event))
                || super.dispatchKeyEvent(event);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, @Nullable Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        if (boardTouchHelper != null) {
            boardTouchHelper.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        // Reserve extra height below the 10x10 square grid for the off-board Start Bench (Pos 0) rail
        float heightFactor = 1.135f;
        float maxGridByH = (h > 0) ? (h / heightFactor) : w;
        int gridSide = Math.max(120, Math.round(Math.min(w, maxGridByH)));
        int totalHeight = Math.round(gridSide * heightFactor);
        if (h > 0 && totalHeight > h) totalHeight = h;
        setMeasuredDimension(gridSide, totalHeight);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            if (staticBoardBitmap != null) {
                staticBoardBitmap.recycle();
                staticBoardBitmap = null;
                staticBoardCanvas = null;
            }
            staticBoardBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            staticBoardCanvas = new Canvas(staticBoardBitmap);
            staticBoardDirty = true;
            ensureStaticBoardBitmap();
        }
    }

    public void setBoardConfig(SnakesLaddersBoardConfig config) {
        this.boardConfig = config != null ? config : SnakesLaddersBoardConfig.defaultConfig();
        staticBoardDirty = true;
        invalidate();
    }

    public void setStateImmediate(List<SnakesLaddersModels.PlayerState> newPlayers, String activePlayerId) {
        if (currentAnimator != null) {
            currentAnimator.cancel();
            currentAnimator = null;
        }
        animatedOverrides.clear();
        players.clear();
        if (newPlayers != null) {
            for (SnakesLaddersModels.PlayerState p : newPlayers) {
                SnakesLaddersModels.PlayerState copy = new SnakesLaddersModels.PlayerState();
                copy.userId = p.userId;
                copy.name = p.name;
                copy.seatIndex = p.seatIndex;
                copy.tokenColor = p.tokenColor;
                copy.currentPosition = p.currentPosition;
                copy.connectedStatus = p.connectedStatus;
                players.add(copy);
            }
        }
        this.activeTurnPlayerId = activePlayerId;
        if (boardTouchHelper != null) boardTouchHelper.invalidateRoot();
        invalidate();
    }

    private float getAnimatorDurationScale() {
        try {
            return Settings.Global.getFloat(
                    getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1.0f
            );
        } catch (Exception ignored) {
            return 1.0f;
        }
    }

    /**
     * Animates step-by-step path traversal followed cleanly by ladder climb or snake slide.
     * Defers moving the turn halo to nextTurnPlayerId until the animation completes.
     */
    public void animateMove(SnakesLaddersModels.MoveRecord move,
                            List<SnakesLaddersModels.PlayerState> targetPlayers,
                            String nextTurnPlayerId,
                            Runnable onComplete) {
        if (currentAnimator != null) {
            currentAnimator.cancel();
            currentAnimator = null;
        }

        if (move == null || move.overshot || move.previousPosition == move.finalPosition
                || !ValueAnimator.areAnimatorsEnabled() || getAnimatorDurationScale() <= 0f || getWidth() <= 0) {
            setStateImmediate(targetPlayers, nextTurnPlayerId);
            if (onComplete != null) onComplete.run();
            return;
        }

        players.clear();
        for (SnakesLaddersModels.PlayerState p : targetPlayers) {
            SnakesLaddersModels.PlayerState copy = new SnakesLaddersModels.PlayerState();
            copy.userId = p.userId;
            copy.name = p.name;
            copy.seatIndex = p.seatIndex;
            copy.tokenColor = p.tokenColor;
            copy.currentPosition = p.userId.equals(move.playerId) ? move.previousPosition : p.currentPosition;
            copy.connectedStatus = p.connectedStatus;
            players.add(copy);
        }
        // Keep active halo on the moving player until their hop/climb/slide finishes
        this.activeTurnPlayerId = move.playerId;

        updateGeometryBounds(getWidth(), getHeight());
        float cell = boardRect.width() / Math.max(1, boardConfig.columns);
        float baseRadius = Math.max(10f, cell * 0.32f);
        float margin = baseRadius + 4f;

        List<Integer> stepSquares = SnakesLaddersCoordinates.buildStepPath(move.previousPosition, move.normalDestination);
        List<PointF> stepWaypoints = new ArrayList<>(stepSquares.size() + 1);
        PointF startVisual = new PointF();
        computeVisualCenter(players, move.playerId, cell, baseRadius, startVisual);
        stepWaypoints.add(startVisual);

        for (int i = 0; i < stepSquares.size(); i++) {
            int sq = stepSquares.get(i);
            PointF wp = new PointF();
            if (i == stepSquares.size() - 1 && !("LADDER".equals(move.specialMoveType) || "SNAKE".equals(move.specialMoveType))) {
                computeVisualCenter(targetPlayers, move.playerId, cell, baseRadius, wp);
            } else {
                getPixelCenterForSquare(sq, wp);
                clampToView(wp, margin);
            }
            stepWaypoints.add(wp);
        }

        boolean hasSpecial = "LADDER".equals(move.specialMoveType) || "SNAKE".equals(move.specialMoveType);
        Path specialPath = null;
        if (hasSpecial) {
            PointF spStart = new PointF();
            PointF spEnd = new PointF();
            getPixelCenterForSquare(move.normalDestination, spStart);
            clampToView(spStart, margin);
            computeVisualCenter(targetPlayers, move.playerId, cell, baseRadius, spEnd);
            if ("SNAKE".equals(move.specialMoveType)) {
                specialPath = new Path();
                populateSnakePath(specialPath, spStart, spEnd, cell);
            } else {
                specialPath = new Path();
                specialPath.moveTo(spStart.x, spStart.y);
                specialPath.lineTo(spEnd.x, spEnd.y);
            }
        }

        final PathMeasure specialMeasure = specialPath != null ? new PathMeasure(specialPath, false) : null;
        final float specialLen = specialMeasure != null ? specialMeasure.getLength() : 0f;

        final int numSteps = Math.max(1, stepWaypoints.size() - 1);
        final long stepDuration = numSteps * 220L;
        final long pauseDuration = hasSpecial ? 260L : 0L;
        final long specialDuration = hasSpecial ? 650L : 0L;
        final long totalDuration = stepDuration + pauseDuration + specialDuration;

        final float stepPhaseEnd = (float) stepDuration / totalDuration;
        final float pausePhaseEnd = (float) (stepDuration + pauseDuration) / totalDuration;

        final PointF overridePt = new PointF(startVisual.x, startVisual.y);
        animatedOverrides.put(move.playerId, overridePt);

        final PointF endVisualFallback = new PointF();
        computeVisualCenter(targetPlayers, move.playerId, cell, baseRadius, endVisualFallback);
        final PointF specialDestCenter = new PointF();
        if (hasSpecial) getPixelCenterForSquare(move.normalDestination, specialDestCenter);
        final float[] animPos = new float[2];
        final int[] lastHopStep = {-1};
        final boolean[] specialStarted = {false};

        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(Math.max(300L, totalDuration));
        animator.setInterpolator(new android.view.animation.LinearInterpolator());

        animator.addUpdateListener(anim -> {
            float t = (float) anim.getAnimatedValue();
            if (t <= stepPhaseEnd) {
                float stepFraction = stepPhaseEnd > 0 ? (t / stepPhaseEnd) : 1f;
                float scaled = stepFraction * numSteps;
                int stepIdx = Math.min(numSteps - 1, (int) scaled);
                float stepFrac = Math.min(1f, Math.max(0f, scaled - stepIdx));

                if (stepIdx != lastHopStep[0]) {
                    lastHopStep[0] = stepIdx;
                    if (stepHopListener != null && stepIdx < stepSquares.size()) {
                        stepHopListener.onStepHop(stepSquares.get(stepIdx));
                    }
                }

                PointF a = stepWaypoints.get(stepIdx);
                PointF b = stepWaypoints.get(stepIdx + 1);
                float hopHeight = Math.max(14f, boardRect.width() * 0.05f);
                float arc = (float) (Math.sin(stepFrac * Math.PI) * hopHeight);

                overridePt.x = a.x + (b.x - a.x) * stepFrac;
                overridePt.y = a.y + (b.y - a.y) * stepFrac - arc;
            } else if (t <= pausePhaseEnd) {
                overridePt.x = specialDestCenter.x;
                overridePt.y = specialDestCenter.y;
            } else {
                if (hasSpecial && !specialStarted[0]) {
                    specialStarted[0] = true;
                    if (stepHopListener != null) {
                        stepHopListener.onSpecialMoveTransition(move.specialMoveType);
                    }
                }
                float specialFrac = (pausePhaseEnd < 1f) ? (t - pausePhaseEnd) / (1f - pausePhaseEnd) : 1f;
                float eased = (float) (0.5f - 0.5f * Math.cos(specialFrac * Math.PI));
                if (specialMeasure != null) {
                    specialMeasure.getPosTan(specialLen * Math.min(1f, Math.max(0f, eased)), animPos, null);
                    overridePt.x = animPos[0];
                    overridePt.y = animPos[1];
                } else {
                    overridePt.x = endVisualFallback.x;
                    overridePt.y = endVisualFallback.y;
                }
            }

            clampToView(overridePt, margin);
            postInvalidateOnAnimation();
        });

        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!cancelled) {
                    setStateImmediate(targetPlayers, nextTurnPlayerId);
                    if (onComplete != null) onComplete.run();
                }
            }
        });

        currentAnimator = animator;
        animator.start();
    }

    private void updateGeometryBounds(int w, int h) {
        float pad = Math.max(4f, w * 0.012f);
        float gap = Math.max(4f, w * 0.016f);
        float maxGridByW = w - pad * 2f;
        float maxGridByH = Math.max(40f, h - pad * 2f - gap) / 1.115f;
        float gridSide = Math.min(maxGridByW, maxGridByH);
        float left = (w - gridSide) * 0.5f;
        boardRect.set(left, pad, left + gridSide, pad + gridSide);

        float railTop = boardRect.bottom + gap;
        float railBottom = Math.max(railTop + 18f, h - pad);
        startRailRect.set(boardRect.left, railTop, boardRect.right, railBottom);
    }

    private void clampToView(PointF pt, float margin) {
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        pt.x = Math.max(margin, Math.min(w - margin, pt.x));
        pt.y = Math.max(margin, Math.min(h - margin, pt.y));
    }

    private void computeVisualCenter(List<SnakesLaddersModels.PlayerState> stateList,
                                     String targetUserId, float cell, float baseRadius, PointF out) {
        SnakesLaddersModels.PlayerState target = null;
        int totalCount = stateList.size();
        for (int i = 0; i < totalCount; i++) {
            SnakesLaddersModels.PlayerState p = stateList.get(i);
            if (p.userId != null && p.userId.equals(targetUserId)) {
                target = p;
                break;
            }
        }
        if (target == null) {
            getPixelCenterForSquare(0, out);
            return;
        }
        int sameCount = 0;
        int rank = 0;
        for (int i = 0; i < totalCount; i++) {
            SnakesLaddersModels.PlayerState p = stateList.get(i);
            if (p.currentPosition == target.currentPosition) {
                if (p == target) rank = sameCount;
                sameCount++;
            }
        }
        if (target.currentPosition <= 0) {
            getStartRailSlotCenter(rank, Math.max(1, sameCount), out);
            return;
        }
        getPixelCenterForSquare(target.currentPosition, out);
        if (sameCount > 1) {
            float spread = cell * 0.20f;
            float angle = (float) ((2 * Math.PI * rank) / sameCount);
            out.x += (float) Math.cos(angle) * spread;
            out.y += (float) Math.sin(angle) * spread;
        }
        clampToView(out, baseRadius + 4f);
    }

    private void getStartRailSlotCenter(int slotIndex, int totalAtStart, PointF out) {
        float slotSpacing = Math.max(startRailRect.height() * 0.95f, startRailRect.width() * 0.11f);
        float firstX = startRailRect.left + startRailRect.height() * 0.72f;
        out.set(firstX + slotIndex * slotSpacing, startRailRect.centerY());
    }

    private void getPixelCenterForSquare(int square, PointF out) {
        int rows = boardConfig.rows;
        int cols = boardConfig.columns;
        if (square <= 0) {
            getStartRailSlotCenter(0, 1, out);
            return;
        }
        float nx = SnakesLaddersCoordinates.normalizedCenterX(square, rows, cols);
        float ny = SnakesLaddersCoordinates.normalizedCenterY(square, rows, cols);
        out.set(boardRect.left + nx * boardRect.width(), boardRect.top + ny * boardRect.height());
    }

    private void populateSnakePath(Path outPath, PointF head, PointF tail, float cell) {
        outPath.reset();
        outPath.moveTo(head.x, head.y);
        float dx = tail.x - head.x;
        float dy = tail.y - head.y;
        float dist = (float) Math.hypot(dx, dy);
        if (dist < 1f) {
            outPath.lineTo(tail.x, tail.y);
            return;
        }
        float nx = -dy / dist;
        float ny = dx / dist;
        float wave = Math.max(cell * 0.52f, dist * 0.16f);

        float cx1 = head.x + dx * 0.33f + nx * wave;
        float cy1 = head.y + dy * 0.33f + ny * wave;
        float midX = head.x + dx * 0.50f;
        float midY = head.y + dy * 0.50f;
        float cx2 = head.x + dx * 0.67f - nx * wave;
        float cy2 = head.y + dy * 0.67f - ny * wave;

        outPath.quadTo(cx1, cy1, midX, midY);
        outPath.quadTo(cx2, cy2, tail.x, tail.y);
    }

    private void ensureStaticBoardBitmap() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (staticBoardBitmap == null || staticBoardBitmap.getWidth() != w || staticBoardBitmap.getHeight() != h) {
            if (staticBoardBitmap != null) staticBoardBitmap.recycle();
            staticBoardBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            staticBoardCanvas = new Canvas(staticBoardBitmap);
            staticBoardDirty = true;
        }
        if (!staticBoardDirty || staticBoardCanvas == null) return;

        staticBoardBitmap.eraseColor(Color.TRANSPARENT);
        updateGeometryBounds(w, h);

        int rows = boardConfig.rows;
        int cols = boardConfig.columns;
        float cellW = boardRect.width() / cols;
        float cellH = boardRect.height() / rows;

        numFillPaint.setTextSize(cellH * 0.27f);
        subLabelPaint.setTextSize(cellH * 0.19f);

        // 1. 10x10 Pastel Checkerboard Tiles & Numbers
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                float left = boardRect.left + col * cellW;
                float top = boardRect.top + row * cellH;
                int sq = SnakesLaddersCoordinates.gridToSquare(row, col, rows, cols);

                if (sq == 100) {
                    pastelTilePaint.setColor(Color.parseColor("#FDE68A"));
                    staticBoardCanvas.drawRect(left, top, left + cellW, top + cellH, pastelTilePaint);
                } else if (sq == 1) {
                    pastelTilePaint.setColor(Color.parseColor("#D1FAE5"));
                    staticBoardCanvas.drawRect(left, top, left + cellW, top + cellH, pastelTilePaint);
                } else if (((row + col) % 2) == 0) {
                    pastelTilePaint.setColor(PASTEL_TILES[(row + (col / 2)) % PASTEL_TILES.length]);
                    staticBoardCanvas.drawRect(left, top, left + cellW, top + cellH, pastelTilePaint);
                } else {
                    staticBoardCanvas.drawRect(left, top, left + cellW, top + cellH, lightTilePaint);
                }

                if (boardConfig.isLadderStart(sq)) {
                    specialBadgePaint.setColor(Color.parseColor("#2410B981"));
                    staticBoardCanvas.drawRect(left + 1.5f, top + 1.5f, left + cellW - 1.5f, top + cellH - 1.5f, specialBadgePaint);
                } else if (boardConfig.isSnakeHead(sq)) {
                    specialBadgePaint.setColor(Color.parseColor("#24EF4444"));
                    staticBoardCanvas.drawRect(left + 1.5f, top + 1.5f, left + cellW - 1.5f, top + cellH - 1.5f, specialBadgePaint);
                }

                staticBoardCanvas.drawRect(left, top, left + cellW, top + cellH, gridBorderPaint);

                float numX = left + cellW * 0.12f;
                float numY = top + cellH * 0.34f;
                numFillPaint.setColor(sq == 100 ? Color.parseColor("#92400E") : Color.parseColor("#334155"));
                staticBoardCanvas.drawText(String.valueOf(sq), numX, numY, numFillPaint);

                float cx = left + cellW * 0.5f;
                if (sq == 1) {
                    subLabelPaint.setColor(Color.parseColor("#047857"));
                    staticBoardCanvas.drawText("START", cx, top + cellH * 0.84f, subLabelPaint);
                } else if (sq == 100) {
                    subLabelPaint.setColor(Color.parseColor("#B45309"));
                    staticBoardCanvas.drawText("WIN", cx, top + cellH * 0.84f, subLabelPaint);
                }
            }
        }

        staticBoardCanvas.drawRect(boardRect, outerFramePaint);

        // 2. Dedicated Off-Board Start Bench (Pos 0)
        float railCorner = Math.min(14f, startRailRect.height() * 0.35f);
        staticBoardCanvas.drawRoundRect(startRailRect, railCorner, railCorner, startRailPaint);
        staticBoardCanvas.drawRoundRect(startRailRect, railCorner, railCorner, startRailBorderPaint);
        float slotR = Math.max(8f, Math.min(cellW * 0.28f, startRailRect.height() * 0.34f));
        for (int s = 0; s < 4; s++) {
            getStartRailSlotCenter(s, 4, tempCenter);
            staticBoardCanvas.drawCircle(tempCenter.x, tempCenter.y, slotR, startSlotPaint);
        }
        startRailLabelPaint.setTextSize(Math.max(10f, startRailRect.height() * 0.34f));
        float railLabelY = startRailRect.centerY() - ((startRailLabelPaint.descent() + startRailLabelPaint.ascent()) * 0.5f);
        staticBoardCanvas.drawText("START BENCH · POS 0", startRailRect.right - railCorner, railLabelY, startRailLabelPaint);

        // 3. Ladders
        drawLadders(staticBoardCanvas, cellW);

        // 4. Multi-Colored Snakes with Tapered Shadows & Tangent-Aligned Heads
        drawSnakes(staticBoardCanvas, cellW);

        staticBoardDirty = false;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        ensureStaticBoardBitmap();
        if (staticBoardBitmap != null) {
            canvas.drawBitmap(staticBoardBitmap, 0f, 0f, null);
        }

        float cellW = boardRect.width() / Math.max(1, boardConfig.columns);
        drawTokens(canvas, cellW);
    }

    private void drawLadders(Canvas canvas, float cell) {
        float railHalf = cell * 0.18f;
        float railWidth = Math.max(3.5f, cell * 0.085f);
        float rungWidth = Math.max(2.6f, cell * 0.068f);
        ladderShadowPaint.setStrokeWidth(railWidth + 2.5f);
        ladderRailPaint.setStrokeWidth(railWidth);
        ladderHighlightPaint.setStrokeWidth(Math.max(1.2f, railWidth * 0.28f));
        ladderRungPaint.setStrokeWidth(rungWidth);

        for (SnakesLaddersBoardConfig.LadderDef ladder : boardConfig.ladders) {
            getPixelCenterForSquare(ladder.start, tempStartPt);
            getPixelCenterForSquare(ladder.end, tempEndPt);
            float dx = tempEndPt.x - tempStartPt.x;
            float dy = tempEndPt.y - tempStartPt.y;
            float len = (float) Math.hypot(dx, dy);
            if (len < 1f) continue;
            float nx = (-dy / len) * railHalf;
            float ny = (dx / len) * railHalf;

            canvas.drawLine(tempStartPt.x + nx + 2f, tempStartPt.y + ny + 3f, tempEndPt.x + nx + 2f, tempEndPt.y + ny + 3f, ladderShadowPaint);
            canvas.drawLine(tempStartPt.x - nx + 2f, tempStartPt.y - ny + 3f, tempEndPt.x - nx + 2f, tempEndPt.y - ny + 3f, ladderShadowPaint);

            int rungs = Math.max(3, Math.round(len / (cell * 0.42f)));
            for (int r = 1; r < rungs; r++) {
                float t = (float) r / rungs;
                float mx = tempStartPt.x + dx * t;
                float my = tempStartPt.y + dy * t;
                canvas.drawLine(mx - nx, my - ny, mx + nx, my + ny, ladderRungPaint);
            }

            canvas.drawLine(tempStartPt.x + nx, tempStartPt.y + ny, tempEndPt.x + nx, tempEndPt.y + ny, ladderRailPaint);
            canvas.drawLine(tempStartPt.x - nx, tempStartPt.y - ny, tempEndPt.x - nx, tempEndPt.y - ny, ladderRailPaint);
            canvas.drawLine(tempStartPt.x + nx - 1f, tempStartPt.y + ny - 1f, tempEndPt.x + nx - 1f, tempEndPt.y + ny - 1f, ladderHighlightPaint);
            canvas.drawLine(tempStartPt.x - nx - 1f, tempStartPt.y - ny - 1f, tempEndPt.x - nx - 1f, tempEndPt.y - ny - 1f, ladderHighlightPaint);
        }
    }

    private void drawSnakes(Canvas canvas, float cell) {
        float strokeW = Math.max(5f, cell * 0.23f);
        snakeTonguePaint.setStrokeWidth(Math.max(1.5f, cell * 0.036f));

        for (int sIdx = 0; sIdx < boardConfig.snakes.size(); sIdx++) {
            SnakesLaddersBoardConfig.SnakeDef snake = boardConfig.snakes.get(sIdx);
            int[] pal = SNAKE_PALETTES[sIdx % SNAKE_PALETTES.length];
            int mainColor = pal[0];
            int accentColor = pal[1];

            getPixelCenterForSquare(snake.head, tempStartPt);
            getPixelCenterForSquare(snake.tail, tempEndPt);
            populateSnakePath(tempPath, tempStartPt, tempEndPt, cell);

            tempPathMeasure.setPath(tempPath, false);
            float totalLen = tempPathMeasure.getLength();
            int segs = Math.max(20, Math.round(totalLen / Math.max(3f, cell * 0.09f)));

            // Tapered drop shadow pass matching exact body taper all the way to tail tip
            for (int i = segs; i >= 0; i--) {
                float frac = (float) i / segs;
                tempPathMeasure.getPosTan(totalLen * frac, tempPos, null);
                float r = (strokeW * 0.56f) * (1.0f - frac * 0.78f) + 1.4f;
                canvas.drawCircle(tempPos[0] + 2f, tempPos[1] + 3.2f, r, snakeShadowFillPaint);
            }

            // Tapered body pass
            snakeBodyPaint.setColor(mainColor);
            for (int i = segs; i >= 0; i--) {
                float frac = (float) i / segs;
                tempPathMeasure.getPosTan(totalLen * frac, tempPos, null);
                float r = (strokeW * 0.56f) * (1.0f - frac * 0.78f);
                canvas.drawCircle(tempPos[0], tempPos[1], r, snakeBodyPaint);
            }

            // Dorsal scale spots along spine
            snakeSpotPaint.setColor(accentColor);
            int spots = Math.max(4, Math.round(totalLen / (cell * 0.38f)));
            for (int i = 1; i < spots; i++) {
                float frac = (float) i / spots;
                tempPathMeasure.getPosTan(totalLen * frac, tempPos, null);
                float spotR = (strokeW * 0.25f) * (1.0f - frac * 0.65f);
                canvas.drawCircle(tempPos[0], tempPos[1], spotR, snakeSpotPaint);
            }

            // Align snake head, eyes, and forked tongue outward along the neck tangent vector
            float headAngleDeg = 0f;
            if (totalLen > 1f) {
                tempPathMeasure.getPosTan(0f, tempPos, tempTan);
                // Path runs head -> tail; outward mouth faces opposite (-tan[0], -tan[1]).
                // Local forked tongue points along -Y, so rotate by atan2(vy, vx) + 90 deg.
                headAngleDeg = (float) Math.toDegrees(Math.atan2(-tempTan[1], -tempTan[0])) + 90f;
            }

            float headRadius = strokeW * 0.82f;
            canvas.save();
            canvas.rotate(headAngleDeg, tempStartPt.x, tempStartPt.y);

            float tongueLen = strokeW * 0.70f;
            float ty = tempStartPt.y - strokeW * 0.55f;
            canvas.drawLine(tempStartPt.x, ty, tempStartPt.x, ty - tongueLen * 0.6f, snakeTonguePaint);
            canvas.drawLine(tempStartPt.x, ty - tongueLen * 0.6f, tempStartPt.x - tongueLen * 0.28f, ty - tongueLen, snakeTonguePaint);
            canvas.drawLine(tempStartPt.x, ty - tongueLen * 0.6f, tempStartPt.x + tongueLen * 0.28f, ty - tongueLen, snakeTonguePaint);

            snakeSpotPaint.setColor(accentColor);
            canvas.drawCircle(tempStartPt.x, tempStartPt.y + 1.5f, headRadius, snakeSpotPaint);
            snakeBodyPaint.setColor(mainColor);
            canvas.drawCircle(tempStartPt.x, tempStartPt.y, headRadius * 0.94f, snakeBodyPaint);

            float eyeOffset = headRadius * 0.42f;
            float eyeR = headRadius * 0.34f;
            canvas.drawCircle(tempStartPt.x - eyeOffset, tempStartPt.y - eyeOffset * 0.22f, eyeR, snakeEyeWhitePaint);
            canvas.drawCircle(tempStartPt.x + eyeOffset, tempStartPt.y - eyeOffset * 0.22f, eyeR, snakeEyeWhitePaint);
            canvas.drawCircle(tempStartPt.x - eyeOffset, tempStartPt.y - eyeOffset * 0.18f, eyeR * 0.54f, snakePupilPaint);
            canvas.drawCircle(tempStartPt.x + eyeOffset, tempStartPt.y - eyeOffset * 0.18f, eyeR * 0.54f, snakePupilPaint);
            canvas.restore();
        }
    }

    private void drawTokens(Canvas canvas, float cell) {
        int count = players.size();
        if (count == 0) return;

        float baseRadius = Math.max(10f, cell * 0.32f);
        tokenRimPaint.setStrokeWidth(Math.max(2.5f, cell * 0.06f));
        tokenTextPaint.setTextSize(baseRadius * 1.15f);

        for (int i = 0; i < count; i++) {
            SnakesLaddersModels.PlayerState p = players.get(i);
            PointF override = animatedOverrides.get(p.userId);
            float radius = baseRadius;
            float cx;
            float cy;

            if (override != null) {
                cx = override.x;
                cy = override.y;
            } else {
                // Count co-located static tokens without HashMap/List allocations
                int sameCount = 0;
                int rank = 0;
                for (int j = 0; j < count; j++) {
                    SnakesLaddersModels.PlayerState other = players.get(j);
                    if (animatedOverrides.containsKey(other.userId)) continue;
                    if (other.currentPosition == p.currentPosition) {
                        if (j == i) rank = sameCount;
                        sameCount++;
                    }
                }
                if (p.currentPosition <= 0) {
                    getStartRailSlotCenter(rank, Math.max(1, sameCount), tempCenter);
                    radius = Math.min(baseRadius * 0.90f, startRailRect.height() * 0.33f);
                } else {
                    getPixelCenterForSquare(p.currentPosition, tempCenter);
                    if (sameCount > 1) {
                        float spread = cell * 0.20f;
                        float angle = (float) ((2 * Math.PI * rank) / sameCount);
                        tempCenter.x += (float) Math.cos(angle) * spread;
                        tempCenter.y += (float) Math.sin(angle) * spread;
                        radius = baseRadius * 0.85f;
                    }
                    clampToView(tempCenter, radius + 4f);
                }
                cx = tempCenter.x;
                cy = tempCenter.y;
            }

            int fillColor = resolveTokenColor(p.tokenColor);
            if (p.userId != null && p.userId.equals(activeTurnPlayerId)) {
                tokenHaloPaint.setStyle(Paint.Style.FILL);
                tokenHaloPaint.setColor(Color.argb(90, Color.red(fillColor), Color.green(fillColor), Color.blue(fillColor)));
                canvas.drawCircle(cx, cy, radius * 1.38f, tokenHaloPaint);
            }

            canvas.drawCircle(cx + 2f, cy + 4f, radius, tokenShadowPaint);
            tokenFillPaint.setStyle(Paint.Style.FILL);
            tokenFillPaint.setColor(fillColor);
            canvas.drawCircle(cx, cy, radius, tokenFillPaint);
            canvas.drawCircle(cx - radius * 0.26f, cy - radius * 0.28f, radius * 0.26f, tokenHighlightPaint);
            canvas.drawCircle(cx, cy, radius, tokenRimPaint);

            String initial = (p.name != null && !p.name.trim().isEmpty())
                    ? String.valueOf(Character.toUpperCase(p.name.trim().charAt(0)))
                    : "P";
            float textY = cy - ((tokenTextPaint.descent() + tokenTextPaint.ascent()) / 2f);
            canvas.drawText(initial, cx, textY, tokenTextPaint);
        }
    }

    public static int resolveTokenColor(String colorName) {
        if ("blue".equalsIgnoreCase(colorName)) return Color.parseColor("#2563EB");
        if ("green".equalsIgnoreCase(colorName)) return Color.parseColor("#10B981");
        if ("yellow".equalsIgnoreCase(colorName)) return Color.parseColor("#F59E0B");
        return Color.parseColor("#EF4444");
    }

    @Override
    protected void onDetachedFromWindow() {
        if (currentAnimator != null) {
            currentAnimator.cancel();
            currentAnimator = null;
        }
        if (staticBoardBitmap != null) {
            staticBoardBitmap.recycle();
            staticBoardBitmap = null;
            staticBoardCanvas = null;
        }
        super.onDetachedFromWindow();
    }

    private final class BoardTouchHelper extends ExploreByTouchHelper {
        private final PointF probePt = new PointF();

        BoardTouchHelper(@NonNull View host) {
            super(host);
        }

        @Override
        protected int getVirtualViewAt(float x, float y) {
            if (startRailRect.contains(x, y)) return 0;
            if (!boardRect.contains(x, y)) return INVALID_ID;
            float cellW = boardRect.width() / Math.max(1, boardConfig.columns);
            float cellH = boardRect.height() / Math.max(1, boardConfig.rows);
            int col = Math.min(boardConfig.columns - 1, Math.max(0, (int) ((x - boardRect.left) / cellW)));
            int row = Math.min(boardConfig.rows - 1, Math.max(0, (int) ((y - boardRect.top) / cellH)));
            return SnakesLaddersCoordinates.gridToSquare(row, col, boardConfig.rows, boardConfig.columns);
        }

        @Override
        protected void getVisibleVirtualViews(List<Integer> virtualViewIds) {
            if (boardRect.width() <= 0f) return;
            virtualViewIds.add(0);
            int maxSq = boardConfig.rows * boardConfig.columns;
            for (int sq = 1; sq <= maxSq; sq++) {
                boolean occupied = false;
                for (SnakesLaddersModels.PlayerState p : players) {
                    if (p.currentPosition == sq) {
                        occupied = true;
                        break;
                    }
                }
                if (occupied || sq == 1 || sq == maxSq
                        || boardConfig.isLadderStart(sq)
                        || boardConfig.isSnakeHead(sq)) {
                    virtualViewIds.add(sq);
                }
            }
        }

        @Nullable
        private Integer findLadderTarget(int sq) {
            for (SnakesLaddersBoardConfig.LadderDef l : boardConfig.ladders) {
                if (l.start == sq) return l.end;
            }
            return null;
        }

        @Nullable
        private Integer findSnakeTarget(int sq) {
            for (SnakesLaddersBoardConfig.SnakeDef s : boardConfig.snakes) {
                if (s.head == sq) return s.tail;
            }
            return null;
        }

        @Override
        protected void onPopulateNodeForVirtualView(int virtualViewId, @NonNull AccessibilityNodeInfoCompat node) {
            StringBuilder desc = new StringBuilder();
            if (virtualViewId == 0) {
                desc.append("Start Bench position 0");
                for (SnakesLaddersModels.PlayerState p : players) {
                    if (p.currentPosition <= 0) {
                        desc.append(", ").append(p.name != null ? p.name : "Player");
                    }
                }
                node.setContentDescription(desc.toString());
                node.setBoundsInParent(new Rect(
                        Math.round(startRailRect.left), Math.round(startRailRect.top),
                        Math.round(startRailRect.right), Math.round(startRailRect.bottom)));
                return;
            }
            desc.append("Square ").append(virtualViewId);
            Integer ladderTo = findLadderTarget(virtualViewId);
            if (ladderTo != null) desc.append(", ladder up to ").append(ladderTo);
            Integer snakeTo = findSnakeTarget(virtualViewId);
            if (snakeTo != null) desc.append(", snake down to ").append(snakeTo);
            for (SnakesLaddersModels.PlayerState p : players) {
                if (p.currentPosition == virtualViewId) {
                    desc.append(", ").append(p.name != null ? p.name : "Player").append(" token");
                }
            }
            node.setContentDescription(desc.toString());
            getPixelCenterForSquare(virtualViewId, probePt);
            float halfW = Math.max(24f, boardRect.width() / Math.max(1, boardConfig.columns) * 0.5f);
            float halfH = Math.max(24f, boardRect.height() / Math.max(1, boardConfig.rows) * 0.5f);
            node.setBoundsInParent(new Rect(
                    Math.round(probePt.x - halfW), Math.round(probePt.y - halfH),
                    Math.round(probePt.x + halfW), Math.round(probePt.y + halfH)));
        }

        @Override
        protected boolean onPerformActionForVirtualView(int virtualViewId, int action, @Nullable Bundle arguments) {
            return false;
        }
    }
}
