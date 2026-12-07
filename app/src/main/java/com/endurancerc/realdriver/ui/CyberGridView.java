package com.endurancerc.realdriver.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/**
 * Full-screen background overlay that draws:
 *  - A cyan perspective grid (like the website's body::before)
 *  - CRT horizontal scanlines (body::after)
 */
public class CyberGridView extends View {

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scanPaint = new Paint();

    public CyberGridView(Context ctx) { super(ctx); init(); }
    public CyberGridView(Context ctx, AttributeSet a) { super(ctx, a); init(); }
    public CyberGridView(Context ctx, AttributeSet a, int d) { super(ctx, a, d); init(); }

    private void init() {
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f);
        gridPaint.setColor(0x1A00E5FF); // ~10% cyan

        scanPaint.setStyle(Paint.Style.FILL);
        scanPaint.setColor(0x14000000); // ~8% black scanlines
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        float step = dpToPx(28);

        // Vertical lines
        for (float x = 0; x < w; x += step) {
            canvas.drawLine(x, 0, x, h, gridPaint);
        }
        // Horizontal lines
        for (float y = 0; y < h; y += step) {
            canvas.drawLine(0, y, w, y, gridPaint);
        }

        // CRT scanlines — every 4px draw a 2px dark band
        for (float y = 0; y < h; y += 4) {
            canvas.drawRect(0, y + 2, w, y + 4, scanPaint);
        }
    }

    private float dpToPx(float dp) {
        return dp * getResources().getDisplayMetrics().density;
    }
}
