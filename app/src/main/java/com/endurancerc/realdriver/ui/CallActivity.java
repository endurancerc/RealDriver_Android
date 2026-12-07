package com.endurancerc.realdriver.ui;

import android.content.res.Configuration;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import com.endurancerc.realdriver.R;
import com.endurancerc.realdriver.databinding.ActivityCallBinding;
import com.endurancerc.realdriver.repository.MainRepository;
import com.endurancerc.realdriver.utils.DataModelType;
import com.google.firebase.database.FirebaseDatabase;
import androidx.annotation.NonNull;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;
import android.widget.TextView;
import android.widget.ScrollView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import android.widget.Button;
import com.endurancerc.realdriver.ui.CyberGridDrawable;
import android.widget.Spinner;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import com.google.firebase.database.GenericTypeIndicator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.app.AlertDialog;
import android.app.NotificationManager;
import androidx.appcompat.widget.SwitchCompat;
import android.graphics.drawable.ColorDrawable;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.telephony.TelephonyManager;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import android.content.pm.PackageManager;
import android.Manifest;
import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import com.endurancerc.realdriver.core.Consts;
import com.endurancerc.realdriver.core.events.CallEndedEvent;
import com.endurancerc.realdriver.core.events.DeviceAttachedEvent;
import com.endurancerc.realdriver.core.events.DeviceDetachedEvent;
import com.endurancerc.realdriver.core.events.DevicePermissionNeededEvent;
import com.endurancerc.realdriver.core.events.LogMessageEvent;
import com.endurancerc.realdriver.core.events.PrepareDevicesListEvent;
import com.endurancerc.realdriver.core.events.SelectDeviceEvent;
import com.endurancerc.realdriver.core.events.ShowDevicesListEvent;
import com.endurancerc.realdriver.core.events.USBDataReceiveEvent;
import com.endurancerc.realdriver.core.events.USBDataSendEvent;
import com.endurancerc.realdriver.core.services.USBHIDService;


public class CallActivity extends AppCompatActivity implements MainRepository.Listener, SensorEventListener {

    private static final String PREF_AUTO_ANSWER = "auto_answer_enabled";

    /** True while this activity is started (between onStart and onStop).
     *  LoginActivity checks this so a USB-plug event doesn't re-launch the login screen. */
    public static volatile boolean isRunning = false;

    private ActivityCallBinding views;
    private ValueAnimator headerPulse;
    private TextView statusLogText;
    private ScrollView statusLogScroll;
    private final StringBuilder logBuffer = new StringBuilder(); // persists across layout re-inflations
    private byte[] cachedAvatarBytes = null; // persists across layout re-inflations
    private final List<byte[]> allAvatarBytes = new ArrayList<>(); // all photos for this callsign
    private int selectedAvatarIndex = 0;
    private static final String PREF_AVATAR_INDEX = "avatar_selected_index";
    private Handler callTimeoutHandler = new Handler(Looper.getMainLooper());
    private Runnable callTimeoutRunnable;
    private static final int CALL_TIMEOUT_MS = 10000; // 10 seconds
    private MainRepository mainRepository;
    private Boolean isCameraMuted = false;
    private Boolean isMicrophoneMuted = false;
    private boolean isJoystickMode = false;
    private boolean isCallActive = false; // guard against double webrtcClosed calls
    private boolean isResetting = false;  // true while peer connection is being reset
    private int lastInflatedOrientation = android.content.res.Configuration.ORIENTATION_PORTRAIT;
    /** Callsign of the connected peer — set when a call starts, cleared on hangup. */
    private String activePeerCallsign = null;
    private long lastJoystickFirebaseWriteMs = 0;

    // ── Accelerometer ─────────────────────────────────────
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private DatabaseReference accelRef;
    private float accelX = 0, accelY = 0, accelZ = 0;
    private long accelWriteIntervalMs = 200;
    private boolean gpsFirebaseEnabled  = true;
    private boolean accelFirebaseEnabled = true;
    private final Handler accelHandler = new Handler(Looper.getMainLooper());
    private Runnable accelRunnable;

    // ── Signal strength ───────────────────────────────────
    private DatabaseReference signalRef;
    private final Handler signalHandler = new Handler(Looper.getMainLooper());
    private Runnable signalRunnable;
    private static final long SIGNAL_INTERVAL_MS = 200;

    // ── GPS ──────────────────────────────────────────────
    private LocationManager locationManager;
    private LocationListener locationListener;
    private DatabaseReference gpsRef;
    private static final int GPS_PERMISSION_REQUEST = 1001;
    private static final long GPS_MIN_TIME_MS   = 200;
    private static final float GPS_MIN_DIST_M   = 0.0f;
//    private static final int ACCEL_DELAY_US     = 500_000;
    private SharedPreferences sharedPreferences;
    private DatabaseReference presenceRef;
    private ValueEventListener presenceListener;
    private DatabaseReference channelsRef;
    private ValueEventListener channelsListener;
    private List<String> onlineCallsigns = new ArrayList<>();
    private ArrayAdapter<String> presenceAdapter;
    private Spinner targetSpinner;
    private String myLoginKey = ""; // Firebase presence key — never changes after login
    private android.widget.EditText myCallsignInput;
    private android.widget.TextView callsignSaveBadge;
    private FrameLayout userAvatarView;
    private android.widget.TextView userAvatarInitial;
    private ImageView userAvatarImage;
    private final Handler callsignSaveHandler = new Handler(Looper.getMainLooper());
    private Runnable callsignSaveRunnable;
    private String myCallsign;
    private boolean callsignLoading; // true while setText() is called programmatically; suppresses TextWatcher
    private android.widget.TextView localFeedLabel;
    private android.widget.TextView remoteFeedLabel;
    private String loginEmail;
    private Intent usbService;
    private String settingsDelimiter;
    private String receiveDataFormat;
    private String delimiter;

    private final int[] chVal = new int[32]; // channel values 0-31, default 0
    private final boolean[] channelInvert = new boolean[32]; // per-channel invert (Direct Wi-Fi)

    // ── Joystick channel mapping & output filter ──────────────────
    private int joystickXChannel = 0; // which chVal index the joystick X axis drives
    private int joystickYChannel = 1; // which chVal index the joystick Y axis drives
    private int joystickXSens = 100;  // X-axis sensitivity, percent (100 = 1:1)
    private int joystickYSens = 100;  // Y-axis sensitivity, percent

    /** Scale a 0-255 axis value around its centre (127.5) by a sensitivity percent. */
    private int applySens(int v, int sensPercent) {
        double c = 127.5;
        double scaled = c + (v - c) * (sensPercent / 100.0);
        return (int) Math.round(Math.max(0, Math.min(255, scaled)));
    }
    private final Set<Integer> disabledChannels = new HashSet<>(); // channels blocked from Firebase→USB

    byte[] arr = new byte[32];
    private Boolean connected = false;
    protected EventBus eventBus;

    // ── Direct Wi-Fi mode: drive the controller straight over its SoftAP ──
    private static final String DIRECT_SSID = "32_SC";
    private static final String DIRECT_PASS = "12345678";
    private String directHost = "192.168.4.1";   // controller IP, overridable in Settings
    private boolean directWifi = false;
    private int directRotation = 0;               // 0/90/180/270 manual video rotation
    private boolean directFlip = false;           // horizontal mirror
    private boolean directInvert = false;         // vertical flip
    private com.endurancerc.realdriver.directwifi.DirectWiFiManager directManager;
    private com.endurancerc.realdriver.directwifi.DirectWiFiClient directClient;
    private com.endurancerc.realdriver.directwifi.UdpVideoClient   udpVideo;
    /** The controller's bound Wi-Fi network — the UDP video socket needs it too. */
    private android.net.Network directNetwork;
    /** Must match UDP_VIDEO_PORT in the OV5640_UDP firmware. */
    private static final int UDP_VIDEO_PORT = 2222;

    private void prepareServices() {
        usbService = new Intent(this, USBHIDService.class);
        startService(usbService);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawable(new CyberGridDrawable());
        views = ActivityCallBinding.inflate(getLayoutInflater());
        lastInflatedOrientation = getResources().getConfiguration().orientation;

        // Always use the default singleton so the USB service (which may already
        // be running) and this activity share the same EventBus instance.
        eventBus = EventBus.getDefault();
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);

        setContentView(views.getRoot());
        hideSystemUI();
        startEntranceAnimations();
        statusLogText   = views.getRoot().findViewById(R.id.statusLogText);
        statusLogScroll = views.getRoot().findViewById(R.id.statusLogScroll);

        // Log login result passed from LoginActivity
        String loginUser = getIntent().getStringExtra("login_user");
        loginEmail = getIntent().getStringExtra("login_email");
        myCallsign = loginUser != null ? loginUser : "";
        myLoginKey = myCallsign; // lock in the Firebase key before loadCallsign() can overwrite myCallsign
        if (loginUser != null && !loginUser.isEmpty()) {
            String displayName = (loginEmail != null && !loginEmail.isEmpty())
                    ? loginEmail + "  [" + loginUser + "]"
                    : loginUser;
            appendLog("Logged in as: " + displayName);
            appendLog("Connected. Listening...");
        }

