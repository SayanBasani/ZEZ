package com.zez.app.wallpaper;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Vector-drawn built-in Nature, Abstract, and Minimal wallpaper renderer.
 * Scales crisply to any thumbnail or full-screen chat container without large bitmap allocations.
 */
public class BuiltinSceneDrawable extends Drawable {

    private final String presetId;
    private final int primaryColor;
    private final int secondaryColor;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int alpha = 255;

    public BuiltinSceneDrawable(@Nullable String presetId, int primaryColor, int secondaryColor) {
        this.presetId = presetId != null ? presetId : WallpaperRepository.SCENE_MINIMAL_PAPER;
        this.primaryColor = primaryColor;
        this.secondaryColor = secondaryColor;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        int w = b.width();
        int h = b.height();
        if (w <= 0 || h <= 0) return;

        canvas.save();
        canvas.translate(b.left, b.top);

        switch (presetId) {
            case WallpaperRepository.SCENE_NATURE_MOUNTAINS:
                drawMountains(canvas, w, h);
                break;
            case WallpaperRepository.SCENE_NATURE_PINE:
                drawPineHorizon(canvas, w, h);
                break;
            case WallpaperRepository.SCENE_NATURE_STARRY:
                drawStarryRidge(canvas, w, h);
                break;
            case WallpaperRepository.SCENE_NATURE_COAST:
                drawCoastline(canvas, w, h);
                break;
            case WallpaperRepository.SCENE_ABSTRACT_WAVES:
                drawFlowingWaves(canvas, w, h);
                break;
            case WallpaperRepository.SCENE_ABSTRACT_ARCS:
                drawBauhausArcs(canvas, w, h);
                break;
            case WallpaperRepository.SCENE_ABSTRACT_PRISM:
                drawPrismMesh(canvas, w, h);
                break;
            case WallpaperRepository.SCENE_ABSTRACT_ORBS:
                drawSoftOrbs(canvas, w, h);
                break;
            case WallpaperRepository.SCENE_MINIMAL_GRID:
                drawMinimalGrid(canvas, w, h);
                break;
            case WallpaperRepository.SCENE_MINIMAL_HORIZON:
                drawMinimalHorizon(canvas, w, h);
                break;
            case WallpaperRepository.SCENE_MINIMAL_PAPER:
            default:
                drawMinimalPaper(canvas, w, h);
                break;
        }

        canvas.restore();
    }

