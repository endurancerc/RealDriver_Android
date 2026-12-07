package com.endurancerc.realdriver.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * A Drawable that fills with the dark bg colour and draws a cyan grid,
 * matching the CyberGridView / web page hatch pattern.
 * Used as the window background so it shows instantly on launch.
 */
public class CyberGridDrawable extends Drawable {

    private final Paint bgPaint   = new Paint();
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public CyberGridDrawable() {
        bgPaint.setColor(0xFF050709);   // --bg colour
        bgPaint.setStyle(Paint.Style.FILL);

        gridPaint.setColor(0x1200FFE7); // ~7% cyan, matching web rgba(0,255,231,0.07)
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        int w = getBounds().width();
        int h = getBounds().height();

        // Dark background
        canvas.drawRect(0, 0, w, h, bgPaint);

        // Grid — 48dp spacing converted from px (assume ~2.75 density for safe value;
        // getResources() not available in Drawable, so use 132px ≈ 48dp @ 2.75)
        // We use a fixed 130px fallback — close enough for all screen sizes
        float step = 130f;

        for (float x = 0; x <= w; x += step) {
            canvas.drawLine(x, 0, x, h, gridPaint);
        }
        for (float y = 0; y <= h; y += step) {
            canvas.drawLine(0, y, w, y, gridPaint);
        }
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(@Nullable ColorFilter cf) {}
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
