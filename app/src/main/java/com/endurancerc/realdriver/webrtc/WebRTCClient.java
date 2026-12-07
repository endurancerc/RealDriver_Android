package com.endurancerc.realdriver.webrtc;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.endurancerc.realdriver.BuildConfig;
import com.endurancerc.realdriver.utils.DataModel;
import com.endurancerc.realdriver.utils.DataModelType;
import com.google.gson.Gson;

import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.Camera2Enumerator;
import org.webrtc.CameraVideoCapturer;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.SurfaceViewRenderer;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;

import java.util.ArrayList;
import java.util.List;

public class WebRTCClient {

    private final Gson gson = new Gson();
    private final Context context;
    private final String username;
    private EglBase.Context eglBaseContext= EglBase.create().getEglBaseContext();
    private PeerConnectionFactory peerConnectionFactory;
    private PeerConnection peerConnection;
    private List<PeerConnection.IceServer> iceServer = new ArrayList<>();
    private CameraVideoCapturer videoCapturer;
    private VideoSource localVideoSource;
    private AudioSource localAudioSource;
    private String localTrackId = "local_track";
    private String localStreamId = "local_stream";
    private VideoTrack localVideoTrack;
    private AudioTrack localAudioTrack;
    private MediaStream localStream;
    private SurfaceViewRenderer localViewRef;
    private MediaConstraints mediaConstraints = new MediaConstraints();

    // ICE candidate queue: holds candidates that arrive before remote description is set
    private final List<IceCandidate> iceCandidateQueue = new ArrayList<>();
    private boolean remoteDescriptionSet = false;

    public Listener listener;

    public WebRTCClient(Context context, PeerConnection.Observer observer, String username) {
        this.context = context;
        this.username = username;
        initPeerConnectionFactory();
        peerConnectionFactory = createPeerConnectionFactory();
        // STUN servers — needed to generate srflx candidates and discover public IP
        iceServer.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
        iceServer.add(PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer());

        // TURN relay fallback (configured via local.properties -> BuildConfig)
        if (!BuildConfig.TURN_URL.isEmpty()) {
            iceServer.add(PeerConnection.IceServer.builder(BuildConfig.TURN_URL)
                    .setUsername(BuildConfig.TURN_USERNAME)
                    .setPassword(BuildConfig.TURN_PASSWORD)
                    .createIceServer());
        }

        peerConnection = createPeerConnection(observer);
        localVideoSource = peerConnectionFactory.createVideoSource(false);
        localAudioSource = peerConnectionFactory.createAudioSource(new MediaConstraints());
        mediaConstraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveVideo","true"));
    }

    //initializing peer connection section
    private void initPeerConnectionFactory() {
        PeerConnectionFactory.InitializationOptions options = PeerConnectionFactory.InitializationOptions.builder(context).setFieldTrials("WebRTC-H264HighProfile/Enabled/").setEnableInternalTracer(true).createInitializationOptions();
        PeerConnectionFactory.initialize(options);
    }

