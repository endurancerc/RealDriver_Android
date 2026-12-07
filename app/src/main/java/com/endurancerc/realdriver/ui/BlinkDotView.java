package com.endurancerc.realdriver.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * A small blinking cyan dot (like .cyber-status-dot).
 */
public class BlinkDotView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float alpha = 1f;
    private ValueAnimator blinkAnim;

    public BlinkDotView(Context ctx) { super(ctx); init(); }
    public BlinkDotView(Context ctx, AttributeSet a) { super(ctx, a); init(); }
    public BlinkDotView(Context ctx, AttributeSet a, int d) { super(ctx, a, d); init(); }

    private void init() {
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        paint.setColor(0xFF00E5FF);
        paint.setStyle(Paint.Style.FILL);
        paint.setShadowLayer(8f, 0, 0, 0xFF00E5FF);

        blinkAnim = ValueAnimator.ofFloat(1f, 1f, 0f, 0f);
        blinkAnim.setDuration(1400);
        blinkAnim.setRepeatCount(ValueAnimator.INFINITE);
        blinkAnim.setInterpolator(new LinearInterpolator());
        blinkAnim.addUpdateListener(a -> {
            alpha = (float) a.getAnimatedValue();
            invalidate();
        });
    }

    @Override
    protected void onAttachedToWindow() { super.onAttachedToWindow(); blinkAnim.start(); }
    @Override
    protected void onDetachedFromWindow() { super.onDetachedFromWindow(); blinkAnim.cancel(); }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(cx, cy);
        paint.setAlpha((int)(alpha * 255));
        canvas.drawCircle(cx, cy, r, paint);
    }
}
