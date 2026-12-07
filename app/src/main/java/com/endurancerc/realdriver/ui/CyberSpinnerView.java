package com.endurancerc.realdriver.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * Two concentric counter-rotating arcs that replicate the import-spinner from
 * realsequencer.html:
 *   • Outer ring (72dp): cyan bright half + faint trailing half, 1 s/rev CW
 *   • Inner ring (48dp): red  bright half + faint trailing half, 0.65 s/rev CCW
 * Both rings have a matching glow (software shadow layer).
 */
public class CyberSpinnerView extends View {

    // Outer ring colours
    private static final int OUTER_BRIGHT = 0xFF00E5FF;
    private static final int OUTER_DIM    = 0x2200E5FF;

    // Inner ring colours  (matches #ff4444 from the HTML)
    private static final int INNER_BRIGHT = 0xFFFF4444;
    private static final int INNER_DIM    = 0x22FF4444;

    // Rotation speeds in degrees-per-millisecond
    private static final float OUTER_DEG_PER_MS =  360f / 1000f;   // 1 s/rev CW
    private static final float INNER_DEG_PER_MS = -360f /  650f;   // 0.65 s/rev CCW

    private Paint outerBright, outerDim, innerBright, innerDim;
    private RectF  outerRect, innerRect;

    private float outerAngle = 0f;
    private float innerAngle = 0f;
    private long  lastFrameMs = -1;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            if (lastFrameMs < 0) lastFrameMs = now;
            float dt = now - lastFrameMs;
            lastFrameMs = now;
            outerAngle = (outerAngle + OUTER_DEG_PER_MS * dt) % 360f;
            innerAngle = (innerAngle + INNER_DEG_PER_MS * dt) % 360f;
            invalidate();
            postDelayed(this, 16); // ~60 fps
        }
    };

    public CyberSpinnerView(Context context) {
        super(context); init();
    }
    public CyberSpinnerView(Context context, AttributeSet attrs) {
        super(context, attrs); init();
    }
    public CyberSpinnerView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle); init();
    }

    private void init() {
        // Shadow layer requires software rendering
        setLayerType(LAYER_TYPE_SOFTWARE, null);

        float stroke = dp(3f);
        float glow   = dp(6f);

        outerBright = makePaint(OUTER_BRIGHT, stroke, glow);
        outerDim    = makePaint(OUTER_DIM,    stroke, 0);

        innerBright = makePaint(INNER_BRIGHT, stroke, glow);
        innerDim    = makePaint(INNER_DIM,    stroke, 0);
    }

    private Paint makePaint(int color, float strokeWidth, float glowRadius) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(strokeWidth);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        if (glowRadius > 0) p.setShadowLayer(glowRadius, 0, 0, color);
        return p;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float s  = dp(3f);          // stroke half-width padding
        float in = dp(12f);         // inner ring inset
        outerRect = new RectF(s,      s,      w - s,      h - s);
        innerRect = new RectF(s + in, s + in, w - s - in, h - s - in);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (outerRect == null) return;

        // Outer ring: bright arc from outerAngle, dim trailing arc opposite
        canvas.drawArc(outerRect, outerAngle,        180f, false, outerBright);
        canvas.drawArc(outerRect, outerAngle + 180f, 180f, false, outerDim);

        // Inner ring: bright arc from innerAngle, dim trailing arc opposite
        canvas.drawArc(innerRect, innerAngle,        180f, false, innerBright);
        canvas.drawArc(innerRect, innerAngle + 180f, 180f, false, innerDim);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        lastFrameMs = -1;
        post(ticker);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(ticker);
    }

    private float dp(float dp) {
        return dp * getResources().getDisplayMetrics().density;
    }
}
