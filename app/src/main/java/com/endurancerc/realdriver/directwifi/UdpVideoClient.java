package com.endurancerc.realdriver.directwifi;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Network;
import android.os.Build;
import android.util.Log;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.util.Arrays;

/**
 * Receives the 32 Servo Controller's UDP video stream and hands back decoded frames.
 *
 * <p>Wire format, as implemented by {@code sendFrameUdp()} in the
 * {@code 32_Servo_Controller_OV5640_UDP} firmware: we send a small "hello" datagram
 * to {@code UDP_VIDEO_PORT}; the controller records that sender's IP:port and streams
 * JPEG frames back to it. Each frame is fragmented across datagrams carrying an
 * 8-byte little-endian header — {@code u32 frameId, u16 fragCount, u16 fragIndex} —
 * followed by up to {@link #CHUNK} bytes of JPEG payload. A fragment's payload
 * belongs at byte offset {@code fragIndex * CHUNK} within the frame.
 *
 * <p>The hello doubles as a keepalive: the firmware stops streaming
 * {@code UDP_CLIENT_TIMEOUT_MS} (3 s) after the last one, so we re-send every
 * {@link #HELLO_MS}.
 *
 * <p>The socket is bound to the controller's Wi-Fi {@link Network} so it reaches
 * 192.168.4.1 even while the phone keeps cellular as its default route. This is why
 * the receiver lives in Java rather than a WebView: {@code bindProcessToNetwork}
 * does not reliably reach WebView's out-of-process network stack, but
 * {@link Network#bindSocket(DatagramSocket)} binds this socket explicitly.
 *
 * <p>UDP has no retransmission, so an incomplete frame is simply discarded when the
 * next frameId starts arriving — a dropped fragment costs one frame, never a stall.
 */
public class UdpVideoClient {

    /** Called on the receiver thread, not the UI thread. */
    public interface Listener {
        void onFrame(Bitmap frame);
    }

    private static final String TAG = "UdpVideoClient";

    /** Must match the firmware's UDP_CHUNK. */
    private static final int CHUNK             = 1400;
    private static final int HEADER            = 8;
    /** Firmware drops us after 3000 ms without a hello. */
    private static final int HELLO_MS          = 1000;
    private static final int SOCKET_TIMEOUT_MS = 400;
    /** 512 * 1400 = 716 KB, far above any JPEG this camera produces. */
    private static final int MAX_FRAGS         = 512;
    private static final int RCV_BUF_BYTES     = 256 * 1024;

    private final Network  network;
    private final String   host;
    private final int      port;
    private final Listener listener;

    private volatile boolean running = false;
    private volatile long framesDecoded = 0;
    private volatile long framesDropped = 0;
    private Thread worker;
    private DatagramSocket socket;

    public UdpVideoClient(Network network, String host, int port, Listener listener) {
        this.network  = network;
        this.host     = host;
        this.port     = port;
        this.listener = listener;
    }

    public void start() {
        if (running) return;
        running = true;
        worker = new Thread(this::loop, "UdpVideoClient");
        worker.start();
    }

    public void close() {
        running = false;
        // Unblocks a socket sitting in receive() immediately, rather than waiting
        // out the timeout.
        DatagramSocket s = socket;
        if (s != null) s.close();
        if (worker != null) worker.interrupt();
    }

    public long getFramesDecoded() { return framesDecoded; }
    public long getFramesDropped() { return framesDropped; }

    private void loop() {
        byte[]  assembly = null;
        boolean[] seen   = new boolean[MAX_FRAGS];
        long curFrame  = -1;    // frame currently being reassembled
        long doneFrame = -1;    // last frame completed, so trailing dupes are ignored
        int  need = 0, have = 0, totalLen = 0;

        try {
            socket = new DatagramSocket();
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);
            try {
                socket.setReceiveBufferSize(RCV_BUF_BYTES);
            } catch (Exception ignored) {
                // Best-effort: a small default buffer only costs dropped fragments.
            }
            if (network != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                network.bindSocket(socket);
            }

            InetAddress addr = InetAddress.getByName(host);
            byte[] rx = new byte[CHUNK + HEADER + 64];
            DatagramPacket pkt = new DatagramPacket(rx, rx.length);
            long lastHello = 0;

            Log.i(TAG, "listening for UDP video from " + host + ":" + port);

            while (running) {
                long now = System.currentTimeMillis();
                if (now - lastHello >= HELLO_MS) {
                    sendHello(addr);
                    lastHello = now;
                }

                pkt.setData(rx, 0, rx.length);
                try {
                    socket.receive(pkt);
                } catch (SocketTimeoutException e) {
                    continue;                     // no frames yet — re-hello and wait
                }

                int len = pkt.getLength();
                if (len < HEADER) continue;

                long frameId = (rx[0] & 0xFFL)
                             | ((rx[1] & 0xFFL) << 8)
                             | ((rx[2] & 0xFFL) << 16)
                             | ((rx[3] & 0xFFL) << 24);
                int fragCount = (rx[4] & 0xFF) | ((rx[5] & 0xFF) << 8);
                int fragIndex = (rx[6] & 0xFF) | ((rx[7] & 0xFF) << 8);
                int payload   = len - HEADER;

                if (fragCount <= 0 || fragCount > MAX_FRAGS) continue;
                if (fragIndex >= fragCount) continue;
                if (frameId == doneFrame) continue;       // late duplicate

                if (frameId != curFrame) {
                    // A new frame started before the previous one completed: the
                    // missing fragments are never coming back.
                    if (curFrame != -1 && have < need) framesDropped++;
                    curFrame = frameId;
                    need = fragCount;
                    have = 0;
                    totalLen = 0;
                    int cap = fragCount * CHUNK;
                    if (assembly == null || assembly.length < cap) assembly = new byte[cap];
                    Arrays.fill(seen, 0, fragCount, false);
                }

                if (seen[fragIndex]) continue;
                seen[fragIndex] = true;
                System.arraycopy(rx, HEADER, assembly, fragIndex * CHUNK, payload);
                int end = fragIndex * CHUNK + payload;
                if (end > totalLen) totalLen = end;
                have++;

                if (have == need) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    // RGB_565 halves the bitmap footprint; JPEG has no alpha anyway.
                    o.inPreferredConfig = Bitmap.Config.RGB_565;
                    Bitmap bmp = BitmapFactory.decodeByteArray(assembly, 0, totalLen, o);
                    if (bmp != null) {
                        framesDecoded++;
                        listener.onFrame(bmp);
                    } else {
                        framesDropped++;          // truncated or corrupt JPEG
                    }
                    doneFrame = frameId;
                    curFrame  = -1;
                    need = have = 0;
                }
            }
        } catch (Exception e) {
            if (running) Log.w(TAG, "receiver stopped: " + e);
        } finally {
            DatagramSocket s = socket;
            if (s != null) s.close();
            socket = null;
        }
    }

    /** Contents are irrelevant — the firmware discards the payload and just
     *  registers the sender's address. */
    private void sendHello(InetAddress addr) {
        try {
            byte[] hello = "HELLO".getBytes("US-ASCII");
            socket.send(new DatagramPacket(hello, hello.length, addr, port));
        } catch (Exception e) {
            Log.w(TAG, "hello failed: " + e.getMessage());
        }
    }
}
