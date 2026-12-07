package com.endurancerc.realdriver.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.animation.LinearInterpolator;
import androidx.appcompat.widget.AppCompatTextView;

/**
 * A TextView that renders with a pulsing neon glow (like statglow / chromaslide)
 * and an occasional flicker (like the flicker keyframe).
 */
public class GlowTextView extends AppCompatTextView {

    // Glow color — mirrors the XML textColor
    private int glowColor = 0xFF00E5FF;
    // Main text color — read from XML attribute, not hardcoded
    private int textColor  = 0xFFDDEEF5;
    private float glowRadius = 18f;

    // Chromatic aberration offsets (like chromaslide)
    private float chromaOffset = 0f;

    // Flicker alpha (0–1)
    private float flickerAlpha = 1f;

    private ValueAnimator glowAnim;
    private ValueAnimator chromaAnim;
    private ValueAnimator flickerAnim;

    public GlowTextView(Context ctx) { super(ctx); init(); }
    public GlowTextView(Context ctx, AttributeSet a) { super(ctx, a); init(); }
    public GlowTextView(Context ctx, AttributeSet a, int d) { super(ctx, a, d); init(); }

    private void init() {
        setLayerType(LAYER_TYPE_SOFTWARE, null); // required for setShadowLayer

        // Pulse glow radius 8 ↔ 24
        glowAnim = ValueAnimator.ofFloat(8f, 24f);
        glowAnim.setDuration(2500);
        glowAnim.setRepeatMode(ValueAnimator.REVERSE);
        glowAnim.setRepeatCount(ValueAnimator.INFINITE);
        glowAnim.setInterpolator(new LinearInterpolator());
        glowAnim.addUpdateListener(a -> {
            glowRadius = (float) a.getAnimatedValue();
            invalidate();
        });

        // Chroma offset 2 ↔ 4px
        chromaAnim = ValueAnimator.ofFloat(2f, 4f);
        chromaAnim.setDuration(4000);
        chromaAnim.setRepeatMode(ValueAnimator.REVERSE);
        chromaAnim.setRepeatCount(ValueAnimator.INFINITE);
        chromaAnim.addUpdateListener(a -> {
            chromaOffset = (float) a.getAnimatedValue();
            invalidate();
        });

        // Occasional flicker
        flickerAnim = ValueAnimator.ofFloat(1f, 1f, 1f, 0.15f, 1f, 1f, 0.6f, 1f);
        flickerAnim.setDuration(6000);
        flickerAnim.setRepeatCount(ValueAnimator.INFINITE);
        flickerAnim.addUpdateListener(a -> {
            flickerAlpha = (float) a.getAnimatedValue();
            setAlpha(flickerAlpha);
        });
    }

    public void setGlowColor(int color) {
        this.glowColor = color;
        invalidate();
    }

    public void startAnimations() {
        glowAnim.start();
        chromaAnim.start();
        flickerAnim.start();
    }

    public void stopAnimations() {
        glowAnim.cancel();
        chromaAnim.cancel();
        flickerAnim.cancel();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // Capture whatever color was set in XML — use it as both text and glow color
        textColor = getCurrentTextColor();
        glowColor = textColor;
        startAnimations();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopAnimations();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Paint p = getPaint();

        // ── Layer 1: pink shadow shifted right (chroma red channel)
        p.setShadowLayer(glowRadius * 0.6f, chromaOffset, 0, 0xAAFF3D6B);
        setTextColor(0xAAFF3D6B);
        canvas.save();
        canvas.translate(chromaOffset, 0);
        super.onDraw(canvas);
        canvas.restore();

        // ── Layer 2: cyan shadow shifted left (chroma cyan channel)
        p.setShadowLayer(glowRadius * 0.6f, -chromaOffset, 0, 0xAA00E5FF);
        setTextColor(0xAA00E5FF);
        canvas.save();
        canvas.translate(-chromaOffset, 0);
        super.onDraw(canvas);
        canvas.restore();

        // ── Layer 3: main text on top with full glow
        p.setShadowLayer(glowRadius, 0, 0, glowColor);
        setTextColor(textColor);
        super.onDraw(canvas);
    }
}
