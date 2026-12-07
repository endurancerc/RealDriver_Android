package com.endurancerc.realdriver.remote;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import com.endurancerc.realdriver.utils.DataModel;
import com.endurancerc.realdriver.utils.ErrorCallBack;
import com.endurancerc.realdriver.utils.NewEventCallBack;
import com.endurancerc.realdriver.utils.SuccessCallBack;
import com.google.firebase.auth.FirebaseUser;
import java.util.HashMap;
import java.util.Timer;
import java.util.TimerTask;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.google.gson.Gson;

import java.util.LinkedList;
import java.util.Objects;
import java.util.Queue;

public class FirebaseClient {

    private final Gson gson = new Gson();
    private final DatabaseReference dbRef = FirebaseDatabase.getInstance().getReference();
    private String currentUsername;
    private String currentEmail;
    private static final String LATEST_EVENT_FIELD_NAME = "latest_event";
    private Timer keepaliveTimer;
    private ValueEventListener connectedListener;

    // ── Outgoing message queue ──────────────────────────────────────────────
    private static final long SEND_INTERVAL_MS = 150;
    private final Queue<QueuedMessage> sendQueue = new LinkedList<>();
    private boolean sendTimerRunning = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static class QueuedMessage {
        final DataModel dataModel;
        final ErrorCallBack errorCallBack;
        QueuedMessage(DataModel d, ErrorCallBack e) { dataModel = d; errorCallBack = e; }
    }

    public void login(String username, SuccessCallBack callBack) {
        dbRef.child(username).setValue(username).addOnCompleteListener(task -> {
            currentUsername = username;
            callBack.onSuccess();
        });
    }

