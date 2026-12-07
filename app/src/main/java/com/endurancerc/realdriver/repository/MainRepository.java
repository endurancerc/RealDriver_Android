package com.endurancerc.realdriver.repository;

import android.content.Context;
import android.util.Log;

import com.endurancerc.realdriver.remote.FirebaseClient;
import com.endurancerc.realdriver.utils.DataModel;
import com.endurancerc.realdriver.utils.DataModelType;
import com.endurancerc.realdriver.utils.ErrorCallBack;
import com.endurancerc.realdriver.utils.NewEventCallBack;
import com.endurancerc.realdriver.utils.SuccessCallBack;
import com.endurancerc.realdriver.webrtc.MyPeerConnectionObserver;
import com.endurancerc.realdriver.webrtc.WebRTCClient;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.gson.Gson;

import org.webrtc.IceCandidate;
import org.webrtc.MediaStream;
import org.webrtc.PeerConnection;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceViewRenderer;

public class MainRepository implements WebRTCClient.Listener {

    public Listener listener;
    private final Gson gson = new Gson();
    private final FirebaseClient firebaseClient;

    private WebRTCClient webRTCClient;

    private String currentUsername;

    private SurfaceViewRenderer remoteView;
    private org.webrtc.MediaStream remoteStream;
    private SurfaceViewRenderer localView;

    private String target;

    private volatile int callGeneration = 0;

    private void updateCurrentUsername(String username) {
        this.currentUsername = username;
    }

    private MainRepository() {
        this.firebaseClient = new FirebaseClient();
    }

    private static MainRepository instance;
    public static MainRepository getInstance() {
        if (instance == null) {
            instance = new MainRepository();
        }
        return instance;
    }

