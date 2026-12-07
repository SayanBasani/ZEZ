package com.zez.app.games.trianglechain;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

import com.zez.app.R;
import com.zez.app.theme.ThemeManager;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class TriangleChainBoardView extends View {

    public interface OnBandSelectedListener {
        void onBandSelected(int startPegId, int endPegId);
    }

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

    private final Paint bgHexPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p1TriPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p2TriPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p1BandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p2BandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint previewValidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint previewInvalidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegTargetPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pegSelectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path triPath = new Path();

    public TriangleChainBoardView(Context context) {
        super(context);
        init(context);
    }

    public TriangleChainBoardView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public TriangleChainBoardView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        float d = getResources().getDisplayMetrics().density;

        bgHexPaint.setStyle(Paint.Style.FILL);
        bgHexPaint.setColor(ThemeManager.resolveThemeColor(ctx, R.attr.colorThemeSurface));

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1.5f * d);
        gridPaint.setColor(ThemeManager.resolveThemeColor(ctx, R.attr.colorThemeBorder));

        p1TriPaint.setStyle(Paint.Style.FILL);
        p1TriPaint.setColor(Color.argb(115, 37, 99, 235));

        p2TriPaint.setStyle(Paint.Style.FILL);
        p2TriPaint.setColor(Color.argb(115, 239, 68, 68));

        p1BandPaint.setStyle(Paint.Style.STROKE);
        p1BandPaint.setStrokeCap(Paint.Cap.ROUND);
        p1BandPaint.setStrokeWidth(6f * d);
        p1BandPaint.setColor(Color.parseColor("#2563EB"));

        p2BandPaint.setStyle(Paint.Style.STROKE);
        p2BandPaint.setStrokeCap(Paint.Cap.ROUND);
        p2BandPaint.setStrokeWidth(6f * d);
        p2BandPaint.setColor(Color.parseColor("#EF4444"));

        previewValidPaint.setStyle(Paint.Style.STROKE);
        previewValidPaint.setStrokeCap(Paint.Cap.ROUND);
        previewValidPaint.setStrokeWidth(6.5f * d);
        previewValidPaint.setColor(Color.parseColor("#10B981"));

        previewInvalidPaint.setStyle(Paint.Style.STROKE);
        previewInvalidPaint.setStrokeCap(Paint.Cap.ROUND);
        previewInvalidPaint.setStrokeWidth(3.5f * d);
        previewInvalidPaint.setColor(Color.argb(140, 245, 158, 11));

        pegPaint.setStyle(Paint.Style.FILL);
        pegPaint.setColor(ThemeManager.resolveThemeColor(ctx, R.attr.colorThemeTextPrimary));

        pegRingPaint.setStyle(Paint.Style.STROKE);
        pegRingPaint.setStrokeWidth(2f * d);
        pegRingPaint.setColor(ThemeManager.resolveThemeColor(ctx, R.attr.colorThemeCardBg));

        pegTargetPaint.setStyle(Paint.Style.STROKE);
        pegTargetPaint.setStrokeWidth(2.6f * d);
        pegTargetPaint.setColor(Color.parseColor("#10B981"));

        pegSelectedPaint.setStyle(Paint.Style.FILL);
        pegSelectedPaint.setColor(Color.parseColor("#10B981"));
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

    private void clearSelection() {
        selectedStartPegId = -1;
        validTargetPegIds = Collections.emptySet();
        isDragging = false;
        hoverTargetPegId = -1;
        invalidate();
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
        float pad = Math.min(w, h) * 0.09f;
        float usableW = Math.max(1f, w - pad * 2f);
        float usableH = Math.max(1f, h - pad * 2f);
        float scaleX = usableW / Math.max(1f, topology.maxAbsX * 2f);
        float scaleY = usableH / Math.max(1f, topology.maxAbsY * 2f);
        boardScale = Math.min(scaleX, scaleY);
        boardCenterX = w / 2f;
        boardCenterY = h / 2f;
        pegRadiusPx = Math.max(8f, boardScale * 0.155f);

        int count = topology.pegs.size();
        pegScreenX = new float[count];
        pegScreenY = new float[count];
        for (int i = 0; i < count; i++) {
            TriangleChainBoardConfig.Peg peg = topology.pegs.get(i);
            pegScreenX[i] = boardCenterX + peg.x * boardScale;
            pegScreenY[i] = boardCenterY + peg.y * boardScale;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (pegScreenX == null || topology == null) return;

        // 1. Subtle grid lines for all unit edges
        for (TriangleChainBoardConfig.Edge e : topology.edges) {
            canvas.drawLine(pegScreenX[e.a], pegScreenY[e.a], pegScreenX[e.b], pegScreenY[e.b], gridPaint);
        }

        // 2. Claimed triangles
        if (sessionState != null && !sessionState.triangleOwners.isEmpty()) {
            for (TriangleChainBoardConfig.Triangle tri : topology.triangles) {
                Integer owner = sessionState.triangleOwners.get(tri.id);
                if (owner == null) continue;
                triPath.reset();
                triPath.moveTo(pegScreenX[tri.p0], pegScreenY[tri.p0]);
                triPath.lineTo(pegScreenX[tri.p1], pegScreenY[tri.p1]);
                triPath.lineTo(pegScreenX[tri.p2], pegScreenY[tri.p2]);
                triPath.close();
                canvas.drawPath(triPath, owner == 0 ? p1TriPaint : p2TriPaint);
            }
        }

        // 3. Placed 4-peg bands
        if (sessionState != null) {
            for (TriangleChainModels.PlacedBand band : sessionState.placedBands) {
                if (band.startPegId < 0 || band.startPegId >= pegScreenX.length) continue;
                if (band.endPegId < 0 || band.endPegId >= pegScreenX.length) continue;
                Paint paint = band.playerIndex == 0 ? p1BandPaint : p2BandPaint;
                canvas.drawLine(
                        pegScreenX[band.startPegId], pegScreenY[band.startPegId],
                        pegScreenX[band.endPegId], pegScreenY[band.endPegId],
                        paint
                );
            }
        }

        // 4. Interactive drag / selection preview
        if (interactionEnabled && selectedStartPegId >= 0) {
            float sx = pegScreenX[selectedStartPegId];
            float sy = pegScreenY[selectedStartPegId];
            if (hoverTargetPegId >= 0 && validTargetPegIds.contains(hoverTargetPegId)) {
                canvas.drawLine(sx, sy, pegScreenX[hoverTargetPegId], pegScreenY[hoverTargetPegId], previewValidPaint);
            } else if (isDragging) {
                canvas.drawLine(sx, sy, dragX, dragY, previewInvalidPaint);
            }
        }

        // 5. Pegs & valid target rings
        for (int i = 0; i < topology.pegs.size(); i++) {
            float px = pegScreenX[i];
            float py = pegScreenY[i];
            if (i == selectedStartPegId) {
                canvas.drawCircle(px, py, pegRadiusPx * 1.45f, pegSelectedPaint);
            } else if (interactionEnabled && validTargetPegIds.contains(i)) {
                float ringR = (i == hoverTargetPegId) ? pegRadiusPx * 1.75f : pegRadiusPx * 1.45f;
                canvas.drawCircle(px, py, ringR, pegTargetPaint);
            }
            canvas.drawCircle(px, py, pegRadiusPx, pegPaint);
            canvas.drawCircle(px, py, pegRadiusPx * 0.45f, pegRingPaint);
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
                    // Second-tap completion!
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
                    // Keep start peg selected so user can also tap a highlighted target peg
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
