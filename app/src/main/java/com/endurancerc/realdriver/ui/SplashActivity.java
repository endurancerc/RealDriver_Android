package com.endurancerc.realdriver.ui;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.LinearInterpolator;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.splashscreen.SplashScreen;
import com.endurancerc.realdriver.R;

public class SplashActivity extends AppCompatActivity {

    private static final int SPLASH_DURATION_MS = 1800;
    private ValueAnimator headerPulse;
    private ValueAnimator labelBlink;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Must be called before super.onCreate so the compat library can intercept
        // the theme swap and keep the OS splash on-screen until our first frame is ready.
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawable(new CyberGridDrawable());
        setContentView(R.layout.activity_splash);
        hideSystemUI();
        pulseHeader();
        blinkLabel();

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        }, SPLASH_DURATION_MS);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (headerPulse != null) headerPulse.cancel();
        if (labelBlink  != null) labelBlink.cancel();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
    }

    private void hideSystemUI() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            //noinspection deprecation
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
    }

    private void pulseHeader() {
        View bar = findViewById(R.id.headerBar);
        if (bar == null) return;
        headerPulse = ValueAnimator.ofFloat(0.4f, 1f, 0.4f);
        headerPulse.setDuration(2000);
        headerPulse.setRepeatCount(ValueAnimator.INFINITE);
        headerPulse.setInterpolator(new LinearInterpolator());
        headerPulse.addUpdateListener(a -> bar.setAlpha((float) a.getAnimatedValue()));
        headerPulse.start();
    }

    /** Replicates the CSS `isr-blink` step-end animation: label flips on/off every 500 ms. */
    private void blinkLabel() {
        TextView label = findViewById(R.id.loadingLabel);
        if (label == null) return;
        labelBlink = ValueAnimator.ofInt(0, 1);
        labelBlink.setDuration(1000);
        labelBlink.setRepeatCount(ValueAnimator.INFINITE);
        labelBlink.addUpdateListener(a -> {
            float frac = a.getAnimatedFraction();
            label.setAlpha(frac < 0.5f ? 1f : 0f); // step-end: visible first half, hidden second
        });
        labelBlink.start();
    }
}