    /** Login via Firebase Auth — writes presence node with email so other clients see us */
    public void loginWithAuth(FirebaseUser user, String callsign, SuccessCallBack callBack) {
        currentUsername = callsign;
        // Write signalling node
        dbRef.child(callsign).setValue(callsign);
        // Load callsign from persistent /users node (survives logout)
        dbRef.child("users").child(callsign).child("callsign")
            .addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(@androidx.annotation.NonNull DataSnapshot snapshot) {
                    String savedCs = snapshot.getValue(String.class);
                    HashMap<String, Object> presence = new HashMap<>();
                    presence.put("email", user.getEmail());
                    presence.put("online", true);
                    presence.put("callsign", savedCs != null ? savedCs : "");
                    dbRef.child("presence").child(callsign).setValue(presence)
                        .addOnCompleteListener(task -> {
                            dbRef.child("presence").child(callsign).onDisconnect().removeValue();
                            callBack.onSuccess();
                        });
                }
                @Override
                public void onCancelled(@androidx.annotation.NonNull DatabaseError error) {
                    HashMap<String, Object> presence = new HashMap<>();
                    presence.put("email", user.getEmail());
                    presence.put("online", true);
                    presence.put("callsign", "");
                    dbRef.child("presence").child(callsign).setValue(presence)
                        .addOnCompleteListener(task -> {
                            dbRef.child("presence").child(callsign).onDisconnect().removeValue();
                            callBack.onSuccess();
                        });
                }
            });
    }

    /** Start connection monitor and keepalive after login */
    public void startKeepalive(String email, String callsign) {
        currentEmail = email;
        // Monitor .info/connected — re-register onDisconnect and rewrite presence on reconnect
        if (connectedListener != null) {
            dbRef.getRoot().child(".info/connected").removeEventListener(connectedListener);
        }
        connectedListener = new ValueEventListener() {
            @Override
            public void onDataChange(@androidx.annotation.NonNull DataSnapshot snapshot) {
                Boolean connected = snapshot.getValue(Boolean.class);
                if (connected == null || !connected || currentUsername == null) return;
                // Re-register onDisconnect (must be done after every reconnect)
                dbRef.child("presence").child(currentUsername).onDisconnect().removeValue();
                // Rewrite presence so others can see us again
                HashMap<String, Object> presence = new HashMap<>();
                presence.put("email", email);
                presence.put("online", true);
                // Load current callsign to include it
                dbRef.child("users").child(currentUsername).child("callsign")
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(@androidx.annotation.NonNull DataSnapshot cs) {
                            String savedCs = cs.getValue(String.class);
                            presence.put("callsign", savedCs != null ? savedCs : "");
                            dbRef.child("presence").child(currentUsername).setValue(presence);
                        }
                        @Override
                        public void onCancelled(@androidx.annotation.NonNull DatabaseError e) {
                            dbRef.child("presence").child(currentUsername).setValue(presence);
                        }
                    });
            }
            @Override
            public void onCancelled(@androidx.annotation.NonNull DatabaseError error) {}
        };
        dbRef.getRoot().child(".info/connected").addValueEventListener(connectedListener);

        // Keepalive — rewrite full presence every 90 seconds to prevent Firebase idle timeout
        // and to restore the node if onDisconnect().removeValue() deleted it during a brief drop.
        stopKeepalive();
        keepaliveTimer = new Timer("presence-keepalive", true);
        keepaliveTimer.scheduleAtFixedRate(new TimerTask() {
            @Override public void run() {
                if (currentUsername == null || currentEmail == null) return;
                dbRef.child("users").child(currentUsername).child("callsign")
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(@androidx.annotation.NonNull DataSnapshot cs) {
                            String savedCs = cs.getValue(String.class);
                            HashMap<String, Object> presence = new HashMap<>();
                            presence.put("email", currentEmail);
                            presence.put("online", true);
                            presence.put("callsign", savedCs != null ? savedCs : "");
                            dbRef.child("presence").child(currentUsername).setValue(presence);
                        }
                        @Override
                        public void onCancelled(@androidx.annotation.NonNull DatabaseError e) {
                            HashMap<String, Object> presence = new HashMap<>();
                            presence.put("email", currentEmail);
                            presence.put("online", true);
                            presence.put("callsign", "");
                            dbRef.child("presence").child(currentUsername).setValue(presence);
                        }
                    });
            }
        }, 90000, 90000);
    }

    public void stopKeepalive() {
        if (keepaliveTimer != null) {
            keepaliveTimer.cancel();
            keepaliveTimer = null;
        }
        if (connectedListener != null) {
            dbRef.getRoot().child(".info/connected").removeEventListener(connectedListener);
            connectedListener = null;
        }
    }

    /** Save callsign to persistent /users node and live /presence node */
    public void saveCallsign(String callsign) {
        if (currentUsername == null) return;
        // Persist across logouts
        dbRef.child("users").child(currentUsername).child("callsign").setValue(callsign);
        // Update live presence so others see it immediately
        dbRef.child("presence").child(currentUsername).child("callsign").setValue(callsign);
    }

    /** Load user's saved callsign from persistent /users node */
    public void loadCallsign(java.util.function.Consumer<String> callback) {
        if (currentUsername == null) { callback.accept(""); return; }
        dbRef.child("users").child(currentUsername).child("callsign")
            .addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(@androidx.annotation.NonNull DataSnapshot snapshot) {
                    String val = snapshot.getValue(String.class);
                    callback.accept(val != null ? val : "");
                }
                @Override
                public void onCancelled(@androidx.annotation.NonNull DatabaseError error) {
                    callback.accept("");
                }
            });
    }

    /** Remove presence node on logout */
    public void logout() {
        stopKeepalive();
        if (currentUsername != null) {
            dbRef.child("presence").child(currentUsername).removeValue();
            dbRef.child(currentUsername).removeValue();
        }
        currentEmail = null;
    }

    public void sendMessageToOtherUser(DataModel dataModel, ErrorCallBack errorCallBack) {
        sendQueue.add(new QueuedMessage(dataModel, errorCallBack));
        if (!sendTimerRunning) {
            pumpSendQueue();
        }
    }

    /** Discard any outgoing messages that haven't been sent yet. */
    public void clearSendQueue() {
        sendQueue.clear();
    }

    private void pumpSendQueue() {
        if (sendQueue.isEmpty()) {
            sendTimerRunning = false;
            return;
        }
        sendTimerRunning = true;
        QueuedMessage msg = sendQueue.poll();
        if (msg == null) { sendTimerRunning = false; return; }

        // Write directly to the target's latest_event — no existence check needed.
        // The old approach read the entire DB root to check existence, which was
        // slow and unreliable after the first call (large root, race conditions).
        // Writing directly is safe: if the target isn't logged in the write simply
        // sits there harmlessly; the StartCall error callback path handles that case.
        String payload = "{\"ts\":" + System.currentTimeMillis()
                + ",\"data\":" + gson.toJson(msg.dataModel) + "}";
        DatabaseReference ref = dbRef.child(msg.dataModel.getTarget()).child(LATEST_EVENT_FIELD_NAME);

        // Delete-then-write ensures the receiving listener always sees a null→value
        // transition, so Firebase fires the callback even if the previous value was
        // identical (e.g. two consecutive StartCall signals with the same sender).
        ref.removeValue().addOnCompleteListener(task -> {
            ref.setValue(payload).addOnCompleteListener(writeTask -> {
                if (!writeTask.isSuccessful() && msg.errorCallBack != null) {
                    msg.errorCallBack.onError();
                }
            });
        });

        // Schedule the next message after the interval
        mainHandler.postDelayed(this::pumpSendQueue, SEND_INTERVAL_MS);
    }

    public void clearLatestEvent() {
        lastProcessedSignal = null;
        dbRef.child(currentUsername).child(LATEST_EVENT_FIELD_NAME).removeValue();
    }

    // Stored so we can remove it cleanly on reset
    private ValueEventListener latestEventListener;
    private NewEventCallBack latestEventCallBack;
    // Tracks the last signal JSON we processed so we never handle the same one twice
    private String lastProcessedSignal = null;

    public void observeIncomingLatestEvent(NewEventCallBack callBack) {
        this.latestEventCallBack = callBack;
        lastProcessedSignal = null;
        attachListener();
    }

    private void attachListener() {
        if (latestEventCallBack == null) return;
        // Detach any existing listener first
        if (latestEventListener != null) {
            dbRef.child(currentUsername).child(LATEST_EVENT_FIELD_NAME)
                    .removeEventListener(latestEventListener);
            latestEventListener = null;
        }
        latestEventListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                try {
                    String raw = Objects.requireNonNull(snapshot.getValue()).toString();
                    // Ignore if this is the same signal we already processed
                    if (raw.equals(lastProcessedSignal)) return;
                    lastProcessedSignal = raw;
                    // Unwrap {ts, data} envelope if present
                    String data = raw;
                    if (raw.startsWith("{") && raw.contains("\"data\"")) {
                        try {
                            org.json.JSONObject wrapper = new org.json.JSONObject(raw);
                            if (wrapper.has("data") && !wrapper.isNull("data")) {
                                data = wrapper.getJSONObject("data").toString();
                            }
                        } catch (Exception ignored) {}
                    }
                    DataModel dataModel = gson.fromJson(data, DataModel.class);
                    latestEventCallBack.onNewEventReceived(dataModel);
                } catch (Exception e) {
                    // null value or parse error — ignore
                }
            }
            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        dbRef.child(currentUsername).child(LATEST_EVENT_FIELD_NAME)
                .addValueEventListener(latestEventListener);
    }

    /** Detach listener, clear node, reset dedup, reattach fresh. */
    public void resetListener() {
        // 1. Detach immediately so nothing fires during reset
        if (latestEventListener != null) {
            dbRef.child(currentUsername).child(LATEST_EVENT_FIELD_NAME)
                    .removeEventListener(latestEventListener);
            latestEventListener = null;
        }
        // 2. Reset dedup so fresh signals are not blocked
        lastProcessedSignal = null;
        // 3. Clear the stale node value
        dbRef.child(currentUsername).child(LATEST_EVENT_FIELD_NAME).removeValue()
            .addOnCompleteListener(task -> {
                // 4. Only reattach AFTER the remove completes — guarantees the node
                //    is empty when the listener fires its first onDataChange
                attachListener();
            });
    }
}
