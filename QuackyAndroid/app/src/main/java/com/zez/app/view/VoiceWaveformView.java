package com.zez.app.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;

/**
 * Lightweight zero-allocation waveform bar view supporting:
 * 1) Deterministic seeded waveform for message playback bubbles (with touch-to-seek)
 * 2) Live rolling amplitude bars while recording a voice note
 */
public class VoiceWaveformView extends View {
    public interface OnSeekListener {
        void onSeek(float progressFraction);
    }

    private static final int BAR_COUNT = 28;
    private final float[] amplitudes = new float[BAR_COUNT];
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

    private float progress = 0f;
    private int playedColor = 0xFF22C55E;
    private int unplayedColor = 0x6694A3B8;
    private boolean seekEnabled = true;
    private OnSeekListener seekListener;

    public VoiceWaveformView(Context context) {
        super(context);
        init();
    }

    public VoiceWaveformView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public VoiceWaveformView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        barPaint.setStyle(Paint.Style.FILL);
        setSeed("default");
    }

    public void setColors(@ColorInt int playedColor, @ColorInt int unplayedColor) {
        this.playedColor = playedColor;
        this.unplayedColor = unplayedColor;
        invalidate();
    }

    public void setSeekEnabled(boolean enabled) {
        this.seekEnabled = enabled;
    }

    public void setOnSeekListener(OnSeekListener listener) {
        this.seekListener = listener;
    }

    public void setProgress(float fraction) {
        float clamped = Math.max(0f, Math.min(1f, fraction));
        if (Math.abs(clamped - progress) > 0.004f) {
            progress = clamped;
            invalidate();
        }
    }

    public float getProgress() {
        return progress;
    }

    public void setSeed(@Nullable String seed) {
        long h = 1125899906842597L;
        if (seed != null) {
            for (int i = 0; i < seed.length(); i++) {
                h = 31L * h + seed.charAt(i);
            }
        }
        for (int i = 0; i < BAR_COUNT; i++) {
            h = h * 6364136223846793005L + 1442695040888963407L;
            int val = (int) ((h >>> 32) & 0xFF);
            float normalized = 0.22f + (val / 255f) * 0.78f;
            float envelope = 0.75f + 0.25f * (float) Math.sin((Math.PI * i) / (BAR_COUNT - 1));
            amplitudes[i] = Math.max(0.18f, Math.min(1f, normalized * envelope));
        }
        invalidate();
    }

    public void resetLiveAmplitudes() {
        for (int i = 0; i < BAR_COUNT; i++) {
            amplitudes[i] = 0.16f;
        }
        progress = 1f;
        invalidate();
    }

    public void pushLiveAmplitude(float normalized0to1) {
        float clamped = Math.max(0.14f, Math.min(1f, normalized0to1));
        System.arraycopy(amplitudes, 1, amplitudes, 0, BAR_COUNT - 1);
        amplitudes[BAR_COUNT - 1] = clamped;
        progress = 1f;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth() - getPaddingLeft() - getPaddingRight();
        int h = getHeight() - getPaddingTop() - getPaddingBottom();
        if (w <= 0 || h <= 0) return;

        float slotW = (float) w / BAR_COUNT;
        float barW = Math.max(2f, slotW * 0.56f);
        float radius = barW * 0.5f;
        float leftBase = getPaddingLeft() + (slotW - barW) * 0.5f;
        float centerY = getPaddingTop() + h * 0.5f;
        int playedIndex = Math.round(progress * BAR_COUNT);

        for (int i = 0; i < BAR_COUNT; i++) {
            float barH = Math.max(barW, amplitudes[i] * h * 0.9f);
            float left = leftBase + i * slotW;
            barRect.set(left, centerY - barH * 0.5f, left + barW, centerY + barH * 0.5f);
            barPaint.setColor(i < playedIndex ? playedColor : unplayedColor);
            canvas.drawRoundRect(barRect, radius, radius, barPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!seekEnabled || seekListener == null) {
            return super.onTouchEvent(event);
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            int w = Math.max(1, getWidth() - getPaddingLeft() - getPaddingRight());
            float frac = Math.max(0f, Math.min(1f, (event.getX() - getPaddingLeft()) / w));
            progress = frac;
            invalidate();
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(action != MotionEvent.ACTION_UP);
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_MOVE) {
                seekListener.onSeek(frac);
            }
            return true;
        }
        return super.onTouchEvent(event);
    }
}
