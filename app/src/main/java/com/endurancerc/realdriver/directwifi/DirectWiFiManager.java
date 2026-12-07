package com.endurancerc.realdriver.directwifi;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;
import android.util.Log;

/**
 * Joins the 32 Servo Controller's Wi-Fi SoftAP from inside the app using
 * {@link WifiNetworkSpecifier} (Android 10+), without requiring the network to
 * have internet, and hands back the bound {@link Network}.
 *
 * <p>On connect the process is bound to that network ({@code bindProcessToNetwork})
 * so default-route traffic — notably the MJPEG WebView — reaches 192.168.4.1 while
 * the phone would otherwise keep cellular as its default. The binding is removed on
 * {@link #disconnect()} so normal connectivity (Firebase / WebRTC) is restored.
 */
public class DirectWiFiManager {

    public interface Callback {
        void onConnected(Network network);
        void onFailed(String reason);
        void onLost();
    }

    private static final String TAG = "DirectWiFiManager";

    private final ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback callback;

    public DirectWiFiManager(Context ctx) {
        cm = (ConnectivityManager) ctx.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    public void connect(String ssid, String passphrase, Callback cb) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            cb.onFailed("Direct Wi-Fi requires Android 10 or newer.");
            return;
        }
        if (cm == null) { cb.onFailed("No connectivity service."); return; }
        disconnect();

        WifiNetworkSpecifier.Builder spec = new WifiNetworkSpecifier.Builder().setSsid(ssid);
        if (passphrase != null && !passphrase.isEmpty()) spec.setWpa2Passphrase(passphrase);

        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(spec.build())
                .build();

        callback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                // Route the app's default traffic (WebView, etc.) over the controller AP.
                try { cm.bindProcessToNetwork(network); } catch (Exception e) {
                    Log.w(TAG, "bindProcessToNetwork failed: " + e.getMessage());
                }
                cb.onConnected(network);
            }
            @Override public void onUnavailable() { cb.onFailed("Could not join " + ssid); }
            @Override public void onLost(Network network) { cb.onLost(); }
        };

        try {
            cm.requestNetwork(request, callback);
        } catch (Exception e) {
            cb.onFailed(e.getMessage());
        }
    }

    public void disconnect() {
        if (cm != null) {
            try { cm.bindProcessToNetwork(null); } catch (Exception ignored) {}
        }
        if (callback != null) {
            try { cm.unregisterNetworkCallback(callback); } catch (Exception ignored) {}
            callback = null;
        }
    }
}