    private PeerConnection.Observer buildObserver(int generation) {
        return new MyPeerConnectionObserver() {

            private boolean isStale() {
                return generation != callGeneration;
            }

            @Override
            public void onAddStream(MediaStream mediaStream) {
                super.onAddStream(mediaStream);
                if (isStale()) return;
                remoteStream = mediaStream;
                // Ensure audio track starts enabled (may have been left disabled)
                if (!mediaStream.audioTracks.isEmpty()) {
                    mediaStream.audioTracks.get(0).setEnabled(true);
                }
                try {
                    mediaStream.videoTracks.get(0).addSink(remoteView);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }

            @Override
            public void onConnectionChange(PeerConnection.PeerConnectionState newState) {
                Log.d("TAG", "onConnectionChange gen=" + generation + " current=" + callGeneration + " state=" + newState);
                super.onConnectionChange(newState);
                if (isStale()) {
                    Log.d("TAG", "onConnectionChange: ignoring stale callback");
                    return;
                }
                if (listener != null) listener.webrtcLog("PeerConn state: " + newState);
                if (newState == PeerConnection.PeerConnectionState.CONNECTED && listener != null) {
                    listener.webrtcLog("Peer connection established.");
                    listener.webrtcConnected();
                }
                if (newState == PeerConnection.PeerConnectionState.CLOSED ||
                        newState == PeerConnection.PeerConnectionState.FAILED) {
                    if (listener != null) {
                        listener.webrtcLog("Peer connection " + newState.toString().toLowerCase() + ".");
                        listener.webrtcClosed();
                    }
                }
            }

            @Override
            public void onIceConnectionChange(PeerConnection.IceConnectionState iceConnectionState) {
                Log.d("TAG", "onIceConnectionChange gen=" + generation + " current=" + callGeneration + " state=" + iceConnectionState);
                super.onIceConnectionChange(iceConnectionState);
                if (isStale()) return;
                if (iceConnectionState == PeerConnection.IceConnectionState.FAILED) {
                    if (listener != null) listener.webrtcClosed();
                }
            }

            @Override
            public void onIceCandidate(IceCandidate iceCandidate) {
                super.onIceCandidate(iceCandidate);
                if (isStale()) return;
                webRTCClient.sendIceCandidate(iceCandidate, target);
            }
        };
    }

    public void login(String username, Context context, SuccessCallBack callBack) {
        firebaseClient.login(username, () -> {
            updateCurrentUsername(username);
            callGeneration = 1;
            this.webRTCClient = new WebRTCClient(context, buildObserver(callGeneration), username);
            webRTCClient.listener = this;
            callBack.onSuccess();
        });
    }

    public void loginWithAuth(FirebaseUser user, String callsign, Context context, SuccessCallBack callBack) {
        firebaseClient.loginWithAuth(user, callsign, () -> {
            updateCurrentUsername(callsign);
            callGeneration = 1;
            this.webRTCClient = new WebRTCClient(context, buildObserver(callGeneration), callsign);
            webRTCClient.listener = this;
            callBack.onSuccess();
        });
    }

    public void saveCallsign(String callsign) {
        firebaseClient.saveCallsign(callsign);
    }

    public void startKeepalive(String email, String callsign) {
        firebaseClient.startKeepalive(email, callsign);
    }

    public void stopKeepalive() {
        firebaseClient.stopKeepalive();
    }

    public void loadCallsign(java.util.function.Consumer<String> callback) {
        firebaseClient.loadCallsign(callback);
    }

    public void logout() {
        firebaseClient.logout();
        FirebaseAuth.getInstance().signOut();
        currentUsername = null;
        if (webRTCClient != null) {
            webRTCClient.closeConnection();
        }
    }

    public void resetForNextCall() {
        try {
            if (listener != null) listener.webrtcLog("Resetting peer connection...");

            callGeneration++;
            final int newGen = callGeneration;

            if (webRTCClient != null) {
                webRTCClient.resetPeerConnection(buildObserver(newGen), localView);
                webRTCClient.listener = this;
            }

            if (listener != null) listener.webrtcLog("Reset complete (gen=" + newGen + ").");
        } catch (Exception e) {
            e.printStackTrace();
            if (listener != null) listener.webrtcLog("Reset error: " + e.getMessage());
        }
    }

    public void initLocalView(SurfaceViewRenderer view) {
        this.localView = view;
        if (webRTCClient != null) webRTCClient.initLocalSurfaceView(view);
    }

    public void startLocalStream() {
        if (webRTCClient != null) webRTCClient.startLocalVideoStreaming();
    }

    public void stopLocalStream() {
        if (webRTCClient != null) webRTCClient.stopLocalStream();
    }

    public void initRemoteView(SurfaceViewRenderer view) {
        if (webRTCClient != null) webRTCClient.initRemoteSurfaceView(view);
        this.remoteView = view;
    }

    public void startCall(String target) {
        PeerConnection pc = webRTCClient != null ? webRTCClient.getPeerConnection() : null;
        PeerConnection.PeerConnectionState state = pc != null ? pc.connectionState() : null;
        if (listener != null) listener.webrtcLog("startCall() target=" + target + " pc=" + state);

        // If the peer connection is closed or missing, reset it before calling
        if (pc == null || state == PeerConnection.PeerConnectionState.CLOSED
                || state == PeerConnection.PeerConnectionState.FAILED) {
            if (listener != null) listener.webrtcLog("PC not ready — resetting before call");
            callGeneration++;
            if (webRTCClient != null) {
                webRTCClient.resetPeerConnection(buildObserver(callGeneration), remoteView);
                webRTCClient.listener = this;
            }
        }
        webRTCClient.call(target);
    }

    public void switchCamera() { webRTCClient.switchCamera(); }
    public void stopRemoteAudio() {
        if (listener != null) listener.webrtcLog("StopAudio received — stream=" + (remoteStream != null ? "ok" : "null"));
        if (remoteStream == null || remoteStream.audioTracks.isEmpty()) {
            if (listener != null) listener.webrtcLog("StopAudio: no remote audio track available");
            return;
        }
        org.webrtc.AudioTrack track = remoteStream.audioTracks.get(0);
        if (listener != null) listener.webrtcLog("StopAudio: muting track enabled=" + track.enabled());
        track.setEnabled(false);
        // Re-enable after 500ms so ongoing voice comes back
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            track.setEnabled(true);
            if (listener != null) listener.webrtcLog("StopAudio: track re-enabled");
        }, 500);
    }
    public void toggleAudio(Boolean shouldBeMuted) { webRTCClient.toggleAudio(shouldBeMuted); }
    public void toggleVideo(Boolean shouldBeMuted) { webRTCClient.toggleVideo(shouldBeMuted); }

    public void sendCallRequest(String target, ErrorCallBack errorCallBack) {
        firebaseClient.sendMessageToOtherUser(
                new DataModel(target, currentUsername, null, DataModelType.StartCall), errorCallBack);
    }

    public void endCall() {
        firebaseClient.clearSendQueue();
        if (target != null && !target.isEmpty()) {
            firebaseClient.sendMessageToOtherUser(
                    new DataModel(target, currentUsername, null, DataModelType.EndCall), () -> {});
        }
        remoteStream = null;
        webRTCClient.closeConnection();
    }

    /** Close the peer connection immediately without sending an EndCall signal.
     *  Use when we already received EndCall from the remote side. */
    public void closeConnectionOnly() {
        firebaseClient.clearSendQueue();
        remoteStream = null;
        if (webRTCClient != null) webRTCClient.closeConnection();
    }

    public void clearLatestEvent() { firebaseClient.clearLatestEvent(); }
    public void resetListener() { firebaseClient.resetListener(); }

    public void rejectCall(String caller) {
        firebaseClient.sendMessageToOtherUser(
                new DataModel(caller, currentUsername, null, DataModelType.EndCall), () -> {});
    }

    public void subscribeForLatestEvent(NewEventCallBack callBack) {
        firebaseClient.observeIncomingLatestEvent(model -> {
            switch (model.getType()) {

                case Offer:
                    this.target = model.getSender();
                    if (listener != null) listener.webrtcLog("Offer received from: " + model.getSender());
                    String offerData = model.getData();
                    if (offerData != null && offerData.startsWith("{")) {
                        try {
                            org.json.JSONObject j = new org.json.JSONObject(offerData);
                            offerData = j.getString("sdp");
                        } catch (Exception ignored) {}
                    }
                    webRTCClient.onRemoteSessionReceived(new SessionDescription(
                            SessionDescription.Type.OFFER, offerData));
                    if (listener != null) listener.webrtcLog("Sending answer...");
                    webRTCClient.answer(model.getSender());
                    break;

                case Answer:
                    this.target = model.getSender();
                    if (listener != null) listener.webrtcLog("Answer received — negotiating...");
                    String answerData = model.getData();
                    if (answerData != null && answerData.startsWith("{")) {
                        try {
                            org.json.JSONObject aj = new org.json.JSONObject(answerData);
                            answerData = aj.getString("sdp");
                        } catch (Exception ignored) {}
                    }
                    webRTCClient.onRemoteSessionReceived(new SessionDescription(
                            SessionDescription.Type.ANSWER, answerData));
                    break;

                case IceCandidate:
                    try {
                        if (listener != null) listener.webrtcLog("ICE candidate from: " + model.getSender());
                        IceCandidate candidate = gson.fromJson(model.getData(), IceCandidate.class);
                        webRTCClient.addIceCandidate(candidate);
                    } catch (Exception e) {
                        e.printStackTrace();
                        if (listener != null) listener.webrtcLog("ICE error: " + e.getMessage());
                    }
                    break;

                case StartCall:
                    this.target = model.getSender();
                    callBack.onNewEventReceived(model);
                    break;

                case EndCall:
                    callBack.onNewEventReceived(model);
                    break;

                case Kicked:
                    callBack.onNewEventReceived(model);
                    break;

                case StopAudio:
                    // Only stop if a call is actually active (ignore stale signals)
                    if (remoteStream != null) {
                        stopRemoteAudio();
                    }
                    // Clear the node immediately so stale StopAudio doesn't fire on next call
                    firebaseClient.clearLatestEvent();
                    break;
            }
        });
    }

    @Override
    public void onTransferDataToOtherPeer(DataModel model) {
        firebaseClient.sendMessageToOtherUser(model, () -> {});
    }

    public interface Listener {
        void webrtcConnected();
        void webrtcClosed();
        void webrtcLog(String message);
    }
}
