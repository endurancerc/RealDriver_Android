package com.endurancerc.realdriver.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/**
 * Draws decoded JPEG frames from {@link com.endurancerc.realdriver.directwifi.UdpVideoClient},
 * with the same rotate / mirror / invert controls the old MJPEG WebView had — minus the
 * browser in the path.
 *
 * <p>Aspect-fit, rotation and flipping are all folded into one {@link Matrix} in
 * {@link #onDraw}, which avoids the layout gymnastics a rotated ImageView needs (at
 * 90/270 the bitmap's width maps onto the view's height, so the fit has to be computed
 * against swapped extents).
 *
 * <p>Transform order matches the CSS it replaces — {@code rotate(r) scale(fh,fv)} —
 * i.e. mirror first, then rotate.
 */
public class JpegVideoView extends View {

    private final Paint  paint  = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();

    /** Written by the receiver thread, read on the UI thread during draw. */
    private volatile Bitmap frame;
    private int     rotation = 0;
    private boolean flipH    = false;
    private boolean flipV    = false;

    public JpegVideoView(Context c)                                { super(c); }
    public JpegVideoView(Context c, AttributeSet a)                { super(c, a); }
    public JpegVideoView(Context c, AttributeSet a, int defStyle)  { super(c, a, defStyle); }

    /** Swap in a newly decoded frame. Safe to call from any thread. */
    public void setFrame(Bitmap bmp) {
        frame = bmp;
        postInvalidateOnAnimation();
    }

    public void setOrientation(int rotationDeg, boolean mirrorH, boolean mirrorV) {
        rotation = ((rotationDeg % 360) + 360) % 360;
        flipH = mirrorH;
        flipV = mirrorV;
        postInvalidateOnAnimation();
    }

    /** Drop the current frame so the view goes black on disconnect. */
    public void clear() {
        frame = null;
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Bitmap b = frame;                  // local copy: the receiver may swap it mid-draw
        if (b == null || b.isRecycled()) return;

        int vw = getWidth(),  vh = getHeight();
        int bw = b.getWidth(), bh = b.getHeight();
        if (vw == 0 || vh == 0 || bw == 0 || bh == 0) return;

        boolean swap = (rotation == 90 || rotation == 270);
        float fitW = swap ? bh : bw;
        float fitH = swap ? bw : bh;
        float scale = Math.min(vw / fitW, vh / fitH);

        matrix.reset();
        matrix.postTranslate(-bw / 2f, -bh / 2f);                             // origin to centre
        matrix.postScale(flipH ? -scale : scale, flipV ? -scale : scale);     // fit + mirror
        matrix.postRotate(rotation);
        matrix.postTranslate(vw / 2f, vh / 2f);                               // centre in view
        canvas.drawBitmap(b, matrix, paint);
    }
}