    private PeerConnectionFactory createPeerConnectionFactory() {
        PeerConnectionFactory.Options options = new PeerConnectionFactory.Options();
        options.disableEncryption = false;
        options.disableNetworkMonitor = false;
        return PeerConnectionFactory.builder()
                .setVideoEncoderFactory(new DefaultVideoEncoderFactory(eglBaseContext,true,true))
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(eglBaseContext))
                .setOptions(options).createPeerConnectionFactory();
    }

    private PeerConnection createPeerConnection(PeerConnection.Observer observer){
        return peerConnectionFactory.createPeerConnection(iceServer,observer);
    }

    //initilizing ui like surface view renderers

    public void initSurfaceViewRendere(SurfaceViewRenderer viewRenderer){
        viewRenderer.setEnableHardwareScaler(true);
        viewRenderer.setMirror(true);
        viewRenderer.init(eglBaseContext,null);
    }

    public void initLocalSurfaceView(SurfaceViewRenderer view){
        localViewRef = view;
        initSurfaceViewRendere(view);
    }

    public void startLocalVideoStreaming() {
        if (videoCapturer != null) {
            // Camera already running (e.g. config change) — just re-attach sink
            if (localVideoTrack != null) localVideoTrack.addSink(localViewRef);
            return;
        }
        SurfaceTextureHelper helper = SurfaceTextureHelper.create(
                Thread.currentThread().getName(), eglBaseContext
        );
        videoCapturer = getVideoCapturer();
        videoCapturer.initialize(helper, context, localVideoSource.getCapturerObserver());
        videoCapturer.startCapture(480, 360, 15);
        localVideoTrack = peerConnectionFactory.createVideoTrack(
                localTrackId + "_video", localVideoSource
        );
        localVideoTrack.addSink(localViewRef);
        localAudioTrack = peerConnectionFactory.createAudioTrack(localTrackId + "_audio", localAudioSource);
        localStream = peerConnectionFactory.createLocalMediaStream(localStreamId);
        localStream.addTrack(localVideoTrack);
        localStream.addTrack(localAudioTrack);
        try { peerConnection.addStream(localStream); } catch (Exception ignored) {}
    }

    private CameraVideoCapturer getVideoCapturer() {
        Camera2Enumerator enumerator = new Camera2Enumerator(context);

        String[] deviceNames = enumerator.getDeviceNames();

        for (String device: deviceNames){
            if (enumerator.isFrontFacing(device)){
                return enumerator.createCapturer(device,null);
            }
        }
        throw new IllegalStateException("front facing camera not found");
    }

    public void initRemoteSurfaceView(SurfaceViewRenderer view){
        initSurfaceViewRendere(view);
    }

    //negotiation section like call and answer
    public void call(String target){
        try{
            android.util.Log.d("WebRTCClient", "call() peerConnection=" + peerConnection
                + " localStream=" + localStream
                + " streamTracks=" + (localStream != null ? localStream.videoTracks.size() + "v/" + localStream.audioTracks.size() + "a" : "null"));
peerConnection.createOffer(new MySdpObserver(){
                @Override
                public void onCreateSuccess(SessionDescription sessionDescription) {
                    super.onCreateSuccess(sessionDescription);
                    android.util.Log.d("WebRTCClient", "Offer created, sdp length=" + sessionDescription.description.length());
                    peerConnection.setLocalDescription(new MySdpObserver(){
                        @Override
                        public void onSetSuccess() {
                            super.onSetSuccess();
                            android.util.Log.d("WebRTCClient", "Local description set, sending offer to " + target);
                            if (listener!=null){
                                // Append unique timestamp so every Offer has different SDP —
                                // prevents Firebase and web dedup from blocking repeat calls.
                                String uniqueSdp = sessionDescription.description
                                        + "a=x-call-ts:" + System.currentTimeMillis() + "\r\n";
                                listener.onTransferDataToOtherPeer(new DataModel(
                                        target,username,uniqueSdp, DataModelType.Offer
                                ));
                            }
                        }
                        @Override
                        public void onSetFailure(String s) {
                            super.onSetFailure(s);
                            android.util.Log.e("WebRTCClient", "setLocalDescription failed: " + s);
                        }
                    },sessionDescription);
                }
                @Override
                public void onCreateFailure(String s) {
                    super.onCreateFailure(s);
                    android.util.Log.e("WebRTCClient", "createOffer failed: " + s);
                }
            },mediaConstraints);
        }catch (Exception e){
            e.printStackTrace();
            android.util.Log.e("WebRTCClient", "call() exception: " + e.getMessage());
        }
    }

    public void answer(String target){
        try{
            peerConnection.createAnswer(new MySdpObserver(){
                @Override
                public void onCreateSuccess(SessionDescription sessionDescription) {
                    super.onCreateSuccess(sessionDescription);
                    peerConnection.setLocalDescription(new MySdpObserver(){
                        @Override
                        public void onSetSuccess() {
                            super.onSetSuccess();
                            //its time to transfer this sdp to other peer
                            if (listener!=null){
                                listener.onTransferDataToOtherPeer(new DataModel(
                                        target,username,sessionDescription.description, DataModelType.Answer
                                ));
                            }
                        }
                    },sessionDescription);
                }
            },mediaConstraints);
        }catch (Exception e){
            e.printStackTrace();
        }
    }

    public void onRemoteSessionReceived(SessionDescription sessionDescription){
        peerConnection.setRemoteDescription(new MySdpObserver(){
            @Override
            public void onSetSuccess() {
                super.onSetSuccess();
                remoteDescriptionSet = true;
                // Flush any ICE candidates that arrived before remote description was ready
                for (IceCandidate candidate : iceCandidateQueue) {
                    safeAddIceCandidate(candidate);
                }
                iceCandidateQueue.clear();
            }
        }, sessionDescription);
    }

    public void addIceCandidate(IceCandidate iceCandidate){
        if (remoteDescriptionSet) {
            safeAddIceCandidate(iceCandidate);
        } else {
            iceCandidateQueue.add(iceCandidate);
        }
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private void safeAddIceCandidate(IceCandidate candidate) {
        if (candidate.sdp == null || candidate.sdp.isEmpty()) {
            android.util.Log.w("WebRTCClient", "Skipping ICE candidate with null/empty sdp");
            return;
        }
        peerConnection.addIceCandidate(candidate);
    }

    public void sendIceCandidate(IceCandidate iceCandidate, String target){
        // Note: do NOT call addIceCandidate here — local ICE candidates are ours to send out,
        // not to add to our own peer connection (that would be adding ourselves as a remote).
        if (listener!=null){
            listener.onTransferDataToOtherPeer(new DataModel(
                    target,username,gson.toJson(iceCandidate),DataModelType.IceCandidate
            ));
        }
    }

    public void switchCamera() {
        videoCapturer.switchCamera(null);
    }

    public void toggleVideo(Boolean shouldBeMuted){
        localVideoTrack.setEnabled(shouldBeMuted);
    }

    public void toggleAudio(Boolean shouldBeMuted){
        localAudioTrack.setEnabled(shouldBeMuted);
    }



    /** Returns the current PeerConnection for state inspection. */
    public PeerConnection getPeerConnection() {
        return peerConnection;
    }

    public void stopLocalStream() {
        try {
            if (videoCapturer != null) {
                videoCapturer.stopCapture();
                videoCapturer.dispose();
                videoCapturer = null;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        if (localVideoTrack != null) {
            if (localViewRef != null) localVideoTrack.removeSink(localViewRef);
            localVideoTrack.dispose();
            localVideoTrack = null;
        }
        if (localAudioTrack != null) {
            localAudioTrack.dispose();
            localAudioTrack = null;
        }
        localStream = null;
    }

    public void closeConnection(){
        try{
            remoteDescriptionSet = false;
            iceCandidateQueue.clear();
            peerConnection.close();
        }catch (Exception e){
            e.printStackTrace();
        }
    }

    /** Resets for the next call — creates a fresh peer connection and
     *  re-adds the existing live media stream. Camera keeps running between calls. */
    public void resetPeerConnection(PeerConnection.Observer observer, SurfaceViewRenderer localView){
        // 1. Close old peer connection
        try {
            if (peerConnection != null) {
                peerConnection.close();
                peerConnection = null;
            }
        } catch (Exception e) { e.printStackTrace(); }

        remoteDescriptionSet = false;
        iceCandidateQueue.clear();

        // 2. Create fresh peer connection
        peerConnection = createPeerConnection(observer);

        // 3. Re-add the existing live stream — camera is still running
        if (localStream != null) {
            peerConnection.addStream(localStream);
        }
    }

    public interface Listener {
        void onTransferDataToOtherPeer(DataModel model);
    }
}