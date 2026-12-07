package com.endurancerc.realdriver.ui;

import android.animation.ValueAnimator;
import android.content.SharedPreferences;
import com.endurancerc.realdriver.core.events.CallEndedEvent;
import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.GridLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatButton;

import com.endurancerc.realdriver.databinding.ActivitySettingsBinding;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SettingsActivity extends AppCompatActivity {

    // ── Preference keys (also read by CallActivity) ──────────────
    public static final String PREF_JOYSTICK_X_CH       = "joystick_x_channel";
    public static final String PREF_JOYSTICK_Y_CH       = "joystick_y_channel";
    public static final String PREF_JOYSTICK_X_SENS     = "joystick_x_sens"; // percent
    public static final String PREF_JOYSTICK_Y_SENS     = "joystick_y_sens"; // percent
    public static final String PREF_DISABLED_CHS        = "disabled_channels";
    public static final String PREF_GPS_FIREBASE        = "gps_firebase_enabled";
    public static final String PREF_ACCEL_FIREBASE      = "accel_firebase_enabled";
    public static final String PREF_ACCEL_INTERVAL_MS   = "accel_interval_ms";
    public static final String PREF_DIRECT_IP           = "direct_wifi_ip";
    public static final String DEFAULT_DIRECT_IP        = "192.168.4.1";
    public static final String PREF_DIRECT_ROTATION     = "direct_wifi_rotation";
    public static final String PREF_DIRECT_FLIP         = "direct_wifi_flip";    // horizontal mirror
    public static final String PREF_DIRECT_INVERT       = "direct_wifi_invert";  // vertical flip
    public static final String PREF_INVERTED_CHS        = "inverted_channels"; // StringSet of ch indices
    // Per-channel endpoint prefs (µs). Defaults match the firmware (600/1500/2400).
    public static String epKeyMin(int ch) { return "ep_min_" + ch; }
    public static String epKeyMid(int ch) { return "ep_mid_" + ch; }
    public static String epKeyMax(int ch) { return "ep_max_" + ch; }
    public static boolean isChannelInverted(SharedPreferences p, int ch) {
        return p.getStringSet(PREF_INVERTED_CHS, new HashSet<>()).contains(String.valueOf(ch));
    }

    /** Returns the saved controller IP for Direct Wi-Fi, falling back to the default. */
    public static String getDirectIp(SharedPreferences prefs) {
        String ip = prefs.getString(PREF_DIRECT_IP, DEFAULT_DIRECT_IP);
        return (ip == null || ip.trim().isEmpty()) ? DEFAULT_DIRECT_IP : ip.trim();
    }

    // ── Accelerometer interval options ───────────────────────────
    static final int[]    ACCEL_INTERVALS_MS    = {100, 200, 500, 1000, 2000, 3000, 5000};
    static final String[] ACCEL_INTERVALS_LABEL = {"0.1 S","0.2 S","0.5 S","1.0 S","2.0 S","3.0 S","5.0 S"};

    private static final int CH_COUNT = 32;

    // Cyber palette
    private static final int COL_BG       = 0xFF050A0E;
    private static final int COL_ACCENT   = 0xFF00E5FF;
    private static final int COL_ENABLED  = 0xFF1A5060;  // dim cyan border
    private static final int COL_EN_TEXT  = 0xFF2A7080;  // dim cyan text
    private static final int COL_DISABLED = 0xFF7A1530;  // red border
    private static final int COL_DIS_TEXT = 0xFFFF3C5F;  // red text

    private ActivitySettingsBinding views;
    private ValueAnimator headerPulse;
    private SharedPreferences prefs;
    private final Set<Integer> disabledChannelSet = new HashSet<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawable(new CyberGridDrawable());
        views = ActivitySettingsBinding.inflate(getLayoutInflater());
        setContentView(views.getRoot());
        hideSystemBars();
        startEntranceAnimations();

        prefs = PreferenceManager.getDefaultSharedPreferences(this);

        // Load saved disabled channels
        Set<String> saved = prefs.getStringSet(PREF_DISABLED_CHS, new HashSet<>());
        for (String s : saved) {
            try { disabledChannelSet.add(Integer.parseInt(s)); } catch (Exception ignored) {}
        }

        setupJoystickSpinners();
        buildChannelGrid();
        setupTelemetrySettings();
        setupDirectWifi();
        setupChannelSetup();

        views.btnEnableAll.setOnClickListener(v -> setAllChannels(true));
        views.btnDisableAll.setOnClickListener(v -> setAllChannels(false));

        views.backToCallBtn.setOnClickListener(v -> finish());
    }

    // ── Direct Wi-Fi controller IP ───────────────────────────────

    private static final int[] DIRECT_ROTATIONS = {0, 90, 180, 270};

    private void setupDirectWifi() {
        views.directIpInput.setText(getDirectIp(prefs));
        views.directIpInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable e) {
                String v = e.toString().trim();
                prefs.edit().putString(PREF_DIRECT_IP, v.isEmpty() ? DEFAULT_DIRECT_IP : v).apply();
            }
        });

        // Video rotation dropdown
        List<String> rotLabels = new ArrayList<>();
        for (int d : DIRECT_ROTATIONS) rotLabels.add(d + "°");
        int savedRot = prefs.getInt(PREF_DIRECT_ROTATION, 0);
        int rotIndex = 0;
        for (int i = 0; i < DIRECT_ROTATIONS.length; i++) if (DIRECT_ROTATIONS[i] == savedRot) rotIndex = i;
        views.spinnerDirectRotation.setAdapter(makeSpinnerAdapter(rotLabels));
        views.spinnerDirectRotation.setSelection(rotIndex, false);
        views.spinnerDirectRotation.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                prefs.edit().putInt(PREF_DIRECT_ROTATION, DIRECT_ROTATIONS[pos]).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        // Flip (horizontal mirror) + invert (vertical flip) toggles
        setupFlipToggle(views.directFlipBtn, PREF_DIRECT_FLIP);
        setupFlipToggle(views.directInvertBtn, PREF_DIRECT_INVERT);
    }

    private void setupFlipToggle(android.widget.Button btn, String key) {
        updateOnOffBtn(btn, prefs.getBoolean(key, false));
        btn.setOnClickListener(v -> {
            boolean on = !prefs.getBoolean(key, false);
            prefs.edit().putBoolean(key, on).apply();
            updateOnOffBtn(btn, on);
        });
    }

    private void updateOnOffBtn(android.widget.Button btn, boolean on) {
        btn.setText(on ? "ON" : "OFF");
        btn.setTextColor(on ? COL_ACCENT : COL_EN_TEXT);
    }

    // ── Channel setup: endpoints (controller-side) + invert (app-side) ──

    private int epChannel = 0;

    private void setupChannelSetup() {
        List<String> chans = new ArrayList<>();
        for (int i = 0; i < CH_COUNT; i++) chans.add("CH " + (i + 1));
        views.spinnerEpChannel.setAdapter(makeSpinnerAdapter(chans));
        views.spinnerEpChannel.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                epChannel = pos; loadEpFields(pos);
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        loadEpFields(0);
        views.epInvertBtn.setOnClickListener(v -> {
            boolean inv = !isChannelInverted(prefs, epChannel);
            setChannelInverted(epChannel, inv);
            updateInvertBtn(inv);
        });
        views.epApplyBtn.setOnClickListener(v -> applyEndpoints());
    }

    private void loadEpFields(int ch) {
        views.epMinInput.setText(String.valueOf(prefs.getInt(epKeyMin(ch), 600)));
        views.epMidInput.setText(String.valueOf(prefs.getInt(epKeyMid(ch), 1500)));
        views.epMaxInput.setText(String.valueOf(prefs.getInt(epKeyMax(ch), 2400)));
        updateInvertBtn(isChannelInverted(prefs, ch));
    }

    private void updateInvertBtn(boolean inv) {
        views.epInvertBtn.setText(inv ? "ON" : "OFF");
        views.epInvertBtn.setTextColor(inv ? COL_DIS_TEXT : COL_EN_TEXT);
    }

    private void setChannelInverted(int ch, boolean inv) {
        Set<String> set = new HashSet<>(prefs.getStringSet(PREF_INVERTED_CHS, new HashSet<>()));
        if (inv) set.add(String.valueOf(ch)); else set.remove(String.valueOf(ch));
        prefs.edit().putStringSet(PREF_INVERTED_CHS, set).apply();
    }

    private int parseClamp(android.widget.EditText e, int def) {
        try { return Math.max(500, Math.min(2500, Integer.parseInt(e.getText().toString().trim()))); }
        catch (Exception ex) { return def; }
    }

    private void applyEndpoints() {
        final int ch  = epChannel;
        final int min = parseClamp(views.epMinInput, 600);
        final int mid = parseClamp(views.epMidInput, 1500);
        final int max = parseClamp(views.epMaxInput, 2400);
        views.epMinInput.setText(String.valueOf(min));   // reflect clamped values
        views.epMidInput.setText(String.valueOf(mid));
        views.epMaxInput.setText(String.valueOf(max));
        prefs.edit().putInt(epKeyMin(ch), min).putInt(epKeyMid(ch), mid).putInt(epKeyMax(ch), max).apply();
        postEndpoint(ch, min, mid, max);
    }

    private void postEndpoint(int ch, int min, int mid, int max) {
        final String ip = getDirectIp(prefs);
        new Thread(() -> {
            java.net.HttpURLConnection c = null;
            try {
                java.net.URL url = new java.net.URL("http://" + ip + "/endpoint");
                c = (java.net.HttpURLConnection) url.openConnection();
                c.setConnectTimeout(2500); c.setReadTimeout(2500);
                c.setRequestMethod("POST"); c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                c.getOutputStream().write(("num=" + ch + "&min=" + min + "&mid=" + mid + "&max=" + max).getBytes());
                int code = c.getResponseCode();
                final boolean okk = code >= 200 && code < 300;
                runOnUiThread(() -> toast(okk ? ("CH " + (ch + 1) + " endpoints sent")
                                              : ("Send failed (" + code + ")")));
            } catch (Exception e) {
                runOnUiThread(() -> toast("Send failed — connect Direct Wi-Fi first"));
            } finally { if (c != null) c.disconnect(); }
        }).start();
    }

    private void toast(String m) {
        android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_SHORT).show();
    }

    // ── Joystick axis channel spinners ───────────────────────────

    private void setupJoystickSpinners() {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < CH_COUNT; i++) names.add("CH " + (i + 1));

        int savedX = prefs.getInt(PREF_JOYSTICK_X_CH, 0);
        int savedY = prefs.getInt(PREF_JOYSTICK_Y_CH, 1);

        views.spinnerXChannel.setAdapter(makeSpinnerAdapter(names));
        views.spinnerXChannel.setSelection(savedX, false);
        views.spinnerXChannel.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                prefs.edit().putInt(PREF_JOYSTICK_X_CH, pos).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        views.spinnerYChannel.setAdapter(makeSpinnerAdapter(names));
        views.spinnerYChannel.setSelection(savedY, false);
        views.spinnerYChannel.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                prefs.edit().putInt(PREF_JOYSTICK_Y_CH, pos).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        setupSensSpinner(views.spinnerXSens, PREF_JOYSTICK_X_SENS);
        setupSensSpinner(views.spinnerYSens, PREF_JOYSTICK_Y_SENS);
    }

    static final int[] SENS_VALUES = {5, 10, 15, 20, 25, 50, 75, 100, 125, 150, 175, 200};

    private void setupSensSpinner(android.widget.Spinner spinner, String key) {
        List<String> labels = new ArrayList<>();
        for (int s : SENS_VALUES) labels.add(s + "%");
        int saved = prefs.getInt(key, 100);
        int idx = 0;
        for (int i = 0; i < SENS_VALUES.length; i++) if (SENS_VALUES[i] == saved) idx = i;
        spinner.setAdapter(makeSpinnerAdapter(labels));
        spinner.setSelection(idx, false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                prefs.edit().putInt(key, SENS_VALUES[pos]).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
    }

    private ArrayAdapter<String> makeSpinnerAdapter(List<String> names) {
        return new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, names) {
            @Override
            public View getView(int pos, View cv, android.view.ViewGroup parent) {
                TextView tv = (TextView) super.getView(pos, cv, parent);
                tv.setTextColor(COL_ACCENT);
                tv.setTypeface(Typeface.MONOSPACE);
                tv.setTextSize(9f);
                tv.setBackgroundColor(COL_BG);
                tv.setPadding(16, 0, 16, 0);
                return tv;
            }
            @Override
            public View getDropDownView(int pos, View cv, android.view.ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(pos, cv, parent);
                tv.setTextColor(COL_ACCENT);
                tv.setTypeface(Typeface.MONOSPACE);
                tv.setTextSize(9f);
                tv.setBackgroundColor(COL_BG);
                tv.setPadding(24, 14, 24, 14);
                return tv;
            }
        };
    }

    // ── Telemetry Firebase settings ──────────────────────────────

    private void setupTelemetrySettings() {
        // GPS toggle
        boolean gpsOn = prefs.getBoolean(PREF_GPS_FIREBASE, true);
        styleToggleBtn(views.btnGpsFirebaseOn,  gpsOn);
        styleToggleBtn(views.btnGpsFirebaseOff, !gpsOn);
        views.btnGpsFirebaseOn.setOnClickListener(v -> {
            prefs.edit().putBoolean(PREF_GPS_FIREBASE, true).apply();
            styleToggleBtn(views.btnGpsFirebaseOn,  true);
            styleToggleBtn(views.btnGpsFirebaseOff, false);
        });
        views.btnGpsFirebaseOff.setOnClickListener(v -> {
            prefs.edit().putBoolean(PREF_GPS_FIREBASE, false).apply();
            styleToggleBtn(views.btnGpsFirebaseOn,  false);
            styleToggleBtn(views.btnGpsFirebaseOff, true);
        });

        // Accel toggle
        boolean accelOn = prefs.getBoolean(PREF_ACCEL_FIREBASE, true);
        styleToggleBtn(views.btnAccelFirebaseOn,  accelOn);
        styleToggleBtn(views.btnAccelFirebaseOff, !accelOn);
        views.btnAccelFirebaseOn.setOnClickListener(v -> {
            prefs.edit().putBoolean(PREF_ACCEL_FIREBASE, true).apply();
            styleToggleBtn(views.btnAccelFirebaseOn,  true);
            styleToggleBtn(views.btnAccelFirebaseOff, false);
        });
        views.btnAccelFirebaseOff.setOnClickListener(v -> {
            prefs.edit().putBoolean(PREF_ACCEL_FIREBASE, false).apply();
            styleToggleBtn(views.btnAccelFirebaseOn,  false);
            styleToggleBtn(views.btnAccelFirebaseOff, true);
        });

        // Accel interval spinner
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (String l : ACCEL_INTERVALS_LABEL) labels.add(l);
        views.spinnerAccelInterval.setAdapter(makeSpinnerAdapter(labels));
        int savedMs = prefs.getInt(PREF_ACCEL_INTERVAL_MS, 200);
        int savedIdx = 1; // default to 0.2 S
        for (int i = 0; i < ACCEL_INTERVALS_MS.length; i++) {
            if (ACCEL_INTERVALS_MS[i] == savedMs) { savedIdx = i; break; }
        }
        views.spinnerAccelInterval.setSelection(savedIdx, false);
        views.spinnerAccelInterval.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                prefs.edit().putInt(PREF_ACCEL_INTERVAL_MS, ACCEL_INTERVALS_MS[pos]).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
    }

    private void styleToggleBtn(AppCompatButton btn, boolean active) {
        btn.setTextColor(active ? COL_ACCENT : COL_EN_TEXT);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(active ? 0xFF0A2030 : COL_BG);
        bg.setStroke(1, active ? COL_ACCENT : COL_ENABLED);
        btn.setBackground(bg);
    }

    // ── Channel output filter grid ───────────────────────────────

    private void buildChannelGrid() {
        GridLayout grid = views.channelGrid;
        grid.removeAllViews();
        int m = dpToPx(2);

        for (int ch = 0; ch < CH_COUNT; ch++) {
            final int chIdx = ch;
            AppCompatButton btn = new AppCompatButton(this);
            btn.setText("CH" + (ch + 1));
            btn.setTextSize(7.5f);
            btn.setTypeface(Typeface.MONOSPACE);
            btn.setPadding(0, dpToPx(5), 0, dpToPx(5));
            btn.setAllCaps(false);
            btn.setStateListAnimator(null);
            styleChannelBtn(btn, !disabledChannelSet.contains(chIdx));

            btn.setOnClickListener(v -> {
                if (disabledChannelSet.contains(chIdx)) {
                    disabledChannelSet.remove(chIdx);
                } else {
                    disabledChannelSet.add(chIdx);
                }
                styleChannelBtn(btn, !disabledChannelSet.contains(chIdx));
                saveDisabledChannels();
            });

            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.columnSpec = GridLayout.spec(ch % 8, GridLayout.FILL, 1f);
            lp.rowSpec    = GridLayout.spec(ch / 8);
            lp.width      = 0;
            lp.height     = GridLayout.LayoutParams.WRAP_CONTENT;
            lp.setMargins(m, m, m, m);
            grid.addView(btn, lp);
        }
    }

    private void styleChannelBtn(AppCompatButton btn, boolean enabled) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(COL_BG);
        bg.setStroke(1, enabled ? COL_ENABLED : COL_DISABLED);
        btn.setBackground(bg);
        btn.setTextColor(enabled ? COL_EN_TEXT : COL_DIS_TEXT);
    }

    private void setAllChannels(boolean enable) {
        if (enable) {
            disabledChannelSet.clear();
        } else {
            for (int i = 0; i < CH_COUNT; i++) disabledChannelSet.add(i);
        }
        // Refresh every button in the grid
        GridLayout grid = views.channelGrid;
        for (int i = 0; i < grid.getChildCount(); i++) {
            if (grid.getChildAt(i) instanceof AppCompatButton) {
                styleChannelBtn((AppCompatButton) grid.getChildAt(i), enable);
            }
        }
        saveDisabledChannels();
    }

    private void saveDisabledChannels() {
        Set<String> strSet = new HashSet<>();
        for (int ch : disabledChannelSet) strSet.add(String.valueOf(ch));
        prefs.edit().putStringSet(PREF_DISABLED_CHS, strSet).apply();
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    // ── Lifecycle / animation / system bars ─────────────────────

    @Override
    protected void onStart() {
        super.onStart();
        EventBus.getDefault().register(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        EventBus.getDefault().unregister(this);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onCallEnded(CallEndedEvent event) {
        finish(); // close settings and return to CallActivity when the call drops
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
        if (views.headerBar != null) {
            headerPulse = ValueAnimator.ofFloat(0.9f, 0.2f);
            headerPulse.setDuration(2000);
            headerPulse.setRepeatMode(ValueAnimator.REVERSE);
            headerPulse.setRepeatCount(ValueAnimator.INFINITE);
            headerPulse.setInterpolator(new LinearInterpolator());
            headerPulse.addUpdateListener(a -> views.headerBar.setAlpha((float) a.getAnimatedValue()));
            headerPulse.start();
        }
        views.backToCallBtn.setAlpha(0f);
        views.backToCallBtn.setTranslationY(16f);
        views.backToCallBtn.animate().alpha(1f).translationY(0f)
                .setDuration(500).setStartDelay(150)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }
}
