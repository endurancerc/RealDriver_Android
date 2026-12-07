package com.endurancerc.realdriver.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

/**
 * A panel (FrameLayout) that draws:
 *  - Animated cyan→pink→cyan top border line (pulseline)
 *  - Corner bracket decorations (like cart-item ::before/::after)
 *  - Dark semi-transparent background
 */
public class CyberCardView extends FrameLayout {

    private final Paint bgPaint   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topPaint  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cornerCyan = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cornerPink = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float pulseAlpha = 0.9f;
    private ValueAnimator pulseAnim;

    public CyberCardView(Context ctx) { super(ctx); init(); }
    public CyberCardView(Context ctx, AttributeSet a) { super(ctx, a); init(); }
    public CyberCardView(Context ctx, AttributeSet a, int d) { super(ctx, a, d); init(); }

    private void init() {
        setWillNotDraw(false);

        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(0xCC080F14); // ~80% dark bg

        topPaint.setStyle(Paint.Style.STROKE);
        topPaint.setStrokeWidth(dpToPx(2));

        cornerCyan.setStyle(Paint.Style.STROKE);
        cornerCyan.setStrokeWidth(dpToPx(1.5f));
        cornerCyan.setColor(0xFF00E5FF);

        cornerPink.setStyle(Paint.Style.STROKE);
        cornerPink.setStrokeWidth(dpToPx(1.5f));
        cornerPink.setColor(0xFFFF3D6B);

        // Pulse the top border alpha 0.9 ↔ 0.2
        pulseAnim = ValueAnimator.ofFloat(0.9f, 0.2f);
        pulseAnim.setDuration(2000);
        pulseAnim.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnim.setInterpolator(new LinearInterpolator());
        pulseAnim.addUpdateListener(a -> {
            pulseAlpha = (float) a.getAnimatedValue();
            invalidate();
        });
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        pulseAnim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        pulseAnim.cancel();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        // Rebuild gradient shader whenever size changes
        topPaint.setShader(new LinearGradient(
                0, 0, w, 0,
                new int[]{0x00000000, 0xFF00E5FF, 0xFFFF3D6B, 0xFF00E5FF, 0x00000000},
                new float[]{0f, 0.25f, 0.5f, 0.75f, 1f},
                Shader.TileMode.CLAMP
        ));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        float bracket = dpToPx(10);
        float stroke  = dpToPx(1.5f);

        // Background
        canvas.drawRect(0, 0, w, h, bgPaint);

        // Animated top border
        topPaint.setAlpha((int)(pulseAlpha * 255));
        canvas.drawLine(0, stroke / 2f, w, stroke / 2f, topPaint);

        // Top-left cyan bracket
        canvas.drawLine(0, 0, bracket, 0, cornerCyan);         // horizontal
        canvas.drawLine(0, 0, 0, bracket, cornerCyan);         // vertical

        // Top-right cyan bracket
        canvas.drawLine(w - bracket, 0, w, 0, cornerCyan);
        canvas.drawLine(w, 0, w, bracket, cornerCyan);

        // Bottom-left pink bracket
        canvas.drawLine(0, h - bracket, 0, h, cornerPink);
        canvas.drawLine(0, h, bracket, h, cornerPink);

        // Bottom-right pink bracket
        canvas.drawLine(w - bracket, h, w, h, cornerPink);
        canvas.drawLine(w, h - bracket, w, h, cornerPink);

        super.onDraw(canvas);
    }

    private float dpToPx(float dp) {
        return dp * getResources().getDisplayMetrics().density;
    }
}
