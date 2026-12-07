package com.endurancerc.realdriver.directwifi;

import android.net.Network;
import android.util.Log;

import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Sends servo channel values straight to the 32 Servo Controller over its Wi-Fi
 * SoftAP using the firmware's {@code GET /servo?num=&val=} endpoint.
 *
 * <p>Requests are issued through the bound Wi-Fi {@link Network} so they reach
 * 192.168.4.1 even while the phone keeps cellular as its default route. Channel
 * values are 0-255 and map 1:1 to the firmware's {@code val}. Only channels that
 * changed since the previous frame are transmitted, and the whole thing is capped
 * at ~30 fps so a fast joystick can't flood the link.
 */
public class DirectWiFiClient {

    private static final String TAG = "DirectWiFiClient";
    private static final int CHANNELS  = 32;
    private static final int FRAME_MS  = 33;    // ~30 fps cap
    private static final int TIMEOUT_MS = 1000;

    private final Network network;
    private final String  host;                 // e.g. "192.168.4.1"

    private final int[] pending  = new int[CHANNELS];
    private final int[] lastSent = new int[CHANNELS];
    private final Object lock = new Object();
    private volatile boolean running = false;
    private volatile boolean dirty   = false;
    private Thread worker;

    public DirectWiFiClient(Network network, String host) {
        this.network = network;
        this.host = host;
        for (int i = 0; i < CHANNELS; i++) { pending[i] = 0; lastSent[i] = -1; }
    }

    public void start() {
        if (running) return;
        running = true;
        worker = new Thread(this::loop, "DirectWiFiClient");
        worker.start();
    }

    /** Queue the latest 0-255 channel snapshot; only changed channels are sent. */
    public void send(int[] chVal) {
        synchronized (lock) {
            for (int i = 0; i < CHANNELS && i < chVal.length; i++) pending[i] = chVal[i];
            dirty = true;
            lock.notifyAll();
        }
    }

    public void close() {
        running = false;
        synchronized (lock) { lock.notifyAll(); }
        if (worker != null) worker.interrupt();
    }

    private void loop() {
        while (running) {
            int[] snapshot;
            synchronized (lock) {
                while (running && !dirty) {
                    try { lock.wait(); } catch (InterruptedException e) { return; }
                }
                if (!running) return;
                dirty = false;
                snapshot = pending.clone();
            }
            for (int i = 0; i < CHANNELS && running; i++) {
                if (snapshot[i] != lastSent[i]) {
                    if (sendChannel(i, snapshot[i])) lastSent[i] = snapshot[i];
                }
            }
            try { Thread.sleep(FRAME_MS); } catch (InterruptedException e) { return; }
        }
    }

    private boolean sendChannel(int ch, int val) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("http://" + host + "/servo?num=" + ch + "&val=" + val);
            conn = (HttpURLConnection) (network != null
                    ? network.openConnection(url)
                    : url.openConnection());
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            Log.w(TAG, "servo " + ch + "=" + val + " failed: " + e.getMessage());
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
