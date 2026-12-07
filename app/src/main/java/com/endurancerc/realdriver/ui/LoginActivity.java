package com.endurancerc.realdriver.ui;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.autofill.AutofillManager;
import androidx.appcompat.app.AppCompatActivity;
import com.endurancerc.realdriver.databinding.ActivityLoginBinding;
import com.endurancerc.realdriver.repository.MainRepository;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.permissionx.guolindev.PermissionX;

public class LoginActivity extends AppCompatActivity {

    private ActivityLoginBinding views;
    private MainRepository mainRepository;
    private FirebaseAuth mAuth;
    private ValueAnimator headerPulse;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // If the app is already running (CallActivity is active) and this launch was
        // triggered by a USB device attachment, forward the device to the USB service
        // and dismiss — the service will connect silently in the background.
        // Without this, the UsbDevice from the intent would be discarded and the
        // service would never know the controller was plugged in.
        if (CallActivity.isRunning &&
                android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED
                        .equals(getIntent().getAction())) {
            android.hardware.usb.UsbDevice device =
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
                    ? getIntent().getParcelableExtra(
                            android.hardware.usb.UsbManager.EXTRA_DEVICE,
                            android.hardware.usb.UsbDevice.class)
                    : (android.hardware.usb.UsbDevice) getIntent().getParcelableExtra(
                            android.hardware.usb.UsbManager.EXTRA_DEVICE);
            if (device != null) {
                org.greenrobot.eventbus.EventBus.getDefault().post(
                        new com.endurancerc.realdriver.core.events.DeviceDirectConnectEvent(device));
            }
            finish();
            return;
        }

        getWindow().setBackgroundDrawable(new CyberGridDrawable());
        views = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(views.getRoot());
        hideSystemBars();
        startEntranceAnimations();
        mAuth = FirebaseAuth.getInstance();
        mainRepository = MainRepository.getInstance();

        // If already signed in, still run loginWithAuth so WebRTCClient is initialized
        FirebaseUser current = mAuth.getCurrentUser();
        if (current != null) {
            String callsign = callsignFromEmail(current.getEmail());
            mainRepository.loginWithAuth(current, callsign, getApplicationContext(), () -> {
                // startKeepalive must be called here too, not just on fresh login —
                // without it the .info/connected reconnect handler and keepalive timer
                // are never registered, so presence is lost after any network drop.
                mainRepository.startKeepalive(current.getEmail(), callsign);
                launchCallActivity(current);
            });
            return;
        }

        // Password field done action triggers login
        views.passwordInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                doLogin();
                return true;
            }
            return false;
        });

        views.enterBtn.setOnClickListener(v -> doLogin());
        views.registerBtn.setOnClickListener(v -> doRegister());

        // Pre-populate email if coming back from logout
        String prefillEmail = getIntent().getStringExtra("prefill_email");
        if (prefillEmail != null && !prefillEmail.isEmpty()) {
            views.emailInput.setText(prefillEmail);
            // Move focus to password field so user just needs to enter password
            views.passwordInput.requestFocus();
        }
    }

    private void doLogin() {
        String email = views.emailInput.getText().toString().trim();
        String pass  = views.passwordInput.getText().toString();
        if (email.isEmpty() || pass.isEmpty()) {
            showError("Enter email and password.");
            return;
        }
        setButtonsEnabled(false);
        hideError();

        mAuth.signInWithEmailAndPassword(email, pass)
            .addOnSuccessListener(authResult -> requestPermissionsAndEnter(authResult.getUser()))
            .addOnFailureListener(e -> {
                setButtonsEnabled(true);
                showError(e.getMessage());
            });
    }

    private void doRegister() {
        String email = views.emailInput.getText().toString().trim();
        String pass  = views.passwordInput.getText().toString();
        if (email.isEmpty() || pass.isEmpty()) {
            showError("Enter email and password.");
            return;
        }
        if (pass.length() < 6) {
            showError("Password must be at least 6 characters.");
            return;
        }
        setButtonsEnabled(false);
        hideError();

        mAuth.createUserWithEmailAndPassword(email, pass)
            .addOnSuccessListener(authResult -> requestPermissionsAndEnter(authResult.getUser()))
            .addOnFailureListener(e -> {
                setButtonsEnabled(true);
                showError(e.getMessage());
            });
    }

    private void requestPermissionsAndEnter(FirebaseUser user) {
        PermissionX.init(this)
            .permissions(android.Manifest.permission.CAMERA,
                         android.Manifest.permission.RECORD_AUDIO)
            .request((allGranted, grantedList, deniedList) -> {
                String callsign = callsignFromEmail(user.getEmail());
                mainRepository.loginWithAuth(user, callsign, getApplicationContext(), () -> {
                    mainRepository.startKeepalive(user.getEmail(), callsign);
                    launchCallActivity(user);
                });
            });
    }

    private void launchCallActivity(FirebaseUser user) {
        // Tell Android autofill the login succeeded so it offers to save credentials
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            AutofillManager afm = getSystemService(AutofillManager.class);
            if (afm != null) afm.commit();
        }
        String callsign = callsignFromEmail(user.getEmail());
        Intent intent = new Intent(LoginActivity.this, CallActivity.class);
        intent.putExtra("login_user", callsign);
        intent.putExtra("login_email", user.getEmail());
        startActivity(intent);
        finish();
    }

    /** Derive callsign from email prefix — lowercase, strip non-alphanumeric */
    public static String callsignFromEmail(String email) {
        if (email == null) return "pilot";
        String prefix = email.contains("@") ? email.split("@")[0] : email;
        return prefix.toLowerCase().replaceAll("[^a-z0-9_\\-]", "");
    }

    private void showError(String msg) {
        views.authError.setText("⚠ " + msg);
        views.authError.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        views.authError.setVisibility(View.GONE);
    }

    private void setButtonsEnabled(boolean enabled) {
        views.enterBtn.setEnabled(enabled);
        views.registerBtn.setEnabled(enabled);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (headerPulse != null) headerPulse.cancel();
    }

    private void startEntranceAnimations() {
        View bar = views.getRoot().findViewById(
                getResources().getIdentifier("headerBar", "id", getPackageName()));
        if (bar != null) {
            headerPulse = ValueAnimator.ofFloat(0.9f, 0.2f);
            headerPulse.setDuration(2000);
            headerPulse.setRepeatMode(ValueAnimator.REVERSE);
            headerPulse.setRepeatCount(ValueAnimator.INFINITE);
            headerPulse.setInterpolator(new LinearInterpolator());
            headerPulse.addUpdateListener(a -> bar.setAlpha((float) a.getAnimatedValue()));
            headerPulse.start();
        }
        View card = views.getRoot().findViewById(
                getResources().getIdentifier("cyberCard", "id", getPackageName()));
        if (card != null) {
            card.setAlpha(0f); card.setTranslationY(32f);
            card.animate().alpha(1f).translationY(0f)
                    .setDuration(600).setStartDelay(200)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
        View logo = views.getRoot().findViewById(
                getResources().getIdentifier("logoLayout", "id", getPackageName()));
        if (logo != null) {
            logo.setAlpha(0f); logo.setTranslationY(20f);
            logo.animate().alpha(1f).translationY(0f)
                    .setDuration(500).setStartDelay(100)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }
}