    private void drawMountains(Canvas c, int w, int h) {
        paint.setShader(new LinearGradient(0, 0, 0, h,
                primaryColor, secondaryColor, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        paint.setColor(Color.argb(65, 255, 255, 255));
        c.drawCircle(w * 0.78f, h * 0.22f, Math.min(w, h) * 0.08f, paint);

        int r1 = androidx.core.graphics.ColorUtils.blendARGB(primaryColor, secondaryColor, 0.35f);
        int r2 = androidx.core.graphics.ColorUtils.blendARGB(primaryColor, secondaryColor, 0.65f);
        int r3 = androidx.core.graphics.ColorUtils.blendARGB(secondaryColor, primaryColor, 0.20f);
        drawRidge(c, w, h, 0.56f, 0.36f, androidx.core.graphics.ColorUtils.setAlphaComponent(r1, 130));
        drawRidge(c, w, h, 0.68f, 0.52f, androidx.core.graphics.ColorUtils.setAlphaComponent(r2, 180));
        drawRidge(c, w, h, 0.80f, 0.68f, androidx.core.graphics.ColorUtils.setAlphaComponent(r3, 225));
    }

    private void drawPineHorizon(Canvas c, int w, int h) {
        paint.setShader(new LinearGradient(0, 0, 0, h,
                primaryColor, secondaryColor, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        paint.setColor(Color.argb(55, 255, 255, 255));
        c.drawCircle(w * 0.25f, h * 0.25f, Math.min(w, h) * 0.14f, paint);

        int r1 = androidx.core.graphics.ColorUtils.blendARGB(primaryColor, secondaryColor, 0.45f);
        int r2 = androidx.core.graphics.ColorUtils.blendARGB(primaryColor, secondaryColor, 0.75f);
        drawRidge(c, w, h, 0.62f, 0.48f, androidx.core.graphics.ColorUtils.setAlphaComponent(r1, 140));
        drawRidge(c, w, h, 0.76f, 0.64f, androidx.core.graphics.ColorUtils.setAlphaComponent(r2, 210));
    }

    private void drawStarryRidge(Canvas c, int w, int h) {
        paint.setShader(new LinearGradient(0, 0, 0, h,
                primaryColor, secondaryColor, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        paint.setColor(Color.argb(145, 226, 232, 240));
        float[] sx = {0.12f, 0.28f, 0.45f, 0.64f, 0.82f, 0.19f, 0.56f, 0.74f, 0.90f, 0.37f};
        float[] sy = {0.14f, 0.24f, 0.10f, 0.20f, 0.15f, 0.36f, 0.31f, 0.41f, 0.28f, 0.44f};
        float r = Math.max(1.4f, Math.min(w, h) * 0.0045f);
        for (int i = 0; i < sx.length; i++) {
            c.drawCircle(w * sx[i], h * sy[i], (i % 3 == 0) ? r * 1.5f : r, paint);
        }

        int ridgeColor = androidx.core.graphics.ColorUtils.blendARGB(primaryColor, secondaryColor, 0.72f);
        drawRidge(c, w, h, 0.72f, 0.56f, androidx.core.graphics.ColorUtils.setAlphaComponent(ridgeColor, 220));
    }

    private void drawCoastline(Canvas c, int w, int h) {
        paint.setShader(new LinearGradient(0, 0, 0, h,
                primaryColor, secondaryColor, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        paint.setColor(Color.argb(110, 255, 255, 255));
        c.drawCircle(w * 0.72f, h * 0.24f, Math.min(w, h) * 0.11f, paint);

        Path wave1 = new Path();
        wave1.moveTo(0, h * 0.68f);
        wave1.quadTo(w * 0.35f, h * 0.62f, w * 0.70f, h * 0.69f);
        wave1.quadTo(w * 0.88f, h * 0.72f, w, h * 0.67f);
        wave1.lineTo(w, h);
        wave1.lineTo(0, h);
        wave1.close();
        paint.setColor(Color.argb(120, 56, 189, 248));
        c.drawPath(wave1, paint);

        Path wave2 = new Path();
        wave2.moveTo(0, h * 0.80f);
        wave2.quadTo(w * 0.42f, h * 0.76f, w, h * 0.82f);
        wave2.lineTo(w, h);
        wave2.lineTo(0, h);
        wave2.close();
        paint.setColor(Color.argb(150, 14, 116, 144));
        c.drawPath(wave2, paint);
    }

    private void drawFlowingWaves(Canvas c, int w, int h) {
        paint.setColor(primaryColor);
        c.drawRect(0, 0, w, h, paint);

        int[] alphas = {38, 52, 68};
        float[] offsets = {0.35f, 0.55f, 0.75f};
        for (int i = 0; i < 3; i++) {
            Path p = new Path();
            p.moveTo(0, h * offsets[i]);
            p.cubicTo(w * 0.3f, h * (offsets[i] - 0.12f),
                    w * 0.7f, h * (offsets[i] + 0.12f),
                    w, h * (offsets[i] - 0.04f));
            p.lineTo(w, h);
            p.lineTo(0, h);
            p.close();
            paint.setColor(Color.argb(alphas[i], Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)));
            c.drawPath(p, paint);
        }
    }

    private void drawBauhausArcs(Canvas c, int w, int h) {
        paint.setColor(primaryColor);
        c.drawRect(0, 0, w, h, paint);

        paint.setColor(Color.argb(38, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)));
        c.drawCircle(w * 0.85f, h * 0.18f, Math.min(w, h) * 0.32f, paint);

        paint.setColor(Color.argb(28, 30, 41, 59));
        c.drawCircle(w * 0.15f, h * 0.78f, Math.min(w, h) * 0.36f, paint);
    }

    private void drawPrismMesh(Canvas c, int w, int h) {
        paint.setShader(new LinearGradient(0, 0, w, h, primaryColor, Color.parseColor("#0F172A"), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        paint.setShader(new RadialGradient(w * 0.25f, h * 0.25f, Math.max(w, h) * 0.55f,
                Color.argb(95, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);

        paint.setShader(new RadialGradient(w * 0.85f, h * 0.75f, Math.max(w, h) * 0.50f,
                Color.argb(75, 56, 189, 248), Color.TRANSPARENT, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
    }

    private void drawSoftOrbs(Canvas c, int w, int h) {
        paint.setColor(primaryColor);
        c.drawRect(0, 0, w, h, paint);

        paint.setShader(new RadialGradient(w * 0.2f, h * 0.25f, Math.max(w, h) * 0.45f,
                Color.argb(65, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);

        paint.setShader(new RadialGradient(w * 0.8f, h * 0.75f, Math.max(w, h) * 0.45f,
                Color.argb(55, 59, 130, 246), Color.TRANSPARENT, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
    }

    private void drawMinimalPaper(Canvas c, int w, int h) {
        paint.setShader(new LinearGradient(0, 0, 0, h, primaryColor, secondaryColor, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
    }

    private void drawMinimalGrid(Canvas c, int w, int h) {
        paint.setColor(primaryColor);
        c.drawRect(0, 0, w, h, paint);

        paint.setColor(Color.argb(90, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)));
        paint.setStrokeWidth(1.2f);
        float step = Math.max(24f, Math.min(w, h) / 14f);
        for (float x = step; x < w; x += step) {
            c.drawLine(x, 0, x, h, paint);
        }
        for (float y = step; y < h; y += step) {
            c.drawLine(0, y, w, y, paint);
        }
    }

    private void drawMinimalHorizon(Canvas c, int w, int h) {
        paint.setShader(new LinearGradient(0, 0, 0, h, primaryColor, secondaryColor, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        paint.setColor(Color.argb(70, 148, 163, 184));
        paint.setStrokeWidth(1.5f);
        c.drawLine(0, h * 0.62f, w, h * 0.62f, paint);
    }

    private void drawRidge(Canvas c, int w, int h, float yBase, float yPeak, int color) {
        Path ridge = new Path();
        ridge.moveTo(0, h * yBase);
        ridge.lineTo(w * 0.25f, h * (yPeak + 0.06f));
        ridge.lineTo(w * 0.52f, h * yPeak);
        ridge.lineTo(w * 0.78f, h * (yPeak + 0.09f));
        ridge.lineTo(w, h * (yBase - 0.04f));
        ridge.lineTo(w, h);
        ridge.lineTo(0, h);
        ridge.close();
        paint.setColor(color);
        c.drawPath(ridge, paint);
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = alpha;
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
