package com.zez.app.util;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.zez.app.ChatActivity;
import com.zez.app.model.ChatConversation;
import com.zez.app.model.ChatMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class ChatNotificationManager {
    private static final String TAG = "ChatNotifManager";
    private static volatile ChatNotificationManager instance;

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private Thread realtimeWorkerThread;
    private volatile boolean isRunning = false;
    private volatile okhttp3.WebSocket notifyWebSocket;
    private volatile boolean notifyWebSocketConnected = false;
    private volatile String currentNotifyWsBaseUrl = null;
    private volatile okhttp3.OkHttpClient sharedWsClient;
    private final com.google.gson.Gson wsGson = new com.google.gson.GsonBuilder()
            .setFieldNamingPolicy(com.google.gson.FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .create();
    private volatile String notifyWsUserId = null;
    private volatile String activeBgCallId = null;
    private final Map<String, String> lastNotifiedMsgTimeMap = new ConcurrentHashMap<>();
    private final Set<String> seenLiveMessageIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private volatile String lastLiveSince = null;
    private volatile String lastAlarmsVersion = null;
    private volatile long lastPollSyncMs = 0L;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Context appContext;
    private volatile boolean failoverListenerRegistered = false;

    public interface OnChatsUpdateListener {
        void onChatsUpdated(List<ChatConversation> conversations);
    }

    public interface LiveMessageListener {
        void onMessagesReceived(List<ChatMessage> messages);
    }

    public interface LiveChatEventListener {
        void onTypingEvent(String conversationId, String senderId, boolean isTyping);
        void onChatStatusEvent(com.google.gson.JsonObject payload);
    }

    public interface InboxTypingListener {
        void onTypingEvent(String conversationId, String senderId, boolean isTyping);
    }

    public interface CallSignalListener {
        void onCallSignal(com.google.gson.JsonObject signal);
        default void onCallStatusUpdate(String callId, String status) {}
    }

    private OnChatsUpdateListener chatsUpdateListener;
    private volatile LiveMessageListener liveMessageListener;
    private volatile LiveChatEventListener liveChatEventListener;
    private volatile InboxTypingListener inboxTypingListener;
    private volatile CallSignalListener callSignalListener;

    private ChatNotificationManager() {}

    public static ChatNotificationManager getInstance() {
        if (instance == null) {
            synchronized (ChatNotificationManager.class) {
                if (instance == null) {
                    instance = new ChatNotificationManager();
                }
            }
        }
        return instance;
    }

    private final AtomicInteger wsCandidateOffset = new AtomicInteger(0);
    private final AtomicInteger wsConsecutiveFailures = new AtomicInteger(0);
    private volatile long pulseUnsupportedCooldownUntilMs = 0L;

    public synchronized void start(Context context) {
        if (context != null) {
            this.appContext = context.getApplicationContext();
        }
        boolean alreadyActive = isRunning && realtimeWorkerThread != null && realtimeWorkerThread.isAlive();
        isRunning = true;
        if (!alreadyActive) {
            ChatNotificationHelper.createNotificationChannel(appContext);
            ChatNotificationHelper.createCallNotificationChannel(appContext);
        }
        if (!failoverListenerRegistered) {
            failoverListenerRegistered = true;
            BackendFailoverManager.addListener(newUrl -> scheduler.execute(() -> {
                if (!isRunning || appContext == null) return;
                String desiredWs = BackendFailoverManager.getActiveWsUrl(appContext);
                if (notifyWebSocket == null || currentNotifyWsBaseUrl == null
                        || !desiredWs.equalsIgnoreCase(currentNotifyWsBaseUrl)) {
                    if (notifyWebSocket != null) {
                        try { notifyWebSocket.close(1000, "failover"); } catch (Exception ignored) {}
                        notifyWebSocket = null;
                        notifyWebSocketConnected = false;
                    }
                    connectNotifyWebSocket();
                }
            }));
        }
        connectNotifyWebSocket();
        startRealtimeListener();
        if (!alreadyActive) {
            Log.d(TAG, "Push-first notification manager started (idle polling disabled while WS connected)");
        }
    }

    private synchronized void connectNotifyWebSocket() {
        if (!isRunning || appContext == null || !ChatPreferencesHelper.isChatRegistered(appContext)) return;
        String userId = ChatPreferencesHelper.getUserId(appContext);
        if (userId == null) return;
        if (notifyWebSocket != null && userId.equals(notifyWsUserId)) return;

        if (notifyWebSocket != null) {
            try { notifyWebSocket.close(1000, "switch"); } catch (Exception ignored) {}
            notifyWebSocket = null;
            notifyWebSocketConnected = false;
        }
        notifyWsUserId = userId;
        List<String> wsCandidates = BackendFailoverManager.getWebSocketCandidateUrls(appContext);
        String baseUrl = wsCandidates.isEmpty()
                ? ChatApiClient.getBaseUrl(appContext)
                : wsCandidates.get(Math.abs(wsCandidateOffset.get()) % wsCandidates.size());
        currentNotifyWsBaseUrl = BackendFailoverManager.cleanUrl(baseUrl);
        String wsBase = baseUrl.startsWith("https://")
                ? "wss://" + baseUrl.substring(8)
                : (baseUrl.startsWith("http://") ? "ws://" + baseUrl.substring(7) : "ws://" + baseUrl);
        String wsUrl = wsBase + "/ws/notify?userId=" + android.net.Uri.encode(userId);

        okhttp3.OkHttpClient wsClient = getWsClient();

        okhttp3.Request req = ChatApiClient.authedBuilder(appContext, wsUrl).build();
        notifyWebSocket = wsClient.newWebSocket(req, new okhttp3.WebSocketListener() {
            @Override
            public void onOpen(okhttp3.WebSocket webSocket, okhttp3.Response response) {
                if (notifyWebSocket == webSocket) {
                    notifyWebSocketConnected = true;
                    wsConsecutiveFailures.set(0);
                    if (appContext != null) {
                        scheduler.execute(() -> {
                            checkIncomingCallsNow(appContext);
                            pollSync(appContext);
                        });
                    }
                }
            }

            @Override
            public void onMessage(okhttp3.WebSocket webSocket, String text) {
                try {
                    if ("pong".equals(text)) return;
                    com.google.gson.JsonObject obj = com.google.gson.JsonParser.parseString(text).getAsJsonObject();
                    String type = obj.has("type") ? obj.get("type").getAsString() : "";
                    if ("message".equals(type) && obj.has("message") && obj.get("message").isJsonObject()) {
                        ChatMessage msg = wsGson.fromJson(obj.getAsJsonObject("message"), ChatMessage.class);
                        if (msg != null) {
                            deliverLiveMessages(Collections.singletonList(msg));
                            if (chatsUpdateListener != null) {
                                scheduler.execute(() -> pollSync(appContext));
                            }
                        }
                    } else if ("typing".equals(type)) {
                        String convId = obj.has("conversation_id") && !obj.get("conversation_id").isJsonNull() ? obj.get("conversation_id").getAsString() : null;
                        String sId = obj.has("sender_id") && !obj.get("sender_id").isJsonNull() ? obj.get("sender_id").getAsString() : null;
                        boolean typing = obj.has("is_typing") && !obj.get("is_typing").isJsonNull() && obj.get("is_typing").getAsBoolean();
                        LiveChatEventListener cel = liveChatEventListener;
                        InboxTypingListener itl = inboxTypingListener;
                        if (convId != null && (cel != null || itl != null)) {
                            mainHandler.post(() -> {
                                LiveChatEventListener active = liveChatEventListener;
                                if (active != null) active.onTypingEvent(convId, sId, typing);
                                InboxTypingListener inboxActive = inboxTypingListener;
                                if (inboxActive != null) inboxActive.onTypingEvent(convId, sId, typing);
                            });
                        }
                    } else if ("chat_status".equals(type)) {
                        LiveChatEventListener cel = liveChatEventListener;
                        if (cel != null) {
                            mainHandler.post(() -> {
                                LiveChatEventListener active = liveChatEventListener;
                                if (active != null) active.onChatStatusEvent(obj);
                            });
                        }
                    } else if ("call_incoming".equals(type) && obj.has("call") && obj.get("call").isJsonObject()) {
                        com.google.gson.JsonObject c = obj.getAsJsonObject("call");
                        ChatApiClient.IncomingCallInfo info = parseIncomingCallJson(c);
                        if (info != null) {
                            activeBgCallId = info.id;
                            acknowledgeCallRinging(appContext, info.id, ChatPreferencesHelper.getUserId(appContext));
                            ChatNotificationHelper.showIncomingCallNotification(appContext, info);
                        }
                    } else if ("call_signal".equals(type)) {
                        CallSignalListener csl = callSignalListener;
                        if (csl != null) {
                            csl.onCallSignal(obj);
                        }
                    } else if ("call_status".equals(type)) {
                        String cid = obj.has("callId") && !obj.get("callId").isJsonNull()
                                ? obj.get("callId").getAsString()
                                : null;
                        String st = obj.has("status") && !obj.get("status").isJsonNull()
                                ? obj.get("status").getAsString()
                                : null;
                        CallSignalListener csl = callSignalListener;
                        if (csl != null && cid != null && st != null) {
                            csl.onCallStatusUpdate(cid, st);
                        }
                    } else if ("call_ended".equals(type)) {
                        String endedCallId = obj.has("callId") && !obj.get("callId").isJsonNull()
                                ? obj.get("callId").getAsString()
                                : null;
                        if (endedCallId != null) {
                            ChatNotificationHelper.clearHandledCall(endedCallId);
                        }
                        activeBgCallId = null;
                        ChatNotificationHelper.cancelIncomingCallNotification(appContext, endedCallId);
                    } else if ("routing_sync".equals(type) && obj.has("routing") && obj.get("routing").isJsonObject()) {
                        BackendFailoverManager.applyServerRoutingJson(appContext, obj.getAsJsonObject("routing"));
                    }
                } catch (Exception e) {
                    Log.w(TAG, "WS notify parse error: " + e.getMessage());
                }
            }

            @Override
            public void onClosed(okhttp3.WebSocket webSocket, int code, String reason) {
                if (notifyWebSocket == webSocket) {
                    notifyWebSocket = null;
                    notifyWebSocketConnected = false;
                }
                if (isRunning) {
                    int fails = wsConsecutiveFailures.incrementAndGet();
                    long delaySec = Math.min(15, 2L * fails);
                    scheduler.schedule(ChatNotificationManager.this::connectNotifyWebSocket, delaySec, TimeUnit.SECONDS);
                }
            }

            @Override
            public void onFailure(okhttp3.WebSocket webSocket, Throwable t, okhttp3.Response response) {
                if (notifyWebSocket == webSocket) {
                    notifyWebSocket = null;
                    notifyWebSocketConnected = false;
                }
                int fails = wsConsecutiveFailures.incrementAndGet();
                if (fails >= 2) {
                    wsCandidateOffset.incrementAndGet();
                }
                if (isRunning) {
                    long delaySec = Math.min(15, 2L * fails);
                    scheduler.schedule(ChatNotificationManager.this::connectNotifyWebSocket, delaySec, TimeUnit.SECONDS);
                }
            }
        });
    }

    private okhttp3.OkHttpClient getWsClient() {
        if (sharedWsClient == null) {
            synchronized (this) {
                if (sharedWsClient == null) {
                    sharedWsClient = ChatApiClient.getOkHttpClient().newBuilder()
                            .connectTimeout(8, TimeUnit.SECONDS)
                            .readTimeout(0, TimeUnit.SECONDS)
                            .pingInterval(20, TimeUnit.SECONDS)
                            .build();
                }
            }
        }
        return sharedWsClient;
    }

    public boolean isNotifyWebSocketConnected() {
        return notifyWebSocket != null && notifyWebSocketConnected;
    }

    public void ensureConnectedAsync(Context context) {
        if (context != null) {
            this.appContext = context.getApplicationContext();
        }
        scheduler.execute(() -> {
            if (!isRunning && appContext != null && ChatPreferencesHelper.isChatRegistered(appContext)) {
                start(appContext);
                return;
            }
            if (!isNotifyWebSocketConnected()) {
                connectNotifyWebSocket();
            }
            if (appContext != null) {
                checkIncomingCallsNow(appContext);
            }
        });
    }

    private ChatApiClient.IncomingCallInfo parseIncomingCallJson(com.google.gson.JsonObject ic) {
        if (ic == null || !ic.has("id") || ic.get("id").isJsonNull()) return null;
        ChatApiClient.IncomingCallInfo info = new ChatApiClient.IncomingCallInfo();
        info.id = ic.get("id").getAsString();
        info.callType = ic.has("callType") && !ic.get("callType").isJsonNull() ? ic.get("callType").getAsString() : "video";
        info.callerId = ic.has("callerId") && !ic.get("callerId").isJsonNull() ? ic.get("callerId").getAsString() : "";
        info.callerName = ic.has("callerName") && !ic.get("callerName").isJsonNull() ? ic.get("callerName").getAsString() : "Quacky Contact";
        info.callerAvatar = ic.has("callerAvatar") && !ic.get("callerAvatar").isJsonNull() ? ic.get("callerAvatar").getAsString() : null;
        info.callerPhone = ic.has("callerPhone") && !ic.get("callerPhone").isJsonNull() ? ic.get("callerPhone").getAsString() : null;
        return info;
    }

    private void deliverLiveMessages(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty() || appContext == null) return;
        List<ChatMessage> unseen = new ArrayList<>();
        synchronized (seenLiveMessageIds) {
            for (ChatMessage msg : messages) {
                if (msg == null) continue;
                String ts = msg.getCreatedAt();
                if (ts != null && !ts.isEmpty() && (lastLiveSince == null || ts.compareTo(lastLiveSince) > 0)) {
                    lastLiveSince = ts;
                    appContext.getSharedPreferences("zez_chat_notif_dedup", Context.MODE_PRIVATE)
                            .edit().putString("last_live_since_ts", lastLiveSince).apply();
                }
                String mid = msg.getId();
                String dedupKey = (mid != null && !mid.isEmpty())
                        ? mid
                        : ((msg.getConversationId() != null ? msg.getConversationId() : "") + "|" + (ts != null ? ts : "") + "|" + (msg.getSenderId() != null ? msg.getSenderId() : ""));
                if (!seenLiveMessageIds.contains(dedupKey)) {
                    seenLiveMessageIds.add(dedupKey);
                    while (seenLiveMessageIds.size() > 300) {
                        String oldest = seenLiveMessageIds.iterator().next();
                        seenLiveMessageIds.remove(oldest);
                    }
                    unseen.add(msg);
                }
            }
        }
        if (unseen.isEmpty()) return;

        Collections.sort(unseen, (a, b) -> {
            String ta = a.getCreatedAt() != null ? a.getCreatedAt() : "";
            String tb = b.getCreatedAt() != null ? b.getCreatedAt() : "";
            return ta.compareTo(tb);
        });
        final List<ChatMessage> deliveredBatch = unseen;
        LiveMessageListener activeListener = liveMessageListener;
        if (activeListener != null) {
            mainHandler.post(() -> {
                LiveMessageListener l = liveMessageListener;
                if (l != null) l.onMessagesReceived(deliveredBatch);
            });
        }
        for (ChatMessage msg : deliveredBatch) {
            String convId = msg.getConversationId();
            if (convId == null) continue;
            ChatNotificationHelper.showChatNotificationIfNew(
                    appContext,
                    convId,
                    msg.getId(),
                    msg.getSenderId(),
                    msg.getSenderName() != null ? msg.getSenderName() : "Chat",
                    msg.getSenderPhone() != null ? msg.getSenderPhone() : "",
                    msg.getMessageText(),
                    msg.getMediaType(),
                    msg.getCreatedAt()
            );
        }
    }

    public void checkIncomingCallsNow(Context context) {
        Context ctx = context != null ? context.getApplicationContext() : appContext;
        if (ctx == null || !ChatPreferencesHelper.isChatRegistered(ctx)) return;
        String userId = ChatPreferencesHelper.getUserId(ctx);
        if (userId == null) return;
        try {
            String url = ChatApiClient.getBaseUrl(ctx) + "/api/call/incoming?userId=" + android.net.Uri.encode(userId);
            okhttp3.Request req = ChatApiClient.authedBuilder(ctx, url).get().build();
            try (okhttp3.Response resp = ChatApiClient.getOkHttpClient().newCall(req).execute()) {
                if (resp.isSuccessful() && resp.body() != null) {
                    com.google.gson.JsonObject json = com.google.gson.JsonParser.parseString(resp.body().string()).getAsJsonObject();
                    if (json.has("hasIncomingCall") && json.get("hasIncomingCall").getAsBoolean()
                            && json.has("call") && json.get("call").isJsonObject()) {
                        ChatApiClient.IncomingCallInfo info = parseIncomingCallJson(json.getAsJsonObject("call"));
                        if (info != null) {
                            activeBgCallId = info.id;
                            acknowledgeCallRinging(ctx, info.id, userId);
                            ChatNotificationHelper.showIncomingCallNotification(ctx, info);
                        }
                    } else if (activeBgCallId != null) {
                        ChatNotificationHelper.clearHandledCall(activeBgCallId);
                        activeBgCallId = null;
                        ChatNotificationHelper.cancelIncomingCallNotification(ctx);
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private synchronized void startRealtimeListener() {
        if (realtimeWorkerThread != null && realtimeWorkerThread.isAlive()) return;
        if (lastLiveSince == null && appContext != null) {
            lastLiveSince = appContext.getSharedPreferences("zez_chat_notif_dedup", Context.MODE_PRIVATE)
                    .getString("last_live_since_ts", null);
        }
        realtimeWorkerThread = new Thread(() -> {
            Log.i(TAG, "Chat notification real-time push listener active");
            while (isRunning) {
                try {
                    if (appContext == null || !ChatPreferencesHelper.isChatRegistered(appContext)) {
                        Thread.sleep(3000);
                        continue;
                    }
                    String userId = ChatPreferencesHelper.getUserId(appContext);
                    if (userId == null) {
                        Thread.sleep(3000);
                        continue;
                    }
                    connectNotifyWebSocket();

                    // Push-First Gate: when /ws/notify is healthy, do ZERO idle HTTP polling.
                    if (isNotifyWebSocketConnected()) {
                        Thread.sleep(4000);
                        continue;
                    }

                    // Fallback Step 1: 25s long-poll on WS-capable Node host (not Cloudflare Workers).
                    long startedAt = System.currentTimeMillis();
                    ChatApiClient.LiveUpdateResult result = ChatApiClient.listenForLiveUpdatesSync(appContext, userId, lastLiveSince);
                    long elapsedMs = System.currentTimeMillis() - startedAt;

                    if (isNotifyWebSocketConnected()) {
                        continue;
                    }

                    if (result != null && result.hasIncomingCall && result.incomingCall != null) {
                        activeBgCallId = result.incomingCall.id;
                        ChatNotificationHelper.showIncomingCallNotification(appContext, result.incomingCall);
                    }
                    if (result != null && result.hasNew && result.messages != null && !result.messages.isEmpty()) {
                        int prevSize = seenLiveMessageIds.size();
                        deliverLiveMessages(result.messages);
                        long now = System.currentTimeMillis();
                        if (now - lastPollSyncMs >= 2500L) {
                            scheduler.execute(() -> pollSync(appContext));
                        }
                        if (seenLiveMessageIds.size() == prevSize && (result.incomingCall == null)) {
                            Thread.sleep(2500);
                        }
                    } else if (result != null && result.timeout && elapsedMs >= 8000L) {
                        // True Node long-poll held ~25s cleanly; pause briefly before next hold
                        Thread.sleep(1000);
                    } else {
                        // Fallback Step 2: 3-in-1 lightweight pulse check (calls + messages + alarms + backend route)
                        long nowMs = System.currentTimeMillis();
                        if (nowMs >= pulseUnsupportedCooldownUntilMs) {
                            ChatApiClient.PulseResult pulse = ChatApiClient.fetchPulseSync(appContext, userId, lastLiveSince);
                            if (pulse != null && pulse.endpointUnsupported) {
                                // Backend host not yet updated to #29; pause /pulse retries for 5 min and run calm fallback
                                pulseUnsupportedCooldownUntilMs = nowMs + 300_000L;
                                checkIncomingCallsNow(appContext);
                                pollSync(appContext);
                            } else if (pulse != null) {
                                if (pulse.hasIncomingCall) {
                                    checkIncomingCallsNow(appContext);
                                }
                                if (pulse.hasNewMessages) {
                                    pollSync(appContext);
                                }
                                if (pulse.alarmsVersion != null && !pulse.alarmsVersion.equals(lastAlarmsVersion)) {
                                    lastAlarmsVersion = pulse.alarmsVersion;
                                    try {
                                        AlarmHelper.syncWithBackend(appContext, null);
                                    } catch (Exception ignored) {}
                                }
                            }
                        } else {
                            checkIncomingCallsNow(appContext);
                            pollSync(appContext);
                        }
                        Thread.sleep(10_000L);
                    }
                } catch (InterruptedException ie) {
                    break;
                } catch (Exception e) {
                    try { Thread.sleep(2500); } catch (Exception ignored) {}
                }
            }
        }, "ChatRealtimeListener");
        realtimeWorkerThread.setDaemon(true);
        realtimeWorkerThread.start();
    }

    private void acknowledgeCallRinging(Context ctx, String callId, String userId) {
        if (ctx == null || callId == null || callId.isEmpty()) return;
        try {
            String url = ChatApiClient.getBaseUrl(ctx) + "/api/call/ringing";
            com.google.gson.JsonObject body = new com.google.gson.JsonObject();
            body.addProperty("callId", callId);
            if (userId != null) body.addProperty("userId", userId);
            okhttp3.Request req = ChatApiClient.authedBuilder(ctx, url)
                    .post(okhttp3.RequestBody.create(body.toString(), okhttp3.MediaType.parse("application/json; charset=utf-8")))
                    .build();
            ChatApiClient.getOkHttpClient().newCall(req).enqueue(new okhttp3.Callback() {
                @Override public void onFailure(okhttp3.Call call, java.io.IOException e) {}
                @Override public void onResponse(okhttp3.Call call, okhttp3.Response response) { response.close(); }
            });
        } catch (Exception ignored) {}
    }

    public synchronized void stop() {
        isRunning = false;
        notifyWebSocketConnected = false;
        if (notifyWebSocket != null) {
            try { notifyWebSocket.close(1000, "stop"); } catch (Exception ignored) {}
            notifyWebSocket = null;
        }
        notifyWsUserId = null;
        if (realtimeWorkerThread != null) {
            realtimeWorkerThread.interrupt();
            realtimeWorkerThread = null;
        }
        Log.d(TAG, "Chat & call notification background poller stopped");
    }

    public void setChatsUpdateListener(OnChatsUpdateListener listener) {
        this.chatsUpdateListener = listener;
    }

    public void setLiveMessageListener(LiveMessageListener listener) {
        this.liveMessageListener = listener;
    }

    public void setLiveChatEventListener(LiveChatEventListener listener) {
        this.liveChatEventListener = listener;
    }

    public void setInboxTypingListener(InboxTypingListener listener) {
        this.inboxTypingListener = listener;
    }

    public void setCallSignalListener(CallSignalListener listener) {
        this.callSignalListener = listener;
    }

    public void pollOnce(Context context) {
        if (context != null) {
            this.appContext = context.getApplicationContext();
        }
        scheduler.execute(this::pollConversationsForNotifications);
    }

    public void pollSync(Context context) {
        if (context != null) {
            this.appContext = context.getApplicationContext();
        }
        if (appContext == null) return;
        if (!ChatPreferencesHelper.isChatRegistered(appContext)) return;
        String userId = ChatPreferencesHelper.getUserId(appContext);
        if (userId == null) return;

        long now = System.currentTimeMillis();
        if (now - lastPollSyncMs < 1500L) return;
        lastPollSyncMs = now;

        try {
            List<ChatConversation> conversations = ChatApiClient.getConversationsSync(appContext, userId);
            if (conversations == null || conversations.isEmpty()) return;

            processConversationsForNotifications(conversations);

            if (chatsUpdateListener != null) {
                mainHandler.post(() -> {
                    if (chatsUpdateListener != null) {
                        chatsUpdateListener.onChatsUpdated(conversations);
                    }
                });
            }
        } catch (Exception e) {
            Log.w(TAG, "pollSync error: " + e.getMessage());
        }
    }

    private void processConversationsForNotifications(List<ChatConversation> conversations) {
        if (conversations == null || conversations.isEmpty() || appContext == null) return;

        for (ChatConversation conv : conversations) {
            int unread = conv.getUnreadCount();
            if (unread > 0) {
                String convId = conv.getConversationId();
                if (convId != null) {
                    ChatNotificationHelper.showChatNotificationIfNew(
                            appContext,
                            convId,
                            null,
                            conv.getOtherUserId(),
                            conv.getOtherUserName(),
                            conv.getOtherUserPhone(),
                            conv.getLastMessageText(),
                            null,
                            conv.getLastMessageTime()
                    );
                }
            }
        }
    }

    private void pollConversationsForNotifications() {
        if (appContext == null) return;

        if (!ChatPreferencesHelper.isChatRegistered(appContext)) return;
        String userId = ChatPreferencesHelper.getUserId(appContext);
        if (userId == null) return;

        try {
            ChatApiClient.getConversations(appContext, userId, new ChatApiClient.ChatCallback<List<ChatConversation>>() {
                @Override
                public void onSuccess(List<ChatConversation> conversations) {
                    if (conversations == null || conversations.isEmpty()) return;

                    processConversationsForNotifications(conversations);

                    if (chatsUpdateListener != null) {
                        mainHandler.post(() -> {
                            if (chatsUpdateListener != null) {
                                chatsUpdateListener.onChatsUpdated(conversations);
                            }
                        });
                    }
                }

                @Override
                public void onError(String errorMessage) {
                    // Silently ignore transient network drops during background polling
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "Exception during chat notification polling: " + e.getMessage());
        }
    }
}
