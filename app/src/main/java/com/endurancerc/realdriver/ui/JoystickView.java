package com.endurancerc.realdriver.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;

/**
 * Joystick rendered on a SurfaceView with:
 *  - Solid base circle  (#303F9F)
 *  - Stick shading trail behind the hat
 *  - Gradient-shaded hat that brightens to white at centre (#5E5E92 → white)
 *
 *  Callback values:
 *  - X axis (left/right) → CH1  (0–255, centre = 128)
 *  - Y axis (up/down)    → CH2  (0–255, centre = 128)
 */
public class JoystickView extends SurfaceView
        implements SurfaceHolder.Callback, View.OnTouchListener {

    public interface JoystickListener {
        void onJoystickMoved(int ch1, int ch2);
    }

    private JoystickListener joystickListener;

    private float centerX, centerY;
    private float baseRadius, hatRadius;

    private final int ratio = 5;

    public JoystickView(Context context) {
        super(context);
        setup();
    }

    public JoystickView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setup();
    }

    public JoystickView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        setup();
    }

    private void setup() {
        getHolder().addCallback(this);
        setOnTouchListener(this);
        setBackgroundColor(Color.TRANSPARENT);
        setZOrderOnTop(true);
        getHolder().setFormat(PixelFormat.TRANSPARENT);
    }

    private void setupDimensions() {
        centerX = getWidth()  / 2f;
        centerY = getHeight() / 2f;
        baseRadius = Math.min(getWidth() * 0.93f, getHeight() * 0.93f) / 3f;
        hatRadius  = Math.min(getWidth() * 0.93f, getHeight() * 0.93f) / 5f;
    }

    private void drawJoystick(float newX, float newY) {
        if (!getHolder().getSurface().isValid()) return;

        Canvas canvas = getHolder().lockCanvas();
        canvas.drawColor(0, PorterDuff.Mode.CLEAR);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // ── Outer ring  rgba(0,255,231,0.15), lineWidth 5
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5f);
        p.setARGB(38, 0, 255, 231);
        canvas.drawCircle(centerX, centerY, baseRadius, p);

        // ── Centre cross  rgba(0,255,231,0.10), lineWidth 5 — clipped to base circle
        p.setStrokeWidth(5f);
        p.setARGB(26, 0, 255, 231);
        canvas.drawLine(centerX, centerY - baseRadius, centerX, centerY + baseRadius, p);
        canvas.drawLine(centerX - baseRadius, centerY, centerX + baseRadius, centerY, p);

        // ── Knob: radial gradient rgba(0,255,231,0.9) → rgba(0,255,231,0.1)
        //    Approximated with concentric filled circles from edge inward,
        //    alpha interpolated from 26 (0.10*255) at edge to 230 (0.90*255) at centre.
        p.setStyle(Paint.Style.FILL);
        int steps = (int) hatRadius;
        for (int i = 0; i <= steps; i++) {
            float t     = (steps == 0) ? 1f : (float) i / steps; // 0=edge → 1=centre
            int   alpha = Math.round(26f + t * (230f - 26f));     // 26→230
            p.setARGB(alpha, 0, 255, 231);
            canvas.drawCircle(newX, newY, hatRadius * (1f - (float) i / (steps + 1)), p);
        }

        // ── Knob stroke  rgba(0,255,231,0.6), lineWidth 1.5
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setARGB(153, 0, 255, 231);  // 0.60 * 255 ≈ 153
        canvas.drawCircle(newX, newY, hatRadius, p);

        getHolder().unlockCanvasAndPost(canvas);
    }

    // ── SurfaceHolder.Callback ───────────────────────────────────────────────

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        setupDimensions();
        drawJoystick(centerX, centerY);
    }

    @Override public void surfaceChanged(SurfaceHolder h, int fmt, int w, int ht) {}
    @Override public void surfaceDestroyed(SurfaceHolder holder) {}

    // ── Touch ────────────────────────────────────────────────────────────────

    @Override
    public boolean onTouch(View v, MotionEvent e) {
        if (!v.equals(this)) return false;

        if (e.getAction() == MotionEvent.ACTION_UP) {
            drawJoystick(centerX, centerY);
            notifyListener(0f, 0f);
            return true;
        }

        float dx   = e.getX() - centerX;
        float dy   = e.getY() - centerY;
        float dist = (float) Math.sqrt(dx * dx + dy * dy);

        float drawX, drawY, normX, normY;
        if (dist < baseRadius) {
            drawX = e.getX();
            drawY = e.getY();
            normX = dx / baseRadius;
            normY = dy / baseRadius;
        } else {
            float r = baseRadius / dist;
            drawX = centerX + dx * r;
            drawY = centerY + dy * r;
            normX = dx * r / baseRadius;
            normY = dy * r / baseRadius;
        }

        drawJoystick(drawX, drawY);
        notifyListener(normX, normY);
        return true;
    }

    private void notifyListener(float xPct, float yPct) {
        if (joystickListener == null) return;
        int ch1 = clamp(Math.round(128f + xPct * 127f));
        int ch2 = clamp(Math.round(128f + yPct * 127f));
        joystickListener.onJoystickMoved(ch1, ch2);
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    public void setJoystickListener(JoystickListener l) {
        this.joystickListener = l;
    }
}
