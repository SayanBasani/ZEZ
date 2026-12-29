package com.zez.app.games;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Random;

/**
 * Lightweight pre-allocated confetti burst overlay shared by all 3 QuackyAndroid games.
 * Zero per-frame allocations; auto-terminates after 2.4s to leave GPU idle.
 */
public class ConfettiOverlayView extends View {

    private static final int PARTICLE_COUNT = 80;
    private static final long BURST_DURATION_MS = 2400L;

    private static final int[] PALETTE = {
            Color.parseColor("#22B8FF"),
            Color.parseColor("#10B981"),
            Color.parseColor("#F59E0B"),
            Color.parseColor("#FF4D4D"),
            Color.parseColor("#A855F7"),
            Color.parseColor("#38BDF8")
    };

    private static final class Particle {
        float x, y;
        float vx, vy;
        float rotation, vRot;
        float sizeW, sizeH;
        int color;
        boolean circle;
    }

    private final Particle[] particles = new Particle[PARTICLE_COUNT];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private ValueAnimator animator;
    private float lastFrac = 0f;
    private float elapsedFrac = 0f;
    private boolean active = false;

    public ConfettiOverlayView(Context context) {
        super(context);
        init();
    }

    public ConfettiOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public ConfettiOverlayView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setClickable(false);
        setFocusable(false);
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            particles[i] = new Particle();
        }
        paint.setStyle(Paint.Style.FILL);
    }

    public void launchBurst() {
        if (areSystemAnimationsDisabled()) {
            stop();
            return;
        }
        stop();
        if (getWidth() <= 0 || getHeight() <= 0) {
            post(this::startBurstInternal);
            return;
        }
        startBurstInternal();
    }

    private void startBurstInternal() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float d = getResources().getDisplayMetrics().density;
        float originX = w * 0.5f;
        float originY = h * 0.24f;

        for (int i = 0; i < PARTICLE_COUNT; i++) {
            Particle p = particles[i];
            double angle = (-Math.PI * 0.92) + random.nextDouble() * (Math.PI * 0.84);
            float speed = (4.5f + random.nextFloat() * 9.5f) * d;
            p.x = originX + (random.nextFloat() - 0.5f) * w * 0.42f;
            p.y = originY + (random.nextFloat() - 0.5f) * 28f * d;
            p.vx = (float) Math.cos(angle) * speed * 0.55f + (random.nextFloat() - 0.5f) * 5f * d;
            p.vy = (float) Math.sin(angle) * speed * 0.85f - 2.5f * d;
            p.rotation = random.nextFloat() * 360f;
            p.vRot = (random.nextFloat() - 0.5f) * 14f;
            p.sizeW = (5f + random.nextFloat() * 6f) * d;
            p.sizeH = (3.5f + random.nextFloat() * 4.5f) * d;
            p.color = PALETTE[i % PALETTE.length];
            p.circle = (i % 4 == 0);
        }

        lastFrac = 0f;
        elapsedFrac = 0f;
        active = true;
        setVisibility(View.VISIBLE);

        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(BURST_DURATION_MS);
        animator.addUpdateListener(anim -> {
            float f = (float) anim.getAnimatedValue();
            float dt = Math.max(0f, (f - lastFrac) * (BURST_DURATION_MS / 16.67f));
            lastFrac = f;
            elapsedFrac = f;
            float gravity = 0.26f * d * dt;
            for (int i = 0; i < PARTICLE_COUNT; i++) {
                Particle p = particles[i];
                p.vx *= (float) Math.pow(0.985, dt);
                p.vy += gravity;
                p.x += p.vx * dt;
                p.y += p.vy * dt;
                p.rotation += p.vRot * dt;
            }
            postInvalidateOnAnimation();
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                stop();
            }

            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                stop();
            }
        });
        animator.start();
    }

    public void stop() {
        active = false;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        setVisibility(View.GONE);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stop();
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
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (!active) return;

        int fadeAlpha = elapsedFrac > 0.72f
                ? Math.max(0, Math.round(255f * (1f - (elapsedFrac - 0.72f) / 0.28f)))
                : 255;

        for (int i = 0; i < PARTICLE_COUNT; i++) {
            Particle p = particles[i];
            if (p.y > getHeight() + p.sizeW) continue;
            paint.setColor(p.color);
            paint.setAlpha(fadeAlpha);
            canvas.save();
            canvas.translate(p.x, p.y);
            canvas.rotate(p.rotation);
            if (p.circle) {
                canvas.drawCircle(0f, 0f, p.sizeH * 0.65f, paint);
            } else {
                canvas.drawRect(-p.sizeW * 0.5f, -p.sizeH * 0.5f, p.sizeW * 0.5f, p.sizeH * 0.5f, paint);
            }
            canvas.restore();
        }
    }
}
