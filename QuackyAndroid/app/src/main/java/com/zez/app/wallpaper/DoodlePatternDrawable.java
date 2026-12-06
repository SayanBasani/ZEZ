package com.zez.app.wallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Lightweight repeating vector-tile Drawable for WhatsApp-inspired decorative
 * doodle wallpapers. Uses a compact cached tile Bitmap + BitmapShader (REPEAT)
 * so chat backgrounds and RecyclerView thumbnails stay crisp and low-memory.
 */
public class DoodlePatternDrawable extends Drawable {

    private static final int TILE_CACHE_COUNT = 24;
    private static final LruCache<String, Bitmap> TILE_CACHE = new LruCache<>(TILE_CACHE_COUNT);

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int backgroundColor;
    private final int strokeColor;
    private final String patternId;
    private final float intensity;
    private int alpha = 255;

    public DoodlePatternDrawable(@NonNull Context context,
                                 @Nullable String patternId,
                                 int backgroundColor,
                                 int strokeColor,
                                 float intensity) {
        this.patternId = patternId != null ? patternId : WallpaperRepository.DOODLE_CLASSIC_CHAT;
        this.backgroundColor = backgroundColor;
        this.strokeColor = strokeColor;
        this.intensity = Math.max(0.15f, Math.min(1.0f, intensity));

        bgPaint.setColor(backgroundColor);
        bgPaint.setStyle(Paint.Style.FILL);

        float density = context.getResources().getDisplayMetrics().density;
        Bitmap tile = getOrCreateTile(density);
        BitmapShader shader = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        tilePaint.setShader(shader);
    }

    private Bitmap getOrCreateTile(float density) {
        int intensityBucket = Math.round(intensity * 20f);
        int sizePx = Math.max(120, Math.round(168f * density));
        String key = patternId + "_" + strokeColor + "_" + intensityBucket + "_" + sizePx;

        Bitmap cached = TILE_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }

        Bitmap tile = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(tile);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(strokeColor);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Math.max(1.3f, 1.45f * density));
        p.setAlpha(Math.round(95f * intensity));

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(strokeColor);
        fill.setStyle(Paint.Style.FILL);
        fill.setAlpha(Math.round(45f * intensity));

        float u = sizePx / 6f;

        if (WallpaperRepository.DOODLE_NIGHT_STARS.equals(patternId)) {
            drawCrescent(c, u * 1.1f, u * 1.0f, u * 0.42f, p);
            drawStar(c, u * 3.1f, u * 0.9f, u * 0.34f, p);
            drawCloud(c, u * 4.9f, u * 1.4f, u * 0.45f, p);
            drawSparkle(c, u * 2.0f, u * 2.7f, u * 0.28f, p);
            drawStar(c, u * 4.2f, u * 3.1f, u * 0.30f, p);
            drawCrescent(c, u * 0.9f, u * 4.3f, u * 0.36f, p);
            drawCloud(c, u * 2.9f, u * 4.8f, u * 0.44f, p);
            drawSparkle(c, u * 5.1f, u * 4.7f, u * 0.30f, p);
            drawPlanet(c, u * 1.9f, u * 1.9f, u * 0.34f, p);
            c.drawCircle(u * 4.6f, u * 2.4f, u * 0.07f, fill);
            c.drawCircle(u * 3.6f, u * 4.0f, u * 0.06f, fill);
        } else if (WallpaperRepository.DOODLE_BOTANICAL.equals(patternId)) {
            drawLeaf(c, u * 1.1f, u * 1.1f, u * 0.42f, -25f, p);
            drawFlower(c, u * 3.2f, u * 1.1f, u * 0.36f, p);
            drawDrop(c, u * 5.0f, u * 1.3f, u * 0.30f, p);
            drawFlower(c, u * 1.5f, u * 3.1f, u * 0.32f, p);
            drawLeaf(c, u * 3.7f, u * 3.0f, u * 0.42f, 35f, p);
            drawSun(c, u * 5.1f, u * 3.4f, u * 0.32f, p);
            drawDrop(c, u * 1.0f, u * 5.0f, u * 0.28f, p);
            drawLeaf(c, u * 2.8f, u * 4.9f, u * 0.40f, 15f, p);
            drawFlower(c, u * 4.8f, u * 5.0f, u * 0.34f, p);
        } else if (WallpaperRepository.DOODLE_MEDIA_FUN.equals(patternId)) {
            drawMusicNote(c, u * 1.1f, u * 1.1f, u * 0.38f, p);
            drawCamera(c, u * 3.2f, u * 1.1f, u * 0.40f, p);
            drawGift(c, u * 5.0f, u * 1.2f, u * 0.36f, p);
            drawChatBubble(c, u * 1.6f, u * 3.0f, u * 0.40f, p);
            drawMusicNote(c, u * 3.9f, u * 3.1f, u * 0.36f, p);
            drawStar(c, u * 5.2f, u * 3.1f, u * 0.28f, p);
            drawGift(c, u * 1.1f, u * 4.9f, u * 0.36f, p);
            drawCamera(c, u * 3.1f, u * 5.0f, u * 0.38f, p);
            drawSmiley(c, u * 4.9f, u * 4.9f, u * 0.34f, p, fill);
        } else if (WallpaperRepository.DOODLE_GEOMETRIC.equals(patternId)) {
            drawTriangle(c, u * 1.1f, u * 1.1f, u * 0.36f, p);
            c.drawCircle(u * 3.2f, u * 1.0f, u * 0.30f, p);
            drawDiamond(c, u * 5.0f, u * 1.2f, u * 0.34f, p);
            drawDiamond(c, u * 1.6f, u * 3.1f, u * 0.30f, p);
            drawTriangle(c, u * 3.8f, u * 3.0f, u * 0.34f, p);
            c.drawCircle(u * 5.2f, u * 3.2f, u * 0.24f, p);
            c.drawCircle(u * 1.0f, u * 5.0f, u * 0.26f, p);
            drawWave(c, u * 3.0f, u * 4.9f, u * 0.45f, p);
            drawTriangle(c, u * 5.0f, u * 5.0f, u * 0.32f, p);
        } else {
            // DOODLE_CLASSIC_CHAT
            drawChatBubble(c, u * 1.1f, u * 1.0f, u * 0.42f, p);
            drawHeart(c, u * 3.1f, u * 1.0f, u * 0.32f, p);
            drawStar(c, u * 5.0f, u * 1.2f, u * 0.32f, p);
            drawSmiley(c, u * 1.7f, u * 2.8f, u * 0.36f, p, fill);
            drawMusicNote(c, u * 3.8f, u * 2.8f, u * 0.36f, p);
            drawPhone(c, u * 5.2f, u * 3.0f, u * 0.34f, p);
            drawCloud(c, u * 1.1f, u * 4.8f, u * 0.42f, p);
            drawChatBubble(c, u * 3.2f, u * 4.9f, u * 0.38f, p);
            drawHeart(c, u * 5.0f, u * 4.9f, u * 0.30f, p);
        }

        TILE_CACHE.put(key, tile);
        return tile;
    }

    private void drawChatBubble(Canvas c, float cx, float cy, float r, Paint p) {
        RectF rect = new RectF(cx - r, cy - r * 0.72f, cx + r, cy + r * 0.58f);
        c.drawRoundRect(rect, r * 0.35f, r * 0.35f, p);
        Path tail = new Path();
        tail.moveTo(cx - r * 0.35f, cy + r * 0.58f);
        tail.lineTo(cx - r * 0.55f, cy + r * 0.92f);
        tail.lineTo(cx - r * 0.05f, cy + r * 0.58f);
        c.drawPath(tail, p);
    }

    private void drawHeart(Canvas c, float cx, float cy, float r, Paint p) {
        Path path = new Path();
        path.moveTo(cx, cy + r * 0.75f);
        path.cubicTo(cx - r * 1.2f, cy + r * 0.05f, cx - r * 0.7f, cy - r * 0.95f, cx, cy - r * 0.3f);
        path.cubicTo(cx + r * 0.7f, cy - r * 0.95f, cx + r * 1.2f, cy + r * 0.05f, cx, cy + r * 0.75f);
        c.drawPath(path, p);
    }

    private void drawStar(Canvas c, float cx, float cy, float r, Paint p) {
        Path path = new Path();
        for (int i = 0; i < 10; i++) {
            double angle = Math.toRadians(-90 + i * 36);
            float rad = (i % 2 == 0) ? r : r * 0.44f;
            float x = cx + (float) (Math.cos(angle) * rad);
            float y = cy + (float) (Math.sin(angle) * rad);
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.close();
        c.drawPath(path, p);
    }

    private void drawSparkle(Canvas c, float cx, float cy, float r, Paint p) {
        Path path = new Path();
        path.moveTo(cx, cy - r);
        path.quadTo(cx, cy, cx + r, cy);
        path.quadTo(cx, cy, cx, cy + r);
        path.quadTo(cx, cy, cx - r, cy);
        path.quadTo(cx, cy, cx, cy - r);
        c.drawPath(path, p);
    }

    private void drawSmiley(Canvas c, float cx, float cy, float r, Paint p, Paint fill) {
        c.drawCircle(cx, cy, r, p);
        c.drawCircle(cx - r * 0.32f, cy - r * 0.20f, r * 0.10f, fill);
        c.drawCircle(cx + r * 0.32f, cy - r * 0.20f, r * 0.10f, fill);
        RectF smile = new RectF(cx - r * 0.48f, cy - r * 0.25f, cx + r * 0.48f, cy + r * 0.52f);
        c.drawArc(smile, 20f, 140f, false, p);
    }

    private void drawCloud(Canvas c, float cx, float cy, float r, Paint p) {
        Path path = new Path();
        path.moveTo(cx - r * 0.7f, cy + r * 0.35f);
        path.lineTo(cx + r * 0.75f, cy + r * 0.35f);
        path.arcTo(new RectF(cx + r * 0.25f, cy - r * 0.25f, cx + r * 1.0f, cy + r * 0.35f), 90, -180, false);
        path.arcTo(new RectF(cx - r * 0.45f, cy - r * 0.65f, cx + r * 0.45f, cy + r * 0.15f), 0, -180, false);
        path.arcTo(new RectF(cx - r * 1.0f, cy - r * 0.25f, cx - r * 0.25f, cy + r * 0.35f), 270, -180, false);
        path.close();
        c.drawPath(path, p);
    }

    private void drawCrescent(Canvas c, float cx, float cy, float r, Paint p) {
        Path path = new Path();
        RectF outer = new RectF(cx - r, cy - r, cx + r, cy + r);
        path.addArc(outer, -45f, 250f);
        path.quadTo(cx - r * 0.1f, cy, cx + r * 0.7f, cy - r * 0.7f);
        c.drawPath(path, p);
    }

    private void drawMusicNote(Canvas c, float cx, float cy, float r, Paint p) {
        c.drawCircle(cx - r * 0.35f, cy + r * 0.45f, r * 0.24f, p);
        c.drawLine(cx - r * 0.11f, cy + r * 0.45f, cx - r * 0.11f, cy - r * 0.55f, p);
        c.drawLine(cx - r * 0.11f, cy - r * 0.55f, cx + r * 0.45f, cy - r * 0.35f, p);
    }

    private void drawPhone(Canvas c, float cx, float cy, float r, Paint p) {
        RectF body = new RectF(cx - r * 0.46f, cy - r * 0.80f, cx + r * 0.46f, cy + r * 0.80f);
        c.drawRoundRect(body, r * 0.22f, r * 0.22f, p);
        c.drawLine(cx - r * 0.18f, cy + r * 0.55f, cx + r * 0.18f, cy + r * 0.55f, p);
    }

    private void drawCamera(Canvas c, float cx, float cy, float r, Paint p) {
        RectF body = new RectF(cx - r * 0.78f, cy - r * 0.48f, cx + r * 0.78f, cy + r * 0.55f);
        c.drawRoundRect(body, r * 0.2f, r * 0.2f, p);
        c.drawCircle(cx, cy + r * 0.04f, r * 0.26f, p);
        c.drawLine(cx - r * 0.28f, cy - r * 0.48f, cx - r * 0.16f, cy - r * 0.68f, p);
        c.drawLine(cx - r * 0.16f, cy - r * 0.68f, cx + r * 0.16f, cy - r * 0.68f, p);
        c.drawLine(cx + r * 0.16f, cy - r * 0.68f, cx + r * 0.28f, cy - r * 0.48f, p);
    }

    private void drawGift(Canvas c, float cx, float cy, float r, Paint p) {
        RectF box = new RectF(cx - r * 0.65f, cy - r * 0.35f, cx + r * 0.65f, cy + r * 0.65f);
        c.drawRoundRect(box, r * 0.12f, r * 0.12f, p);
        c.drawLine(cx, cy - r * 0.35f, cx, cy + r * 0.65f, p);
        c.drawLine(cx - r * 0.65f, cy + r * 0.05f, cx + r * 0.65f, cy + r * 0.05f, p);
        c.drawCircle(cx - r * 0.2f, cy - r * 0.52f, r * 0.16f, p);
        c.drawCircle(cx + r * 0.2f, cy - r * 0.52f, r * 0.16f, p);
    }

    private void drawLeaf(Canvas c, float cx, float cy, float r, float angle, Paint p) {
        c.save();
        c.rotate(angle, cx, cy);
        Path leaf = new Path();
        leaf.moveTo(cx, cy - r);
        leaf.quadTo(cx + r * 0.75f, cy, cx, cy + r);
        leaf.quadTo(cx - r * 0.75f, cy, cx, cy - r);
        c.drawPath(leaf, p);
        c.drawLine(cx, cy - r * 0.75f, cx, cy + r * 0.85f, p);
        c.restore();
    }

    private void drawFlower(Canvas c, float cx, float cy, float r, Paint p) {
        c.drawCircle(cx, cy, r * 0.22f, p);
        for (int i = 0; i < 5; i++) {
            double a = Math.toRadians(i * 72);
            float px = cx + (float) (Math.cos(a) * r * 0.55f);
            float py = cy + (float) (Math.sin(a) * r * 0.55f);
            c.drawCircle(px, py, r * 0.24f, p);
        }
    }

    private void drawDrop(Canvas c, float cx, float cy, float r, Paint p) {
        Path path = new Path();
        path.moveTo(cx, cy - r);
        path.cubicTo(cx + r * 0.85f, cy + r * 0.1f, cx + r * 0.65f, cy + r, cx, cy + r);
        path.cubicTo(cx - r * 0.65f, cy + r, cx - r * 0.85f, cy + r * 0.1f, cx, cy - r);
        c.drawPath(path, p);
    }

    private void drawSun(Canvas c, float cx, float cy, float r, Paint p) {
        c.drawCircle(cx, cy, r * 0.45f, p);
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45);
            c.drawLine(
                    cx + (float) (Math.cos(a) * r * 0.68f),
                    cy + (float) (Math.sin(a) * r * 0.68f),
                    cx + (float) (Math.cos(a) * r * 0.95f),
                    cy + (float) (Math.sin(a) * r * 0.95f),
                    p
            );
        }
    }

    private void drawTriangle(Canvas c, float cx, float cy, float r, Paint p) {
        Path path = new Path();
        path.moveTo(cx, cy - r * 0.85f);
        path.lineTo(cx + r * 0.8f, cy + r * 0.65f);
        path.lineTo(cx - r * 0.8f, cy + r * 0.65f);
        path.close();
        c.drawPath(path, p);
    }

    private void drawDiamond(Canvas c, float cx, float cy, float r, Paint p) {
        Path path = new Path();
        path.moveTo(cx, cy - r);
        path.lineTo(cx + r * 0.72f, cy);
        path.lineTo(cx, cy + r);
        path.lineTo(cx - r * 0.72f, cy);
        path.close();
        c.drawPath(path, p);
    }

    private void drawWave(Canvas c, float cx, float cy, float r, Paint p) {
        Path path = new Path();
        path.moveTo(cx - r, cy);
        path.quadTo(cx - r * 0.5f, cy - r * 0.5f, cx, cy);
        path.quadTo(cx + r * 0.5f, cy + r * 0.5f, cx + r, cy);
        c.drawPath(path, p);
    }

    private void drawPlanet(Canvas c, float cx, float cy, float r, Paint p) {
        c.drawCircle(cx, cy, r * 0.62f, p);
        c.save();
        c.rotate(-22f, cx, cy);
        RectF ring = new RectF(cx - r * 1.15f, cy - r * 0.24f, cx + r * 1.15f, cy + r * 0.24f);
        c.drawOval(ring, p);
        c.restore();
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        bgPaint.setAlpha(alpha);
        tilePaint.setAlpha(alpha);
        canvas.drawRect(bounds, bgPaint);
        canvas.drawRect(bounds, tilePaint);
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = alpha;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        bgPaint.setColorFilter(colorFilter);
        tilePaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