        init();
        startTelemetry();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Re-apply joystick state. JoystickView is a SurfaceView with setZOrderOnTop(true);
        // its compositor surface is managed outside the normal View hierarchy and can persist
        // even when the parent is GONE. We must set visibility directly on the SurfaceView
        // itself (not just its parent) to force the surface layer to be destroyed/hidden.
        applyJoystickMode(isJoystickMode);
        loadChannelSettings();
        // Re-apply the (possibly just-changed in Settings) video rotation while connected.
        if (directWifi) {
            loadDirectViewPrefs();
            applyDirectView();
        }
    }

    private void loadDirectViewPrefs() {
        directRotation = sharedPreferences.getInt(SettingsActivity.PREF_DIRECT_ROTATION, 0);
        directFlip     = sharedPreferences.getBoolean(SettingsActivity.PREF_DIRECT_FLIP, false);
        directInvert   = sharedPreferences.getBoolean(SettingsActivity.PREF_DIRECT_INVERT, false);
    }

    /** Reads joystick axis mapping, channel filter, and telemetry settings from SharedPreferences.
     *  Called from onResume so settings are always current after returning from SettingsActivity. */
    private void loadChannelSettings() {
        joystickXChannel = sharedPreferences.getInt(SettingsActivity.PREF_JOYSTICK_X_CH, 0);
        joystickYChannel = sharedPreferences.getInt(SettingsActivity.PREF_JOYSTICK_Y_CH, 1);
        joystickXSens = sharedPreferences.getInt(SettingsActivity.PREF_JOYSTICK_X_SENS, 100);
        joystickYSens = sharedPreferences.getInt(SettingsActivity.PREF_JOYSTICK_Y_SENS, 100);
        Set<String> disabledStrs = sharedPreferences.getStringSet(
                SettingsActivity.PREF_DISABLED_CHS, new HashSet<>());
        disabledChannels.clear();
        for (String s : disabledStrs) {
            try { disabledChannels.add(Integer.parseInt(s)); } catch (Exception ignored) {}
        }
        // Per-channel invert flags (applied to Direct Wi-Fi output)
        Set<String> invStrs = sharedPreferences.getStringSet(
                SettingsActivity.PREF_INVERTED_CHS, new HashSet<>());
        for (int i = 0; i < 32; i++) channelInvert[i] = false;
        for (String s : invStrs) {
            try { int c = Integer.parseInt(s); if (c >= 0 && c < 32) channelInvert[c] = true; }
            catch (Exception ignored) {}
        }
        gpsFirebaseEnabled   = sharedPreferences.getBoolean(SettingsActivity.PREF_GPS_FIREBASE, true);
        accelFirebaseEnabled = sharedPreferences.getBoolean(SettingsActivity.PREF_ACCEL_FIREBASE, true);
        accelWriteIntervalMs = sharedPreferences.getInt(SettingsActivity.PREF_ACCEL_INTERVAL_MS, 200);
        // Migrate stale old default (≥1000 ms saved before the 200ms change) → 200ms
        if (accelWriteIntervalMs >= 1000) {
            accelWriteIntervalMs = 200;
            sharedPreferences.edit().putInt(SettingsActivity.PREF_ACCEL_INTERVAL_MS, 200).apply();
        }
    }

    /** Single source of truth for showing/hiding joystick mode. Always call this instead of
     *  setting the three views individually, so the SurfaceView surface is explicitly targeted. */
    private void applyJoystickMode(boolean enabled) {
        isJoystickMode = enabled;
        views.joystickView.setVisibility(enabled ? View.VISIBLE : View.GONE);
        views.joystickLayout.setVisibility(enabled ? View.VISIBLE : View.GONE);
        views.controlsBox.setVisibility(enabled ? View.GONE : View.VISIBLE);
    }

    @Override
    protected void onDestroy() {
        stopTelemetry();
        disconnectDirectWifi();   // release the Wi-Fi binding + sender thread
        if (headerPulse != null) headerPulse.cancel();
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
    }

    private void startEntranceAnimations() {
        // Pulse header bar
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
        // fadeInUp for card
        View card = views.getRoot().findViewById(
                getResources().getIdentifier("callCard", "id", getPackageName()));
        if (card != null) {
            card.setAlpha(0f);
            card.setTranslationY(32f);
            card.animate().alpha(1f).translationY(0f)
                    .setDuration(600).setStartDelay(200)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
        // fadeInUp for logo
        View logo = views.getRoot().findViewById(
                getResources().getIdentifier("callHeaderLayout", "id", getPackageName()));
        if (logo != null) {
            logo.setAlpha(0f);
            logo.setTranslationY(20f);
            logo.animate().alpha(1f).translationY(0f)
                    .setDuration(500).setStartDelay(100)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private void hideSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // API 30+ — WindowInsetsController
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            // API 21-29 — legacy immersive sticky flags
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
    }


    public void update() {
        if (directWifi && directClient != null) {
            // Direct Wi-Fi path: push channels straight to the controller's /servo endpoint,
            // applying per-channel invert (endpoints are shaped controller-side).
            int[] out = new int[32];
            for (int i = 0; i < 32; i++) out[i] = channelInvert[i] ? (255 - chVal[i]) : chVal[i];
            directClient.send(out);
        } else if (connected) {
            // Host path: USB is attached — send directly
            for (int i = 0; i < 32; i++) {
                arr[i] = (byte) chVal[i];
            }
            eventBus.post(new USBDataSendEvent(arr));
        } else if (activePeerCallsign != null && !activePeerCallsign.isEmpty()) {
            // Remote path: no USB — write joystick channels to the peer's Firebase node.
            // The host's channelsListener reads {peerCallsign}/channels/ and pipes to USB,
            // the same way the web controller drives servos.
            long now = System.currentTimeMillis();
            if (now - lastJoystickFirebaseWriteMs >= 33) { // cap at ~30 fps
                lastJoystickFirebaseWriteMs = now;
                DatabaseReference chRef = FirebaseDatabase.getInstance().getReference()
                        .child(activePeerCallsign).child("channels");
                chRef.child(String.valueOf(joystickXChannel)).setValue(chVal[joystickXChannel]);
                chRef.child(String.valueOf(joystickYChannel)).setValue(chVal[joystickYChannel]);
            }
        }
    }

    // ── Direct Wi-Fi mode ─────────────────────────────────────────
    /** Join the controller's SoftAP and drive it directly; toggles off if already connected. */
    private void connectDirectWifi() {
        if (directWifi) { disconnectDirectWifi(); return; }
        if (isCallActive) { appendLog("End the current call before using Direct Wi-Fi."); return; }
        directHost = SettingsActivity.getDirectIp(sharedPreferences);
        appendLog("Direct Wi-Fi: joining " + DIRECT_SSID + " …");
        showConnectingOverlay("JOINING " + DIRECT_SSID + " …");
        if (views.directWifiBtn != null) views.directWifiBtn.setEnabled(false);
        if (directManager == null) {
            directManager = new com.endurancerc.realdriver.directwifi.DirectWiFiManager(this);
        }
        directManager.connect(DIRECT_SSID, DIRECT_PASS,
                new com.endurancerc.realdriver.directwifi.DirectWiFiManager.Callback() {
            @Override public void onConnected(android.net.Network network) {
                runOnUiThread(() -> {
                    directNetwork = network;
                    directClient = new com.endurancerc.realdriver.directwifi.DirectWiFiClient(network, directHost);
                    directClient.start();
                    directWifi = true;
                    if (views.directWifiBtn != null) views.directWifiBtn.setEnabled(true);
                    appendLog("Direct Wi-Fi: connected to controller (" + directHost + ").");
                    hideConnectingOverlay();
                    showDirectDriveUI();
                    startDirectVideo();
                    update(); // push current channel state immediately
                });
            }
            @Override public void onFailed(String reason) {
                runOnUiThread(() -> {
                    if (views.directWifiBtn != null) views.directWifiBtn.setEnabled(true);
                    hideConnectingOverlay();
                    appendLog("Direct Wi-Fi failed: " + reason);
                });
            }
            @Override public void onLost() {
                runOnUiThread(() -> {
                    appendLog("Direct Wi-Fi: connection lost.");
                    disconnectDirectWifi();
                });
            }
        });
    }

    private void showConnectingOverlay(String msg) {
        if (views.directConnectingOverlay == null) return;
        if (views.directConnectingText != null) views.directConnectingText.setText(msg);
        views.directConnectingOverlay.setVisibility(View.VISIBLE);
    }

    private void hideConnectingOverlay() {
        if (views.directConnectingOverlay != null)
            views.directConnectingOverlay.setVisibility(View.GONE);
    }

    private void disconnectDirectWifi() {
        boolean wasDirect = directWifi;
        directWifi = false;
        if (directClient != null) { directClient.close(); directClient = null; }
        if (directManager != null) directManager.disconnect();
        stopDirectVideo();
        runOnUiThread(this::hideConnectingOverlay);
        if (wasDirect) runOnUiThread(this::exitDirectDriveUI);
    }

    private void showDirectDriveUI() {
        views.incomingCallLayout.setVisibility(View.GONE);
        View dim = views.getRoot().findViewById(R.id.incomingDimOverlay);
        if (dim != null) dim.setVisibility(View.GONE);
        views.whoToCallLayout.setVisibility(View.GONE);
        views.callLayout.setVisibility(View.VISIBLE);
        View sb = views.getRoot().findViewById(R.id.statusBar);
        if (sb != null) sb.setVisibility(View.GONE);
        // No WebRTC peer in direct mode — hide the WebRTC surfaces.
        if (views.remoteView != null) views.remoteView.setVisibility(View.GONE);
        if (views.localView != null) views.localView.setVisibility(View.GONE);
        // Mic / video / switch-camera act on the (non-existent) WebRTC stream and crash
        // in direct mode — hide them; leave End Call, Settings and the joystick toggle.
        setDirectControlsVisible(false);
        loadDirectViewPrefs();
        applyJoystickMode(true); // start in joystick mode for direct driving
    }

    private void applyDirectView() {
        if (views.directVideoView != null) {
            views.directVideoView.setOrientation(directRotation, directFlip, directInvert);
        }
    }

    /** Hide (direct mode) or restore the WebRTC-only controls: mic, video, switch-camera. */
    private void setDirectControlsVisible(boolean visible) {
        int v = visible ? View.VISIBLE : View.GONE;
        if (views.micButton != null) views.micButton.setVisibility(v);
        if (views.videoButton != null) views.videoButton.setVisibility(v);
        if (views.switchCameraButton != null) views.switchCameraButton.setVisibility(v);
    }

    private void exitDirectDriveUI() {
        setDirectControlsVisible(true);   // restore mic/video/camera for WebRTC mode
        views.callLayout.setVisibility(View.GONE);
        views.whoToCallLayout.setVisibility(View.VISIBLE);
        View sb = views.getRoot().findViewById(R.id.statusBar);
        if (sb != null) sb.setVisibility(View.VISIBLE);
        if (views.remoteView != null) views.remoteView.setVisibility(View.VISIBLE);
        // Rotation was skipped while in direct mode — re-inflate the correct lobby
        // layout now if the orientation changed in the meantime.
        android.content.res.Configuration cfg = getResources().getConfiguration();
        if (cfg.orientation != lastInflatedOrientation) onConfigurationChanged(cfg);
    }

    /**
     * Starts the UDP video receiver and shows the frame view.
     *
     * <p>The OV5640_UDP firmware replaced its MJPEG-on-:81 server with a UDP stream on
     * {@link #UDP_VIDEO_PORT}, so there is no longer anything an {@code <img>} can point
     * at. {@link com.endurancerc.realdriver.directwifi.UdpVideoClient} registers with a
     * hello datagram, reassembles fragmented frames and decodes them; the socket is bound
     * to the controller's network explicitly, which also sidesteps the fact that
     * {@code bindProcessToNetwork} does not reliably cover WebView's own network stack.
     */
    private void startDirectVideo() {
        JpegVideoView view = views.directVideoView;
        if (view == null) return;
        view.setVisibility(View.VISIBLE);
        view.setOrientation(directRotation, directFlip, directInvert);

        if (udpVideo != null) udpVideo.close();
        udpVideo = new com.endurancerc.realdriver.directwifi.UdpVideoClient(
                directNetwork, directHost, UDP_VIDEO_PORT,
                frame -> {
                    // Resolved per frame rather than captured: the binding is
                    // re-inflated on configuration change.
                    JpegVideoView target = views.directVideoView;
                    if (target != null) target.setFrame(frame);
                });
        udpVideo.start();
        appendLog("Direct video: listening on UDP " + directHost + ":" + UDP_VIDEO_PORT + " …");
    }

    private void stopDirectVideo() {
        if (udpVideo != null) { udpVideo.close(); udpVideo = null; }
        runOnUiThread(() -> {
            JpegVideoView view = views.directVideoView;
            if (view != null) {
                view.clear();
                view.setVisibility(View.GONE);
            }
        });
    }


    /**
     * Finds the targetSpinner view in the current layout, replaces it in-place with a
     * programmatically constructed AppCompatSpinner(MODE_DROPDOWN), and returns it.
     * Using the constructor is the only way to guarantee dropdown mode on all devices —
     * XML spinnerMode="dropdown" is ignored by some OEM themes and the AppCompat inflater.
     */
    /**
     * Shows an inline dropdown anchored to the targetSpinner using a non-focusable
     * ListPopupWindow.  setModal(false) keeps the main window focused at all times,
     * so IMMERSIVE_STICKY is never interrupted and the nav bar never appears.
     */
    private void showUserDropdown() {
        if (targetSpinner == null || onlineCallsigns.isEmpty()) return;

        final List<String> labels = new ArrayList<>();
        for (String item : onlineCallsigns) {
            int sep = item.indexOf("|||");
            labels.add(sep >= 0 ? item.substring(0, sep) : item);
        }

        android.widget.ListPopupWindow popup =
                new android.widget.ListPopupWindow(this);
        popup.setAnchorView(targetSpinner);
        popup.setWidth(targetSpinner.getWidth());
        popup.setModal(false);          // non-focusable → main window keeps focus
        popup.setBackgroundDrawable(
                new android.graphics.drawable.ColorDrawable(0xFF050A0E));
        popup.setInputMethodMode(
                android.widget.ListPopupWindow.INPUT_METHOD_NOT_NEEDED);

        android.widget.ArrayAdapter<String> popupAdapter =
                new android.widget.ArrayAdapter<>(
                        this, R.layout.spinner_item_dropdown, labels);
        popup.setAdapter(popupAdapter);

        popup.setOnItemClickListener((parent, view, which, id) -> {
            targetSpinner.setSelection(which);
            popup.dismiss();
        });

        popup.show();
    }

    private Spinner buildDropdownSpinner() {
        View existing = findViewById(R.id.targetSpinner);
        if (existing == null) return null;
        android.view.ViewGroup parent = (android.view.ViewGroup) existing.getParent();
        if (parent == null) return existing instanceof Spinner ? (Spinner) existing : null;

        int idx = parent.indexOfChild(existing);
        android.view.ViewGroup.LayoutParams lp = existing.getLayoutParams();
        android.graphics.drawable.Drawable bg = existing.getBackground();

        androidx.appcompat.widget.AppCompatSpinner fresh =
                new androidx.appcompat.widget.AppCompatSpinner(this, Spinner.MODE_DROPDOWN);
        fresh.setId(R.id.targetSpinner);
        fresh.setLayoutParams(lp);
        if (bg != null) fresh.setBackground(bg);
        fresh.setPaddingRelative(
                existing.getPaddingStart(), existing.getPaddingTop(),
                existing.getPaddingEnd(),   existing.getPaddingBottom());
        fresh.setPopupBackgroundDrawable(
                new android.graphics.drawable.ColorDrawable(0xFF050A0E));
        fresh.setGravity(android.view.Gravity.CENTER_VERTICAL);

        parent.removeViewAt(idx);
        parent.addView(fresh, idx);
        return fresh;
    }

    private void init(){
        // Initialize Firebase
        FirebaseDatabase database = FirebaseDatabase.getInstance();
        if (myCallsign != null && !myCallsign.isEmpty())
            accelRef = database.getReference(myCallsign).child("accel");
        if (myCallsign != null && !myCallsign.isEmpty())
            gpsRef = database.getReference(myCallsign).child("gps");
        if (myCallsign != null && !myCallsign.isEmpty())
            signalRef = database.getReference(myCallsign).child("signal");

        // ── Channel listener: receives all channel values from the web controller ──
        // Web controller writes to {targetCallsign}/channels/{0..31} via logChannelToFirebase().
        // Listener is attached in onStart() and detached in onStop() — not here — to
        // avoid double-registration (onCreate is always followed by onStart).
        if (myCallsign != null && !myCallsign.isEmpty()) {
            channelsRef = database.getReference(myCallsign).child("channels");
            channelsListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    boolean changed = false;
                    for (DataSnapshot child : snapshot.getChildren()) {
                        try {
                            int ch = Integer.parseInt(child.getKey());
                            if (ch < 0 || ch >= 32) continue;
                            // Firebase may return Long or Double depending on how the JS SDK stored it
                            Object raw = child.getValue();
                            if (raw == null) continue;
                            int val;
                            if (raw instanceof Long)         val = ((Long)    raw).intValue();
                            else if (raw instanceof Double)  val = ((Double)  raw).intValue();
                            else if (raw instanceof Integer) val = (Integer)  raw;
                            else continue;
                            if (disabledChannels.contains(ch)) continue; // filtered out
                            if (chVal[ch] != val) {
                                chVal[ch] = val;
                                changed = true;
                            }
                        } catch (Exception ignored) {}
                    }
                    if (changed) update();
                }
                @Override
                public void onCancelled(@NonNull DatabaseError error) {}
            };
            // NOTE: do NOT call addValueEventListener here — onStart() does it.
        }

        mainRepository = MainRepository.getInstance();
        // Set up the presence spinner.
        // We replace the XML-inflated Spinner with one created via the MODE_DROPDOWN constructor —
        // the XML spinnerMode attribute is unreliable on many devices/OEMs in landscape/immersive mode.
        targetSpinner = buildDropdownSpinner();
        views.callBtn.setEnabled(false);  // disabled until a user is selected
        myCallsignInput = findViewById(R.id.myCallsignInput);
        callsignSaveBadge = findViewById(R.id.callsignSaveBadge);
        localFeedLabel  = findViewById(R.id.localFeedLabel);
        remoteFeedLabel = findViewById(R.id.remoteFeedLabel);
        userAvatarView   = findViewById(R.id.userAvatarView);
        userAvatarInitial = findViewById(R.id.userAvatarInitial);
        userAvatarImage   = findViewById(R.id.userAvatarImage);
        if (userAvatarView != null) userAvatarView.setOnClickListener(v -> showAvatarPicker());
        // Load saved callsign and populate the field + seed the avatar.
        // callsignLoading suppresses the TextWatcher so loading doesn't trigger a save + badge flash.
        mainRepository.loadCallsign(saved -> runOnUiThread(() -> {
            callsignLoading = true;
            if (myCallsignInput != null) myCallsignInput.setText(saved);
            callsignLoading = false;
            myCallsign = saved;
            if (localFeedLabel != null) localFeedLabel.setText(saved);
            updateAvatar(saved);
        }));
        // Load any previously uploaded photo for this account
        loadAvatarPhoto();
        // Debounce save on text change
        if (myCallsignInput != null) {
            myCallsignInput.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
                @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
                @Override public void afterTextChanged(Editable s) {
                    if (callsignLoading) return; // programmatic load — do not save or show badge
                    if (callsignSaveBadge != null) callsignSaveBadge.setVisibility(android.view.View.INVISIBLE);
                    updateAvatar(s.toString());
                    callsignSaveHandler.removeCallbacks(callsignSaveRunnable);
                    callsignSaveRunnable = () -> {
                        String val = s.toString().trim();
                        myCallsign = val; // keep in-memory copy current for config-change restore
                        runOnUiThread(() -> { if (localFeedLabel != null) localFeedLabel.setText(val); });
                        mainRepository.saveCallsign(val);
                        appendLog("Callsign updated: \"" + val + "\"");
                        runOnUiThread(() -> {
                            if (callsignSaveBadge != null) {
                                callsignSaveBadge.setVisibility(android.view.View.VISIBLE);
                                callsignSaveHandler.postDelayed(() ->
                                    callsignSaveBadge.setVisibility(android.view.View.INVISIBLE), 1500);
                            }
                        });
                    };
                    callsignSaveHandler.postDelayed(callsignSaveRunnable, 600);
                }
            });
        }
        presenceAdapter = new ArrayAdapter<String>(this,
                R.layout.spinner_item_selected, onlineCallsigns) {
            private String display(String item) {
                if (item == null) return "";
                int sep = item.indexOf("|||");
                return sep >= 0 ? item.substring(0, sep) : item;
            }
            @Override
            public android.view.View getView(int position, android.view.View convertView,
                    android.view.ViewGroup parent) {
                android.view.View v = super.getView(position, convertView, parent);
                if (v instanceof android.widget.TextView)
                    ((android.widget.TextView) v).setText(display(getItem(position)));
                return v;
            }
            @Override
            public android.view.View getDropDownView(int position, android.view.View convertView,
                    android.view.ViewGroup parent) {
                android.view.View v = super.getDropDownView(position, convertView, parent);
                if (v instanceof android.widget.TextView)
                    ((android.widget.TextView) v).setText(display(getItem(position)));
                return v;
            }
        };
        presenceAdapter.setDropDownViewResource(R.layout.spinner_item_dropdown);
        targetSpinner.setAdapter(presenceAdapter);
        targetSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, android.view.View view,
                                       int position, long id) {
                String target = getSelectedTarget();
                views.callBtn.setEnabled(target != null && !target.isEmpty());
            }
            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
                views.callBtn.setEnabled(false);
            }
        });

        // Intercept every touch on the Spinner so the system never opens its own
        // popup window (which would flash the nav bar by escaping immersive mode).
        // We show our own non-modal ListPopupWindow anchored to the spinner instead.
        if (targetSpinner != null) {
            targetSpinner.setOnTouchListener((v, event) -> {
                if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                    showUserDropdown();
                }
                return true; // consume — prevent default dropdown/dialog
            });
        }

        subscribePresence();
        if (views.directWifiBtn != null) {
            views.directWifiBtn.setOnClickListener(v -> connectDirectWifi());
        }
        views.callBtn.setOnClickListener(v->{
            String target = getSelectedTarget();
            activePeerCallsign = target;
            appendLog("Connecting to: " + target + "...");
            mainRepository.startLocalStream();
            startCallTimeout(target);
            mainRepository.sendCallRequest(target, ()->{
                cancelCallTimeout();
                runOnUiThread(()-> {
                    appendLog("ERROR: Target not found — " + target);
                    Toast.makeText(this, "couldnt find the target", Toast.LENGTH_SHORT).show();
                });
            });
        });
        mainRepository.initLocalView(views.localView);
        mainRepository.initRemoteView(views.remoteView);
        mainRepository.listener = this;

        mainRepository.subscribeForLatestEvent(data->{
            if (data.getType()== DataModelType.StartCall){
                runOnUiThread(()->{
                    // If we're still resetting from the previous call, delay handling
                    if (isResetting) {
                        appendLog("StartCall received during reset — deferring 800ms");
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() ->
                            mainRepository.subscribeForLatestEvent(data2 -> {
                                // Will re-fire on next real signal; just log for now
                            }), 800);
                        // Re-trigger by resetting the listener so signal re-fires
                        mainRepository.resetListener();
                        return;
                    }
                    boolean autoAnswer = sharedPreferences.getBoolean(PREF_AUTO_ANSWER, false);
                    if (autoAnswer) {
                        isCallActive = true;
                        activePeerCallsign = data.getSender();
                        cancelCallTimeout();
                        resolveDisplayName(data.getSender(), displayName ->
                            appendLog("Incoming from: " + displayName + " — auto-accepted"));
                        mainRepository.clearLatestEvent();
                        mainRepository.startLocalStream();
                        mainRepository.startCall(data.getSender());
                    } else {
                        appendLog("Incoming connection from: " + data.getSender());
                        resolveDisplayName(data.getSender(), displayName -> runOnUiThread(() -> {
                            views.incomingNameTV.setText("Accept connection from: " + displayName);
                        }));
                        views.incomingCallLayout.setVisibility(View.VISIBLE);
                        views.getRoot().findViewById(R.id.incomingDimOverlay).setVisibility(View.VISIBLE);
                        views.acceptButton.setOnClickListener(v->{
                            isCallActive = true;
                            activePeerCallsign = data.getSender();
                            cancelCallTimeout();
                            appendLog("Connection accepted — starting link...");
                            // Clear our latest_event before starting so stale signals don't interfere
                            mainRepository.clearLatestEvent();
                            mainRepository.startLocalStream();
                            mainRepository.startCall(data.getSender());
                            views.incomingCallLayout.setVisibility(View.GONE);
                            views.getRoot().findViewById(R.id.incomingDimOverlay).setVisibility(View.GONE);
                        });
                        views.rejectButton.setOnClickListener(v->{
                            appendLog("Connection rejected.");
                            mainRepository.rejectCall(data.getSender());
                            views.incomingCallLayout.setVisibility(View.GONE);
                            views.getRoot().findViewById(R.id.incomingDimOverlay).setVisibility(View.GONE);
                            // Reset the Firebase listener so the dedup guard is cleared.
                            // Without this, the next identical StartCall from the same
                            // sender is silently dropped and Android appears unresponsive.
                            mainRepository.resetListener();
                        });
                    }
                });
            } else if (data.getType() == DataModelType.Kicked) {
                // Admin has kicked this user — force logout immediately
                runOnUiThread(() -> {
                    appendLog("⚠ You have been removed by an administrator.");
                    mainRepository.endCall();
                    mainRepository.stopKeepalive();
                    mainRepository.logout();
                    android.widget.Toast.makeText(CallActivity.this,
                        "You have been kicked by an administrator.", android.widget.Toast.LENGTH_LONG).show();
                    Intent loginIntent = new Intent(CallActivity.this,
                            com.endurancerc.realdriver.ui.LoginActivity.class);
                    loginIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(loginIntent);
                    finish();
                });

            } else if (data.getType() == DataModelType.EndCall) {
                // Remote side (VR page) ended or cancelled — dismiss banner if showing,
                // then reset call state
                runOnUiThread(() -> {
                    // If the incoming banner is visible the caller cancelled before we answered
                    if (views.incomingCallLayout.getVisibility() == View.VISIBLE) {
                        appendLog("Caller cancelled before answer.");
                        views.incomingCallLayout.setVisibility(View.GONE);
                        views.getRoot().findViewById(R.id.incomingDimOverlay).setVisibility(View.GONE);
                        mainRepository.resetListener();
                    } else {
                        appendLog("Link terminated by remote.");
                        // Explicitly close the peer connection immediately so we
                        // don't wait 10s for WebRTC to detect the disconnection itself.
                        // Use closeConnectionOnly to avoid sending a redundant EndCall back.
                        mainRepository.closeConnectionOnly();
                        webrtcClosed();
                    }
                });
            }
        });

        // ── Auto-answer cyber toggle ─────────────────────────────────────
        androidx.appcompat.widget.AppCompatButton btnOff = views.getRoot().findViewById(R.id.autoAnswerOff);
        androidx.appcompat.widget.AppCompatButton btnOn  = views.getRoot().findViewById(R.id.autoAnswerOn);

        boolean autoAnswerInitial = sharedPreferences.getBoolean(PREF_AUTO_ANSWER, false);
        updateAutoAnswerUI(btnOff, btnOn, autoAnswerInitial);

        btnOff.setOnClickListener(v -> {
            sharedPreferences.edit().putBoolean(PREF_AUTO_ANSWER, false).apply();
            updateAutoAnswerUI(btnOff, btnOn, false);
        });
        btnOn.setOnClickListener(v -> {
            sharedPreferences.edit().putBoolean(PREF_AUTO_ANSWER, true).apply();
            updateAutoAnswerUI(btnOff, btnOn, true);
        });

        views.switchCameraButton.setOnClickListener(v->{
            mainRepository.switchCamera();
        });

        views.micButton.setOnClickListener(v->{
            if (isMicrophoneMuted){
                views.micButton.setImageResource(R.drawable.ic_baseline_mic_off_24);
            }else {
                views.micButton.setImageResource(R.drawable.ic_baseline_mic_24);
            }
            mainRepository.toggleAudio(isMicrophoneMuted);
            isMicrophoneMuted=!isMicrophoneMuted;
        });

        views.videoButton.setOnClickListener(v->{
            if (isCameraMuted){
                views.videoButton.setImageResource(R.drawable.ic_baseline_videocam_off_24);
            }else {
                views.videoButton.setImageResource(R.drawable.ic_baseline_videocam_24);
            }
            mainRepository.toggleVideo(isCameraMuted);
            isCameraMuted=!isCameraMuted;
        });

        views.endCallButton.setOnClickListener(v->{
            if (directWifi) { appendLog("Direct Wi-Fi: disconnecting."); disconnectDirectWifi(); return; }
            appendLog("Call ended by user.");
            mainRepository.endCall();
            webrtcClosed();
        });


        views.logoutBtn.setOnClickListener(v -> {
            appendLog("Logging out...");
            mainRepository.endCall();
            if (presenceRef != null && presenceListener != null) {
                presenceRef.removeEventListener(presenceListener);
            }
            mainRepository.stopKeepalive();
            mainRepository.logout();
            Intent loginIntent = new Intent(CallActivity.this,
                    com.endurancerc.realdriver.ui.LoginActivity.class);
            loginIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            if (loginEmail != null) loginIntent.putExtra("prefill_email", loginEmail);
            startActivity(loginIntent);
            finish();
        });

        views.settingsButton.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        // ── Joystick Mode ────────────────────────────────────────────────
        views.joystickButton.setOnClickListener(v -> applyJoystickMode(true));
        views.gearButton.setOnClickListener(v -> applyJoystickMode(false));

        views.joystickView.setJoystickListener((ch1, ch2) -> {
            chVal[joystickXChannel] = applySens(ch1, joystickXSens);
            chVal[joystickYChannel] = applySens(ch2, joystickYSens);
            update();
        });
    }

    /** Look up the display name for a callsign — uses custom callsign if set, else email, else the callsign itself */
    private void resolveDisplayName(String callsign, java.util.function.Consumer<String> callback) {
        com.google.firebase.database.FirebaseDatabase.getInstance()
            .getReference("presence").child(callsign)
            .addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(@androidx.annotation.NonNull com.google.firebase.database.DataSnapshot snapshot) {
                    String cs    = snapshot.child("callsign").getValue(String.class);
                    String email = snapshot.child("email").getValue(String.class);
                    if (cs != null && !cs.trim().isEmpty()) {
                        callback.accept(cs.trim());
                    } else if (email != null && !email.trim().isEmpty()) {
                        callback.accept(email.trim());
                    } else {
                        callback.accept(callsign);
                    }
                }
                @Override
                public void onCancelled(@androidx.annotation.NonNull com.google.firebase.database.DatabaseError error) {
                    callback.accept(callsign);
                }
            });
    }

    /** One-time check — if a Kicked signal is sitting in our latest_event node, log out */
    private void checkIfKicked() {
        if (mainRepository == null) return;
        com.google.firebase.database.FirebaseDatabase.getInstance()
            .getReference(myCallsign).child("latest_event")
            .addListenerForSingleValueEvent(new com.google.firebase.database.ValueEventListener() {
                @Override
                public void onDataChange(@androidx.annotation.NonNull com.google.firebase.database.DataSnapshot snapshot) {
                    if (!snapshot.exists()) return;
                    try {
                        String raw = snapshot.getValue(String.class);
                        if (raw != null && raw.contains("\"Kicked\"")) {
                            runOnUiThread(() -> {
                                appendLog("⚠ You have been removed by an administrator.");
                                mainRepository.endCall();
                                mainRepository.stopKeepalive();
                                mainRepository.logout();
                                android.widget.Toast.makeText(CallActivity.this,
                                    "You have been kicked by an administrator.",
                                    android.widget.Toast.LENGTH_LONG).show();
                                Intent loginIntent = new Intent(CallActivity.this,
                                        com.endurancerc.realdriver.ui.LoginActivity.class);
                                loginIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
                                if (loginEmail != null) loginIntent.putExtra("prefill_email", loginEmail);
                                startActivity(loginIntent);
                                finish();
                            });
                        }
                    } catch (Exception ignored) {}
                }
                @Override
                public void onCancelled(@androidx.annotation.NonNull com.google.firebase.database.DatabaseError error) {}
            });
    }

    private void subscribePresence() {
        presenceRef = FirebaseDatabase.getInstance().getReference("presence");
        // Detach any previous listener before creating a new one
        if (presenceListener != null) {
            presenceRef.removeEventListener(presenceListener);
        }
        presenceListener = new ValueEventListener() {
            @Override
            public void onDataChange(@androidx.annotation.NonNull DataSnapshot snapshot) {
                onlineCallsigns.clear();
                onlineCallsigns.add("— SELECT USER —");
                for (DataSnapshot child : snapshot.getChildren()) {
                    String callsign = child.getKey();
                    if (callsign == null || callsign.equals(myLoginKey)) continue;
                    // Show email if available, otherwise just callsign
                    String email = child.child("email").getValue(String.class);
                    // Show custom callsign if set, otherwise email; route via |||callsign
                    String userCallsign = child.child("callsign").getValue(String.class);
                    String label;
                    if (userCallsign != null && !userCallsign.trim().isEmpty()) {
                        label = userCallsign.trim() + "  (" + (email != null ? email : callsign) + ")";
                    } else {
                        label = (email != null && !email.isEmpty()) ? email : callsign;
                    }
                    onlineCallsigns.add(label + "|||" + callsign);
                }
                final boolean hasUsers = onlineCallsigns.size() > 1;
                if (!hasUsers) {
                    onlineCallsigns.add("— NO OTHER USERS ONLINE —");
                }
                runOnUiThread(() -> {
                    presenceAdapter.notifyDataSetChanged();
                    // Disable connect button if no real users are online
                    if (!hasUsers) {
                        views.callBtn.setEnabled(false);
                    } else {
                        // Re-evaluate based on current selection
                        String t = getSelectedTarget();
                        views.callBtn.setEnabled(t != null && !t.isEmpty());
                    }
                });
            }
            @Override
            public void onCancelled(@androidx.annotation.NonNull DatabaseError error) {}
        };
        presenceRef.addValueEventListener(presenceListener);
    }

    /** Extract callsign from selected spinner item (format: "label|||callsign") */
    private String getSelectedTarget() {
        Object selected = targetSpinner != null ? targetSpinner.getSelectedItem() : null;
        if (selected == null) return "";
        String item = selected.toString();
        int sep = item.indexOf("|||");
        if (sep >= 0) {
            return item.substring(sep + 3);
        }
        return ""; // placeholder selected
    }

    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (isCallActive || directWifi) {
            // Call / Direct Wi-Fi in progress — keep the layout as-is so the drive UI,
            // joystick, and video survive rotation (the views just relayout to the new size).
            return;
        }
        // Pre-call screen: re-inflate the layout so layout-land loads in landscape
        // and layout loads in portrait, then re-wire all views.
        views = com.endurancerc.realdriver.databinding.ActivityCallBinding.inflate(getLayoutInflater());
        lastInflatedOrientation = newConfig.orientation;
        setContentView(views.getRoot());
        getWindow().setBackgroundDrawable(new com.endurancerc.realdriver.ui.CyberGridDrawable());
        hideSystemUI();
        startEntranceAnimations();

        // Re-bind loose view refs
        statusLogText   = views.getRoot().findViewById(R.id.statusLogText);
        statusLogScroll = views.getRoot().findViewById(R.id.statusLogScroll);
        targetSpinner   = buildDropdownSpinner();
        myCallsignInput  = findViewById(R.id.myCallsignInput);
        callsignSaveBadge= findViewById(R.id.callsignSaveBadge);
        userAvatarView   = findViewById(R.id.userAvatarView);
        userAvatarInitial= findViewById(R.id.userAvatarInitial);
        userAvatarImage  = findViewById(R.id.userAvatarImage);
        if (userAvatarView != null) userAvatarView.setOnClickListener(v -> showAvatarPicker());

        // Restore log immediately from buffer (no async needed)
        if (statusLogText != null && logBuffer.length() > 0) {
            statusLogText.setText(logBuffer.toString());
            if (statusLogScroll != null)
                statusLogScroll.post(() -> statusLogScroll.fullScroll(ScrollView.FOCUS_DOWN));
        }

        // Restore callsign field and avatar initial from in-memory value.
        // callsignLoading suppresses the TextWatcher so the restore doesn't trigger a save + badge flash.
        if (myCallsignInput != null && myCallsign != null) {
            callsignLoading = true;
            myCallsignInput.setText(myCallsign);
            callsignLoading = false;
            updateAvatar(myCallsign);
        }
        // Restore avatar photo instantly from cache; fall back to Firebase fetch if not cached yet
        if (cachedAvatarBytes != null) {
            applyAvatarBytes(cachedAvatarBytes);
        } else {
            loadAvatarPhoto();
        }

        // Re-attach callsign TextWatcher
        if (myCallsignInput != null) {
            myCallsignInput.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
                @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
                @Override public void afterTextChanged(android.text.Editable s) {
                    if (callsignLoading) return; // programmatic load — do not save or show badge
                    if (callsignSaveBadge != null) callsignSaveBadge.setVisibility(android.view.View.INVISIBLE);
                    updateAvatar(s.toString());
                    callsignSaveHandler.removeCallbacks(callsignSaveRunnable);
                    callsignSaveRunnable = () -> {
                        String val = s.toString().trim();
                        myCallsign = val;
                        mainRepository.saveCallsign(val);
                        appendLog("Callsign updated: \"" + val + "\"");
                        runOnUiThread(() -> {
                            if (callsignSaveBadge != null) {
                                callsignSaveBadge.setVisibility(android.view.View.VISIBLE);
                                callsignSaveHandler.postDelayed(() ->
                                    callsignSaveBadge.setVisibility(android.view.View.INVISIBLE), 1500);
                            }
                        });
                    };
                    callsignSaveHandler.postDelayed(callsignSaveRunnable, 600);
                }
            });
        }

        // Re-attach spinner adapter (reuse same onlineCallsigns list — still being updated by subscribePresence)
        presenceAdapter = new ArrayAdapter<String>(this,
                R.layout.spinner_item_selected, onlineCallsigns) {
            private String display(String item) {
                if (item == null) return "";
                int sep = item.indexOf("|||");
                return sep >= 0 ? item.substring(0, sep) : item;
            }
            @Override public android.view.View getView(int pos, android.view.View cv, android.view.ViewGroup p) {
                android.view.View v = super.getView(pos, cv, p);
                if (v instanceof android.widget.TextView) ((android.widget.TextView)v).setText(display(getItem(pos)));
                return v;
            }
            @Override public android.view.View getDropDownView(int pos, android.view.View cv, android.view.ViewGroup p) {
                android.view.View v = super.getDropDownView(pos, cv, p);
                if (v instanceof android.widget.TextView) ((android.widget.TextView)v).setText(display(getItem(pos)));
                return v;
            }
        };
        presenceAdapter.setDropDownViewResource(R.layout.spinner_item_dropdown);
        if (targetSpinner != null) {
            targetSpinner.setAdapter(presenceAdapter);
            targetSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(android.widget.AdapterView<?> p, android.view.View v, int pos, long id) {
                    String target = getSelectedTarget();
                    views.callBtn.setEnabled(target != null && !target.isEmpty());
                }
                @Override public void onNothingSelected(android.widget.AdapterView<?> p) { views.callBtn.setEnabled(false); }
            });
            targetSpinner.setOnTouchListener((v, event) -> {
                if (event.getAction() == android.view.MotionEvent.ACTION_UP) showUserDropdown();
                return true;
            });
        }
        views.callBtn.setEnabled(getSelectedTarget() != null && !getSelectedTarget().isEmpty());

        // Re-attach button listeners
        views.callBtn.setOnClickListener(v -> {
            String target = getSelectedTarget();
            activePeerCallsign = target;
            appendLog("Connecting to: " + target + "...");
            startCallTimeout(target);
            mainRepository.sendCallRequest(target, () -> {
                cancelCallTimeout();
                runOnUiThread(() -> {
                    appendLog("ERROR: Target not found — " + target);
                    android.widget.Toast.makeText(this, "couldnt find the target", android.widget.Toast.LENGTH_SHORT).show();
                });
            });
        });
        views.logoutBtn.setOnClickListener(v -> {
            appendLog("Logging out...");
            mainRepository.endCall();
            if (presenceRef != null && presenceListener != null) presenceRef.removeEventListener(presenceListener);
            mainRepository.stopKeepalive();
            mainRepository.logout();
            Intent loginIntent = new Intent(this, com.endurancerc.realdriver.ui.LoginActivity.class);
            loginIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            if (loginEmail != null) loginIntent.putExtra("prefill_email", loginEmail);
            startActivity(loginIntent);
            finish();
        });
        views.switchCameraButton.setOnClickListener(v -> mainRepository.switchCamera());
        views.micButton.setOnClickListener(v -> {
            views.micButton.setImageResource(isMicrophoneMuted ?
                    R.drawable.ic_baseline_mic_off_24 : R.drawable.ic_baseline_mic_24);
            mainRepository.toggleAudio(isMicrophoneMuted);
            isMicrophoneMuted = !isMicrophoneMuted;
        });
        views.videoButton.setOnClickListener(v -> {
            views.videoButton.setImageResource(isCameraMuted ?
                    R.drawable.ic_baseline_videocam_off_24 : R.drawable.ic_baseline_videocam_24);
            mainRepository.toggleVideo(isCameraMuted);
            isCameraMuted = !isCameraMuted;
        });
        views.endCallButton.setOnClickListener(v -> { if (directWifi) { appendLog("Direct Wi-Fi: disconnecting."); disconnectDirectWifi(); return; } appendLog("Call ended by user."); mainRepository.endCall(); webrtcClosed(); });
        views.settingsButton.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        views.joystickButton.setOnClickListener(v -> applyJoystickMode(true));
        views.gearButton.setOnClickListener(v -> applyJoystickMode(false));
        views.joystickView.setJoystickListener((ch1, ch2) -> { chVal[joystickXChannel] = applySens(ch1, joystickXSens); chVal[joystickYChannel] = applySens(ch2, joystickYSens); update(); });

        // Auto-answer toggle
        androidx.appcompat.widget.AppCompatButton btnOff = views.getRoot().findViewById(R.id.autoAnswerOff);
        androidx.appcompat.widget.AppCompatButton btnOn  = views.getRoot().findViewById(R.id.autoAnswerOn);
        boolean aa = sharedPreferences.getBoolean(PREF_AUTO_ANSWER, false);
        updateAutoAnswerUI(btnOff, btnOn, aa);
        btnOff.setOnClickListener(v -> { sharedPreferences.edit().putBoolean(PREF_AUTO_ANSWER, false).apply(); updateAutoAnswerUI(btnOff, btnOn, false); });
        btnOn.setOnClickListener(v  -> { sharedPreferences.edit().putBoolean(PREF_AUTO_ANSWER, true).apply();  updateAutoAnswerUI(btnOff, btnOn, true);  });

        // Re-bind WebRTC surface views to the freshly-inflated renderers
        mainRepository.initLocalView(views.localView);
        if (isCallActive) mainRepository.startLocalStream();
        mainRepository.initRemoteView(views.remoteView);
        mainRepository.listener = this;
    }

    @Override
    public void onBackPressed() {
        // Prevent accidental back-press during a call by requiring confirmation
        new AlertDialog.Builder(this)
                .setTitle("End Call")
                .setMessage("Are you sure you want to end the call and return to the main screen?")
                .setPositiveButton("End Call", (dialog, which) -> {
                    appendLog("Call ended by user.");
                    mainRepository.endCall();
                    webrtcClosed();
                })
                .setNegativeButton("Stay", (dialog, which) -> dialog.dismiss())
                .setCancelable(false)
                .show();
    }

    @Override
    public void webrtcLog(String message) {
        appendLog(message);
    }

    @Override
    public void webrtcConnected() {
        isCallActive = true;
        appendLog("Link established.");
        runOnUiThread(()->{
            views.incomingCallLayout.setVisibility(View.GONE);
            views.getRoot().findViewById(R.id.incomingDimOverlay).setVisibility(View.GONE);
            views.whoToCallLayout.setVisibility(View.GONE);
            views.callLayout.setVisibility(View.VISIBLE);
            View sb = views.getRoot().findViewById(R.id.statusBar);
            if (sb != null) sb.setVisibility(View.GONE);
        });
        // Show remote user's callsign on their feed
        if (activePeerCallsign != null) {
            resolveDisplayName(activePeerCallsign, displayName -> runOnUiThread(() -> {
                if (remoteFeedLabel != null) remoteFeedLabel.setText(displayName);
            }));
        }
    }

    @Override
    public void webrtcClosed() {
        if (!isCallActive) return; // already reset — ignore duplicate calls
        isCallActive = false;
        activePeerCallsign = null;
        mainRepository.stopLocalStream();
        runOnUiThread(() -> { if (remoteFeedLabel != null) remoteFeedLabel.setText(""); });
        eventBus.post(new CallEndedEvent()); // notify any open sub-activities (e.g. SettingsActivity)
        appendLog("Call ended.");
        isResetting = true;
        runOnUiThread(() -> {
            views.callLayout.setVisibility(View.GONE);
            views.incomingCallLayout.setVisibility(View.GONE);
            views.getRoot().findViewById(R.id.incomingDimOverlay).setVisibility(View.GONE);
            views.whoToCallLayout.setVisibility(View.VISIBLE);
            View sb = views.getRoot().findViewById(R.id.statusBar);
            if (sb != null) sb.setVisibility(View.VISIBLE);
            // Detach Firebase listener and clear stale node — listener reattaches
            // after 600ms so no stale StartCall can re-fire during reset
            mainRepository.resetForNextCall();
            mainRepository.resetListener();
            // Clear resetting flag after listener reattaches (750ms to be safe)
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                isResetting = false;
                appendLog("Ready for next call.");
                // Re-evaluate call button — only enable if a valid user is still selected
                String t = getSelectedTarget();
                views.callBtn.setEnabled(t != null && !t.isEmpty());
            }, 750);
            // If the device was rotated during the call the layout is still the one inflated
            // at call-start time. Re-inflate now to match the current orientation.
            android.content.res.Configuration cfg = getResources().getConfiguration();
            if (cfg.orientation != lastInflatedOrientation) {
                onConfigurationChanged(cfg);
            }
        });
    }

    void showListOfDevices(CharSequence[] devicesName) {
        // Inflate custom layout
        android.view.LayoutInflater inflater = android.view.LayoutInflater.from(this);
        android.view.View dialogView = inflater.inflate(R.layout.dialog_usb_devices, null);

        android.widget.TextView titleView = dialogView.findViewById(R.id.dialog_title);
        android.widget.ListView listView  = dialogView.findViewById(R.id.dialog_list);
        android.widget.TextView dismissBtn = dialogView.findViewById(R.id.dialog_dismiss);

        titleView.setText(devicesName.length == 0
                ? Consts.MESSAGE_CONNECT_YOUR_USB_HID_DEVICE
                : Consts.MESSAGE_SELECT_YOUR_USB_HID_DEVICE);

        // Adapter using white-text row layout
        android.widget.ArrayAdapter<CharSequence> adapter = new android.widget.ArrayAdapter<>(
                this, R.layout.item_usb_device, devicesName);
        listView.setAdapter(adapter);

        // Build dialog with transparent window background so rounded corners show
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(true)
                .create();

        listView.setOnItemClickListener((parent, view, which, id) -> {
            eventBus.post(new SelectDeviceEvent(which));
            dialog.dismiss();
        });

        dismissBtn.setOnClickListener(v -> dialog.dismiss());

        // Re-hide nav bar after dialog closes
        dialog.setOnDismissListener(d -> hideSystemUI());

        // Show the dialog as non-focusable first — this prevents Android from
        // showing the nav bar at all during window attachment (no focus = no nav bar)
        if (dialog.getWindow() != null) {
            dialog.getWindow().setFlags(
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }

        dialog.show();

        // Now apply background + immersive flags while window is attached
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController wic = dialog.getWindow().getInsetsController();
                if (wic != null) {
                    wic.hide(WindowInsets.Type.navigationBars());
                    wic.setSystemBarsBehavior(
                            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                }
            } else {
                dialog.getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            }

            // Clear FLAG_NOT_FOCUSABLE so the dialog can receive input normally
            dialog.getWindow().clearFlags(
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEvent(USBDataReceiveEvent event) {
//		mLog(event.getData() + " \nReceived " + event.getBytesCount() + " bytes", true);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEvent(LogMessageEvent event) {
        // Intentionally silent — USB service logs are too verbose for the UI
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEvent(ShowDevicesListEvent event) {
        showListOfDevices(event.getCharSequenceArray());
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEvent(DeviceAttachedEvent event) {
        connected = true;
        update();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEvent(DeviceDetachedEvent event) {
        connected = false;
    }

    /**
     * The service detected a matching device but lacks permission — request it
     * from the activity so the system dialog appears in a visible, focusable window.
     */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEvent(DevicePermissionNeededEvent event) {
        android.hardware.usb.UsbManager usbManager =
                (android.hardware.usb.UsbManager) getSystemService(USB_SERVICE);
        if (usbManager == null) return;
        android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(
                this, 0,
                new Intent(Consts.ACTION_USB_PERMISSION),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT |
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? android.app.PendingIntent.FLAG_MUTABLE : 0));
        usbManager.requestPermission(event.getDevice(), pi);
    }

    /** Start accelerometer sensor + Firebase write loop + GPS.
     *  Called once from onCreate so telemetry keeps running even when
     *  SettingsActivity is in the foreground (CallActivity is stopped but not destroyed). */
    private void startTelemetry() {
        // ── Accelerometer ─────────────────────────────────
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sensorManager != null) {
            accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (accelerometer != null) {
                sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME);
            }
        }
        accelRunnable = new Runnable() {
            @Override public void run() {
                if (accelRef != null && accelFirebaseEnabled) {
                    java.util.HashMap<String, Object> map = new java.util.HashMap<>();
                    map.put("x", Math.round(accelX * 100.0) / 100.0);
                    map.put("y", Math.round(accelY * 100.0) / 100.0);
                    map.put("z", Math.round(accelZ * 100.0) / 100.0);
                    map.put("ts", System.currentTimeMillis());
                    accelRef.setValue(map);
                }
                accelHandler.postDelayed(this, accelWriteIntervalMs);
            }
        };
        accelHandler.postDelayed(accelRunnable, accelWriteIntervalMs);

        // ── Signal strength ───────────────────────────────
        signalRunnable = new Runnable() {
            @Override public void run() {
                writeSignalToFirebase();
                signalHandler.postDelayed(this, SIGNAL_INTERVAL_MS);
            }
        };
        signalHandler.postDelayed(signalRunnable, SIGNAL_INTERVAL_MS);

        // ── GPS ──────────────────────────────────────────
        startGPS();
    }

    private void writeSignalToFirebase() {
        if (signalRef == null) return;
        java.util.HashMap<String, Object> map = new java.util.HashMap<>();
        map.put("ts", System.currentTimeMillis());
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network net = cm.getActiveNetwork();
                NetworkCapabilities nc = net != null ? cm.getNetworkCapabilities(net) : null;
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                    WifiInfo wi = wm.getConnectionInfo();
                    int rssi = wi.getRssi();
                    map.put("type", "WIFI");
                    map.put("dbm",  rssi);
                    map.put("bars", WifiManager.calculateSignalLevel(rssi, 5)); // 0–4
                } else if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    map.put("type", "CELL");
                    if (Build.VERSION.SDK_INT >= 28) {
                        try {
                            TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
                            android.telephony.SignalStrength ss = tm.getSignalStrength();
                            if (ss != null) map.put("bars", ss.getLevel()); // 0–4
                        } catch (SecurityException ignored) {}
                    }
                } else {
                    map.put("type", "NONE");
                }
            }
        } catch (Exception ignored) {}
        signalRef.setValue(map);
    }

    /** Stop telemetry — called from onDestroy only. */
    private void stopTelemetry() {
        accelHandler.removeCallbacks(accelRunnable);
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        if (accelRef != null) {
            accelRef.removeValue();
        }
        if (locationManager != null && locationListener != null) {
            locationManager.removeUpdates(locationListener);
        }
        if (gpsRef != null) {
            gpsRef.removeValue();
        }
        signalHandler.removeCallbacks(signalRunnable);
        if (signalRef != null) {
            signalRef.removeValue();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        isRunning = true;
        receiveDataFormat = sharedPreferences.getString(Consts.RECEIVE_DATA_FORMAT, Consts.TEXT);
        prepareServices();
        setDelimiter();
        eventBus.register(this);

        // If the USB service was already running and had the device connected before
        // this activity registered with EventBus, the DeviceAttachedEvent was missed.
        // Sync the connected flag now by querying the USB manager directly.
        if (!connected) {
            UsbManager usbMgr = (UsbManager) getSystemService(USB_SERVICE);
            if (usbMgr != null) {
                for (UsbDevice d : usbMgr.getDeviceList().values()) {
                    if (d.getVendorId() == com.endurancerc.realdriver.core.services.AbstractUSBHIDService.SERVO_CONTROLLER_VID
                            && d.getProductId() == com.endurancerc.realdriver.core.services.AbstractUSBHIDService.SERVO_CONTROLLER_PID
                            && usbMgr.hasPermission(d)) {
                        connected = true;
                        break;
                    }
                }
            }
        }

        // Reattach presence listener every time the activity becomes visible
        if (presenceListener != null && presenceRef != null) {
            presenceRef.addValueEventListener(presenceListener);
        }
        if (channelsListener != null && channelsRef != null) {
            channelsRef.addValueEventListener(channelsListener);
        }
        // Check if we were kicked while backgrounded
        checkIfKicked();
    }

    @Override
    protected void onStop() {
        isRunning = false;
        // Detach presence listener to avoid memory leaks when backgrounded
        if (presenceRef != null && presenceListener != null) {
            presenceRef.removeEventListener(presenceListener);
        }
        if (channelsRef != null && channelsListener != null) {
            channelsRef.removeEventListener(channelsListener);
        }
        eventBus.unregister(this);
        super.onStop();
    }

    // ── SensorEventListener ───────────────────────────────
    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) return;
        accelX = event.values[0];
        accelY = event.values[1];
        accelZ = event.values[2];
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // ── GPS ──────────────────────────────────────────────
    private void startGPS() {
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (locationManager == null) return;
        locationListener = new LocationListener() {
            @Override
            public void onLocationChanged(@androidx.annotation.NonNull Location loc) {
                java.util.HashMap<String, Object> map = new java.util.HashMap<>();
                map.put("lat",      Math.round(loc.getLatitude()  * 1e6) / 1e6);
                map.put("lng",      Math.round(loc.getLongitude() * 1e6) / 1e6);
                map.put("alt",      Math.round(loc.getAltitude()  * 10)  / 10.0);
                map.put("speed",    Math.round(loc.getSpeed()     * 100) / 100.0);
                map.put("accuracy", Math.round(loc.getAccuracy()  * 10)  / 10.0);
                if (loc.hasBearing()) map.put("bearing", Math.round(loc.getBearing() * 10) / 10.0);
                map.put("ts",       System.currentTimeMillis());
                if (gpsRef != null && gpsFirebaseEnabled) gpsRef.setValue(map);
            }
            @Override public void onStatusChanged(String p, int s, android.os.Bundle e) {}
            @Override public void onProviderEnabled(@androidx.annotation.NonNull String p) {}
            @Override public void onProviderDisabled(@androidx.annotation.NonNull String p) {}
        };
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION},
                    GPS_PERMISSION_REQUEST);
            return;
        }
        registerGPSListener();
    }

    private void registerGPSListener() {
        if (locationManager == null || locationListener == null) return;
        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        GPS_MIN_TIME_MS, GPS_MIN_DIST_M, locationListener);
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        GPS_MIN_TIME_MS, GPS_MIN_DIST_M, locationListener);
            }
        } catch (SecurityException e) {}
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @androidx.annotation.NonNull String[] permissions,
                                           @androidx.annotation.NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == GPS_PERMISSION_REQUEST) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                registerGPSListener();
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String action = intent.getAction();
        if (action == null) {
            return;
        }
        switch (action) {
            case Consts.WEB_SERVER_CLOSE_ACTION:
                break;
            case Consts.USB_HID_TERMINAL_CLOSE_ACTION:
                stopService(new Intent(this, USBHIDService.class));
                ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(Consts.USB_HID_TERMINAL_NOTIFICATION);
                finish();
                break;
            case Consts.SOCKET_SERVER_CLOSE_ACTION:
                sharedPreferences.edit().putBoolean("enable_socket_server", false).apply();
                break;
        }
    }

    private void setDelimiter() {
        settingsDelimiter = sharedPreferences.getString(Consts.DELIMITER, Consts.DELIMITER_NEW_LINE);
        if (settingsDelimiter != null) {
            if (settingsDelimiter.equals(Consts.DELIMITER_NONE)) {
                delimiter = "";
            } else if (settingsDelimiter.equals(Consts.DELIMITER_NEW_LINE)) {
                delimiter = Consts.NEW_LINE;
            } else if (settingsDelimiter.equals(Consts.DELIMITER_SPACE)) {
                delimiter = Consts.SPACE;
            }
        }
        usbService.setAction(Consts.RECEIVE_DATA_FORMAT);
        usbService.putExtra(Consts.RECEIVE_DATA_FORMAT, receiveDataFormat);
        usbService.putExtra(Consts.DELIMITER, delimiter);
        startService(usbService);
    }

    private void startCallTimeout(String target) {
        cancelCallTimeout();
        callTimeoutRunnable = () -> {
            appendLog("TIMEOUT: No response from " + target + " after 10s.");
        };
        callTimeoutHandler.postDelayed(callTimeoutRunnable, CALL_TIMEOUT_MS);
    }

    private void cancelCallTimeout() {
        if (callTimeoutRunnable != null) {
            callTimeoutHandler.removeCallbacks(callTimeoutRunnable);
            callTimeoutRunnable = null;
        }
    }

    /** Updates the avatar initial letter (shown when no photo has been uploaded). */
    private void updateAvatar(String callsign) {
        if (userAvatarInitial == null) return;
        String initial = (callsign != null && !callsign.trim().isEmpty())
                ? String.valueOf(Character.toUpperCase(callsign.trim().charAt(0)))
                : "?";
        runOnUiThread(() -> userAvatarInitial.setText(initial));
    }

    /** Displays avatar photo bytes immediately — used both on first load and after rotation. */
    private void applyAvatarBytes(byte[] bytes) {
        runOnUiThread(() -> {
            if (userAvatarImage == null || isFinishing() || isDestroyed()) return;
            userAvatarImage.setVisibility(View.VISIBLE);
            Glide.with(CallActivity.this).load(bytes).circleCrop().into(userAvatarImage);
        });
    }

    /**
     * Reads ALL entries under profilePics/{callsign} from Firebase, decodes each
     * base64 data-URL, and stores them in allAvatarBytes.  The previously-selected
     * index (persisted in SharedPreferences) is restored; if only one photo exists
     * no picker is needed.
     */
    private void loadAvatarPhoto() {
        if (myCallsign == null || myCallsign.isEmpty()) return;
        FirebaseDatabase.getInstance().getReference()
            .child("profilePics").child(myCallsign)
            .addListenerForSingleValueEvent(new ValueEventListener() {
                @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                    if (!snapshot.exists()) return;
                    List<byte[]> loaded = new ArrayList<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        String dataUrl = child.getValue(String.class);
                        if (dataUrl == null || dataUrl.isEmpty()) continue;
                        String base64 = dataUrl.contains(",") ? dataUrl.split(",", 2)[1] : dataUrl;
                        try {
                            loaded.add(android.util.Base64.decode(base64, android.util.Base64.DEFAULT));
                        } catch (Exception ignored) {}
                    }
                    if (loaded.isEmpty()) return;
                    allAvatarBytes.clear();
                    allAvatarBytes.addAll(loaded);
                    // Restore previously-selected index
                    int saved = sharedPreferences.getInt(PREF_AVATAR_INDEX, 0);
                    selectedAvatarIndex = (saved < allAvatarBytes.size()) ? saved : 0;
                    cachedAvatarBytes = allAvatarBytes.get(selectedAvatarIndex);
                    applyAvatarBytes(cachedAvatarBytes);
                }
                @Override public void onCancelled(@NonNull DatabaseError error) {}
            });
    }

    /**
     * Shows a horizontal popup of all available avatar photos anchored to the avatar
     * circle.  Only shown when there is more than one photo to choose from.
     * Uses focusable=false so the main window keeps immersive mode.
     */
    private void showAvatarPicker() {
        if (allAvatarBytes.size() <= 1 || userAvatarView == null) return;

        android.view.View popupView = android.view.LayoutInflater.from(this)
                .inflate(R.layout.popup_avatar_picker, null);
        android.widget.LinearLayout row = popupView.findViewById(R.id.avatarPickerRow);

        // focusable=false → FLAG_NOT_FOCUSABLE → immersive mode never interrupted
        android.widget.PopupWindow popup = new android.widget.PopupWindow(
                popupView,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                false);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                android.graphics.Color.TRANSPARENT));
        popup.setOutsideTouchable(true);

        float dp = getResources().getDisplayMetrics().density;
        int imgSize  = Math.round(52 * dp);
        int itemSize = Math.round(60 * dp);
        int itemMargin = Math.round(6 * dp);

        for (int i = 0; i < allAvatarBytes.size(); i++) {
            final int idx = i;
            android.view.View item = android.view.LayoutInflater.from(this)
                    .inflate(R.layout.avatar_picker_item, row, false);

            ImageView img  = item.findViewById(R.id.avatarPickerImage);
            View ring      = item.findViewById(R.id.avatarPickerRing);

            ring.setVisibility(i == selectedAvatarIndex ? View.VISIBLE : View.INVISIBLE);
            Glide.with(this).load(allAvatarBytes.get(i)).circleCrop().into(img);

            item.setOnClickListener(v -> {
                selectedAvatarIndex = idx;
                cachedAvatarBytes = allAvatarBytes.get(idx);
                sharedPreferences.edit().putInt(PREF_AVATAR_INDEX, idx).apply();
                applyAvatarBytes(cachedAvatarBytes);
                popup.dismiss();
            });

            row.addView(item);
        }

        // Anchor just below the avatar circle, horizontally centred on it
        int[] loc = new int[2];
        userAvatarView.getLocationOnScreen(loc);
        int xOff = -(Math.round(itemSize * allAvatarBytes.size() / 2f) - userAvatarView.getWidth() / 2);
        popup.showAsDropDown(userAvatarView, xOff, Math.round(6 * dp));
    }

    private void appendLog(String message) {
        String timestamp = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String entry = "[" + timestamp + "] " + message + "\n";
        logBuffer.append(entry);
        if (statusLogText == null || statusLogScroll == null) return;
        runOnUiThread(() -> {
            statusLogText.setText(logBuffer.toString());
            statusLogScroll.post(() -> statusLogScroll.fullScroll(ScrollView.FOCUS_DOWN));
        });
    }

    private void updateAutoAnswerUI(
            androidx.appcompat.widget.AppCompatButton btnOff,
            androidx.appcompat.widget.AppCompatButton btnOn,
            boolean isOn) {
        if (isOn) {
            // ON is active
            btnOn.setBackgroundResource(R.drawable.cyber_toggle_on_active);
            btnOn.setTextColor(0xFF00E5FF);
            btnOff.setBackgroundResource(R.drawable.cyber_toggle_inactive);
            btnOff.setTextColor(0xFF4A7888);
        } else {
            // OFF is active
            btnOff.setBackgroundResource(R.drawable.cyber_toggle_off_active);
            btnOff.setTextColor(0xFFFF3D6B);
            btnOn.setBackgroundResource(R.drawable.cyber_toggle_inactive);
            btnOn.setTextColor(0xFF4A7888);
        }
    }
}