package com.zez.app.games.trianglechain;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Renders reference-accurate tilted arcade combo announcements (DUO, TRIO, TRIANGO)
 * with a radial glow burst, thick dark outline, and player-colored fill.
 * Non-interactive so it never intercepts board touches.
 */
public class TriangleChainComboView extends View {

    private static final float TILT_DEGREES = -28f;

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private String label = "";
    @ColorInt
    private int accentColor = TriangleChainBoardView.COLOR_P1_CYAN;
    private int lastW = -1;
    private int lastH = -1;
    private int lastGlowColor = 0;
    private Paint.FontMetrics cachedFontMetrics;

    public TriangleChainComboView(Context context) {
        super(context);
        init();
    }

    public TriangleChainComboView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TriangleChainComboView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        float d = getResources().getDisplayMetrics().density;
        Typeface boldTypeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);

        strokePaint.setTypeface(boldTypeface);
        strokePaint.setTextAlign(Paint.Align.CENTER);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setColor(Color.parseColor("#080C16"));
        strokePaint.setStrokeWidth(7.5f * d);
        strokePaint.setTextSize(34f * d);
        strokePaint.setLetterSpacing(0.05f);

        fillPaint.setTypeface(boldTypeface);
        fillPaint.setTextAlign(Paint.Align.CENTER);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(accentColor);
        fillPaint.setTextSize(34f * d);
        fillPaint.setLetterSpacing(0.05f);
        fillPaint.setShadowLayer(10f * d, 0f, 3f * d, Color.argb(180, 8, 12, 22));
        cachedFontMetrics = fillPaint.getFontMetrics();
    }

    public void configure(@NonNull String text, @ColorInt int color, boolean isTriango) {
        this.label = text;
        this.accentColor = color;
        float d = getResources().getDisplayMetrics().density;
        float textSizePx = (isTriango ? 36f : 34f) * d;
        strokePaint.setTextSize(textSizePx);
        strokePaint.setStrokeWidth((isTriango ? 8.5f : 7.5f) * d);
        fillPaint.setTextSize(textSizePx);
        fillPaint.setColor(color);
        cachedFontMetrics = fillPaint.getFontMetrics();
        lastGlowColor = 0;
        invalidate();
    }

    private void ensureGlowShader(int w, int h) {
        if (w <= 0 || h <= 0) return;
        if (w == lastW && h == lastH && accentColor == lastGlowColor) return;
        lastW = w;
        lastH = h;
        lastGlowColor = accentColor;
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float radius = Math.min(w, h) * 0.48f;
        int cCore = Color.argb(150, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor));
        int cMid = Color.argb(60, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor));
        int cEdge = Color.argb(0, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor));
        glowPaint.setShader(new RadialGradient(
                cx, cy, radius,
                new int[]{cCore, cMid, cEdge},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP
        ));
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (label == null || label.isEmpty()) return;

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        ensureGlowShader(w, h);
        float cx = w * 0.5f;
        float cy = h * 0.5f;

        canvas.drawCircle(cx, cy, Math.min(w, h) * 0.48f, glowPaint);

        canvas.save();
        canvas.rotate(TILT_DEGREES, cx, cy);
        if (cachedFontMetrics == null) cachedFontMetrics = fillPaint.getFontMetrics();
        float baseline = cy - (cachedFontMetrics.ascent + cachedFontMetrics.descent) * 0.5f;
        canvas.drawText(label, cx, baseline, strokePaint);
        canvas.drawText(label, cx, baseline, fillPaint);
        canvas.restore();
    }
}
