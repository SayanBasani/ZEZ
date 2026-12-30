package com.zez.app.util;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.Camera1Enumerator;
import org.webrtc.Camera2Enumerator;
import org.webrtc.CameraEnumerator;
import org.webrtc.CameraVideoCapturer;
import org.webrtc.DataChannel;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.MediaStreamTrack;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RTCStats;
import org.webrtc.RTCStatsReport;
import org.webrtc.RendererCommon;
import org.webrtc.RtpReceiver;
import org.webrtc.RtpTransceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.SurfaceViewRenderer;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;
import org.webrtc.audio.JavaAudioDeviceModule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Native Chromium WebRTC call transport for QuackyAndroid:
 * - Opus 48kHz audio + hardware/software AEC3 & Noise Suppression via JavaAudioDeviceModule
 * - Hardware-accelerated VP8 / H.264 30fps adaptive video via Camera2 + SurfaceViewRenderer
 * - Dual-channel signaling: instant push over /ws/notify + atomic HTTP catchup (/api/call/signals)
 * - Automatic ICE restart & graceful fallback signal for legacy pre-WebRTC APKs
 */
public class WebRtcCallEngine {
    private static final String TAG = "WebRtcCallEngine";

    public static final List<String> DEFAULT_STUN_URLS = Collections.unmodifiableList(Arrays.asList(
            "stun:stun.l.google.com:19302",
            "stun:stun1.l.google.com:19302",
            "stun:stun.cloudflare.com:3478"
    ));

    public static final class IceServerConfig {
        public final List<String> urls;
        public final String username;
        public final String credential;

        public IceServerConfig(List<String> urls, String username, String credential) {
            this.urls = urls;
            this.username = username;
            this.credential = credential;
        }
    }

    public static final class ParsedIceConfig {
        public final List<IceServerConfig> servers;
        public final boolean relayOnly;

        public ParsedIceConfig(List<IceServerConfig> servers, boolean relayOnly) {
            this.servers = servers;
            this.relayOnly = relayOnly;
        }
    }

    public interface WebRtcListener {
        void onWebRtcConnected(String summary);
        void onRemoteVideoTrackReceived();
        void onRemoteHangup(String reason);
        void onRemoteMediaState(boolean remoteMuted, boolean remoteCameraOn);
        void onStatsUpdated(String badgeText, int rttMs);
        void onFallbackToLegacyRequired(String reason);
    }

    public interface CameraFlipCallback {
        void onFlipped(boolean isFrontCamera);
    }

    private static final AtomicBoolean factoryInitialized = new AtomicBoolean(false);

    private final Context appContext;
    private final String callId;
    private final String userId;
    private final String peerId;
    private final boolean isCaller;
    private final boolean isVideo;
    private final WebRtcListener listener;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService rtcExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "QuackyWebRtcWorker");
        t.setPriority(Thread.MAX_PRIORITY);
        return t;
    });
    private final ScheduledExecutorService statsExecutor = Executors.newSingleThreadScheduledExecutor(r ->
            new Thread(r, "QuackyWebRtcStats"));
    private final OkHttpClient signalHttpClient;

    private volatile SurfaceViewRenderer localRenderer;
    private volatile SurfaceViewRenderer remoteRenderer;

    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean muted = new AtomicBoolean(false);
    private final AtomicBoolean cameraEnabled = new AtomicBoolean(true);
    private final AtomicBoolean isFrontCamera = new AtomicBoolean(true);
    private final AtomicBoolean remoteSignalSeen = new AtomicBoolean(false);
    private final AtomicBoolean rtcConnected = new AtomicBoolean(false);
    private final AtomicBoolean fallbackTriggered = new AtomicBoolean(false);
    private final AtomicInteger iceRestartAttempts = new AtomicInteger(0);
    private volatile boolean localRendererInit = false;
    private volatile boolean remoteRendererInit = false;
    private volatile boolean remoteDescSet = false;

    private final Set<String> processedSignalIds = Collections.synchronizedSet(new HashSet<>());
    private final List<IceCandidate> pendingRemoteIce = new ArrayList<>();

    private EglBase rootEglBase;
    private JavaAudioDeviceModule audioDeviceModule;
    private PeerConnectionFactory factory;
    private PeerConnection peerConnection;
    private AudioSource audioSource;
    private AudioTrack localAudioTrack;
    private SurfaceTextureHelper surfaceTextureHelper;
    private CameraVideoCapturer videoCapturer;
    private VideoSource videoSource;
    private VideoTrack localVideoTrack;
    private VideoTrack remoteVideoTrack;

    private Thread signalPollThread;

    public WebRtcCallEngine(Context context,
                            String callId,
                            String userId,
                            String peerId,
                            boolean isCaller,
                            boolean isVideo,
                            WebRtcListener listener) {
        this.appContext = context.getApplicationContext();
        this.callId = callId;
        this.userId = userId;
        this.peerId = peerId;
        this.isCaller = isCaller;
        this.isVideo = isVideo;
        this.listener = listener;
        this.cameraEnabled.set(isVideo);

        this.signalHttpClient = ChatApiClient.getOkHttpClient().newBuilder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .writeTimeout(4, TimeUnit.SECONDS)
                .build();
    }

    public static ParsedIceConfig parseIceConfigJson(@Nullable String rawJson) {
        List<IceServerConfig> servers = new ArrayList<>();
        Set<String> seenKeys = new LinkedHashSet<>();
        boolean relayOnly = false;

        if (rawJson != null && !rawJson.trim().isEmpty()) {
            try {
                JsonObject root = JsonParser.parseString(rawJson).getAsJsonObject();
                if (root.has("iceTransportPolicy") && !root.get("iceTransportPolicy").isJsonNull()) {
                    relayOnly = "relay".equalsIgnoreCase(root.get("iceTransportPolicy").getAsString());
                }
                if (root.has("iceServers") && root.get("iceServers").isJsonArray()) {
                    JsonArray arr = root.getAsJsonArray("iceServers");
                    for (JsonElement el : arr) {
                        if (!el.isJsonObject()) continue;
                        JsonObject obj = el.getAsJsonObject();
                        List<String> urls = new ArrayList<>();
                        if (obj.has("urls")) {
                            JsonElement uEl = obj.get("urls");
                            if (uEl.isJsonArray()) {
                                for (JsonElement item : uEl.getAsJsonArray()) {
                                    if (item.isJsonPrimitive()) {
                                        String u = item.getAsString().trim();
                                        if (isValidIceUri(u)) urls.add(u);
                                    }
                                }
                            } else if (uEl.isJsonPrimitive()) {
                                String u = uEl.getAsString().trim();
                                if (isValidIceUri(u)) urls.add(u);
                            }
                        } else if (obj.has("url") && obj.get("url").isJsonPrimitive()) {
                            String u = obj.get("url").getAsString().trim();
                            if (isValidIceUri(u)) urls.add(u);
                        }
                        if (urls.isEmpty()) continue;
                        String user = obj.has("username") && !obj.get("username").isJsonNull()
                                ? obj.get("username").getAsString() : null;
                        String cred = obj.has("credential") && !obj.get("credential").isJsonNull()
                                ? obj.get("credential").getAsString() : null;
                        String key = urls + "|" + (user != null ? user : "");
                        if (seenKeys.add(key)) {
                            servers.add(new IceServerConfig(urls, user, cred));
                        }
                    }
                }
            } catch (Exception ignored) {
                // Keep static parser JVM-unit-test safe (avoid android.util.Log)
            }
        }

        if (seenKeys.add(DEFAULT_STUN_URLS + "|")) {
            servers.add(new IceServerConfig(new ArrayList<>(DEFAULT_STUN_URLS), null, null));
        }
        return new ParsedIceConfig(servers, relayOnly);
    }

    public static boolean isValidIceUri(@Nullable String uri) {
        if (uri == null) return false;
        String lower = uri.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("stun:") || lower.startsWith("stuns:")
                || lower.startsWith("turn:") || lower.startsWith("turns:");
    }

    public static int[] chooseBestCaptureSize(List<int[]> candidateSizes) {
        int bestW = 640;
        int bestH = 480;
        long bestArea = 0;
        if (candidateSizes != null) {
            for (int[] wh : candidateSizes) {
                if (wh == null || wh.length < 2) continue;
                int w = wh[0];
                int h = wh[1];
                if (w <= 0 || h <= 0 || w > 1280 || h > 720) continue;
                long area = (long) w * h;
                if (area > bestArea) {
                    bestArea = area;
                    bestW = w;
                    bestH = h;
                }
            }
        }
        return new int[]{bestW, bestH};
    }

    private void safeRtcExec(Runnable task) {
        if (stopped.get() || rtcExecutor.isShutdown()) return;
        try {
            rtcExecutor.execute(() -> {
                if (!stopped.get()) task.run();
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }

    public void attachRenderers(@Nullable SurfaceViewRenderer local, @Nullable SurfaceViewRenderer remote) {
        this.localRenderer = local;
        this.remoteRenderer = remote;
    }

    public void start() {
        if (!started.compareAndSet(false, true) || stopped.get()) return;

        ChatNotificationManager.getInstance().setCallSignalListener(new ChatNotificationManager.CallSignalListener() {
            @Override
            public void onCallSignal(JsonObject signal) {
                handleIncomingSignalJson(signal);
            }

            @Override
            public void onCallStatusUpdate(String statusCallId, String status) {
                if (stopped.get() || statusCallId == null || !statusCallId.equals(callId)) return;
                if ("ended".equalsIgnoreCase(status) || "rejected".equalsIgnoreCase(status) || "missed".equalsIgnoreCase(status)) {
                    if (listener != null) mainHandler.post(() -> listener.onRemoteHangup(status));
                }
            }
        });

        rtcExecutor.execute(() -> {
            if (stopped.get()) return;
            try {
                ParsedIceConfig iceCfg = fetchIceConfigSync();
                if (stopped.get()) return;

                initFactoryAndMedia();
                if (stopped.get() || factory == null) {
                    triggerLegacyFallback("WebRTC media initialization unavailable");
                    return;
                }

                createPeerConnection(iceCfg);
                startSignalPollingThread();
                sendSignalAsync("webrtc_ready", buildReadyPayload());

                if (isCaller) {
                    createAndSendOffer(false);
                }

                mainHandler.postDelayed(() -> {
                    if (!stopped.get() && !remoteSignalSeen.get() && !rtcConnected.get()) {
                        triggerLegacyFallback("Peer using legacy relay");
                    }
                }, 7000L);
            } catch (Throwable t) {
                Log.e(TAG, "WebRTC startup failed: " + t.getMessage(), t);
                triggerLegacyFallback("WebRTC setup failed");
            }
        });
    }

    private JsonObject buildReadyPayload() {
        JsonObject p = new JsonObject();
        p.addProperty("protocol", "webrtc-v1");
        p.addProperty("isVideo", isVideo);
        return p;
    }

    private ParsedIceConfig fetchIceConfigSync() {
        try {
            String url = ChatApiClient.getBaseUrl(appContext) + "/api/call/ice-config";
            Request req = ChatApiClient.authedBuilder(appContext, url).get().build();
            try (Response resp = signalHttpClient.newCall(req).execute()) {
                if (resp.isSuccessful() && resp.body() != null) {
                    return parseIceConfigJson(resp.body().string());
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "ICE config fetch failed, using public STUN defaults: " + e.getMessage());
        }
        return parseIceConfigJson(null);
    }

    private void initFactoryAndMedia() {
        if (factoryInitialized.compareAndSet(false, true)) {
            PeerConnectionFactory.InitializationOptions initOptions =
                    PeerConnectionFactory.InitializationOptions.builder(appContext)
                            .setEnableInternalTracer(false)
                            .createInitializationOptions();
            PeerConnectionFactory.initialize(initOptions);
        }

        rootEglBase = EglBase.create();
        EglBase.Context eglCtx = rootEglBase.getEglBaseContext();

        initRenderersOnMainThread(eglCtx);

        audioDeviceModule = JavaAudioDeviceModule.builder(appContext)
                .setUseHardwareAcousticEchoCanceler(AcousticEchoCanceler.isAvailable())
                .setUseHardwareNoiseSuppressor(NoiseSuppressor.isAvailable())
                .setUseLowLatency(true)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .createAudioDeviceModule();

        DefaultVideoEncoderFactory encoderFactory = new DefaultVideoEncoderFactory(eglCtx, true, true);
        DefaultVideoDecoderFactory decoderFactory = new DefaultVideoDecoderFactory(eglCtx);

        factory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioDeviceModule)
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory();

        MediaConstraints audioConstraints = new MediaConstraints();
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googEchoCancellation", "true"));
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googAutoGainControl", "true"));
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googHighpassFilter", "true"));
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googNoiseSuppression", "true"));
        audioSource = factory.createAudioSource(audioConstraints);
        localAudioTrack = factory.createAudioTrack("quacky_audio_0", audioSource);
        if (localAudioTrack != null) {
            localAudioTrack.setEnabled(!muted.get());
        }

        if (isVideo && ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            setupVideoCapturer(eglCtx);
        }
    }

    private void initRenderersOnMainThread(EglBase.Context eglCtx) {
        final Object lock = new Object();
        final AtomicBoolean done = new AtomicBoolean(false);
        mainHandler.post(() -> {
            try {
                if (!stopped.get()) {
                    if (localRenderer != null && !localRendererInit) {
                        localRenderer.init(eglCtx, null);
                        localRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
                        localRenderer.setMirror(isFrontCamera.get());
                        localRenderer.setEnableHardwareScaler(true);
                        localRenderer.setZOrderMediaOverlay(true);
                        localRendererInit = true;
                    }
                    if (remoteRenderer != null && !remoteRendererInit) {
                        remoteRenderer.init(eglCtx, null);
                        remoteRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
                        remoteRenderer.setMirror(false);
                        remoteRenderer.setEnableHardwareScaler(true);
                        remoteRenderer.setZOrderMediaOverlay(false);
                        remoteRendererInit = true;
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "SurfaceViewRenderer init warning: " + t.getMessage());
            } finally {
                synchronized (lock) {
                    done.set(true);
                    lock.notifyAll();
                }
            }
        });
        synchronized (lock) {
            long deadline = System.currentTimeMillis() + 1500L;
            while (!done.get() && System.currentTimeMillis() < deadline) {
                try {
                    lock.wait(100L);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
        }
    }

    private void setupVideoCapturer(EglBase.Context eglCtx) {
        try {
            CameraEnumerator enumerator = Camera2Enumerator.isSupported(appContext)
                    ? new Camera2Enumerator(appContext)
                    : new Camera1Enumerator(true);

            String selectedName = null;
            for (String name : enumerator.getDeviceNames()) {
                if (enumerator.isFrontFacing(name)) {
                    selectedName = name;
                    break;
                }
            }
            if (selectedName == null) {
                for (String name : enumerator.getDeviceNames()) {
                    if (!enumerator.isFrontFacing(name)) {
                        selectedName = name;
                        isFrontCamera.set(false);
                        break;
                    }
                }
            }
            if (selectedName == null) return;

            videoCapturer = enumerator.createCapturer(selectedName, null);
            if (videoCapturer == null) return;

            List<int[]> supported = new ArrayList<>();
            try {
                List<org.webrtc.CameraEnumerationAndroid.CaptureFormat> fmts = enumerator.getSupportedFormats(selectedName);
                if (fmts != null) {
                    for (org.webrtc.CameraEnumerationAndroid.CaptureFormat f : fmts) {
                        supported.add(new int[]{f.width, f.height});
                    }
                }
            } catch (Throwable ignored) {}
            int[] targetSize = chooseBestCaptureSize(supported);

            surfaceTextureHelper = SurfaceTextureHelper.create("QuackyCaptureThread", eglCtx);
            videoSource = factory.createVideoSource(videoCapturer.isScreencast());
            videoCapturer.initialize(surfaceTextureHelper, appContext, videoSource.getCapturerObserver());
            videoCapturer.startCapture(targetSize[0], targetSize[1], 30);

            localVideoTrack = factory.createVideoTrack("quacky_video_0", videoSource);
            if (localVideoTrack != null) {
                localVideoTrack.setEnabled(cameraEnabled.get());
                if (localRenderer != null && localRendererInit) {
                    localVideoTrack.addSink(localRenderer);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "setupVideoCapturer unavailable: " + t.getMessage());
        }
    }

    private void createPeerConnection(ParsedIceConfig iceCfg) {
        List<PeerConnection.IceServer> rtcServers = new ArrayList<>();
        for (IceServerConfig cfg : iceCfg.servers) {
            PeerConnection.IceServer.Builder b = PeerConnection.IceServer.builder(cfg.urls);
            if (cfg.username != null) b.setUsername(cfg.username);
            if (cfg.credential != null) b.setPassword(cfg.credential);
            rtcServers.add(b.createIceServer());
        }

        PeerConnection.RTCConfiguration rtcConfig = new PeerConnection.RTCConfiguration(rtcServers);
        rtcConfig.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        rtcConfig.bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE;
        rtcConfig.rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE;
        rtcConfig.continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY;
        rtcConfig.iceCandidatePoolSize = 4;
        rtcConfig.iceTransportsType = iceCfg.relayOnly
                ? PeerConnection.IceTransportsType.RELAY
                : PeerConnection.IceTransportsType.ALL;

        peerConnection = factory.createPeerConnection(rtcConfig, new PeerConnection.Observer() {
            @Override
            public void onSignalingChange(PeerConnection.SignalingState signalingState) {}

            @Override
            public void onIceConnectionChange(PeerConnection.IceConnectionState iceConnectionState) {
                handleIceStateChange(iceConnectionState);
            }

            @Override
            public void onIceConnectionReceivingChange(boolean receiving) {}

            @Override
            public void onIceGatheringChange(PeerConnection.IceGatheringState iceGatheringState) {}

            @Override
            public void onIceCandidate(IceCandidate iceCandidate) {
                if (stopped.get() || iceCandidate == null) return;
                JsonObject p = new JsonObject();
                p.addProperty("candidate", iceCandidate.sdp);
                if (iceCandidate.sdpMid != null) p.addProperty("sdpMid", iceCandidate.sdpMid);
                p.addProperty("sdpMLineIndex", iceCandidate.sdpMLineIndex);
                sendSignalAsync("ice-candidate", p);
            }

            @Override
            public void onIceCandidatesRemoved(IceCandidate[] iceCandidates) {}

            @Override
            public void onAddStream(MediaStream mediaStream) {}

            @Override
            public void onRemoveStream(MediaStream mediaStream) {}

            @Override
            public void onDataChannel(DataChannel dataChannel) {}

            @Override
            public void onRenegotiationNeeded() {}

            @Override
            public void onTrack(RtpTransceiver transceiver) {
                if (stopped.get() || transceiver == null || transceiver.getReceiver() == null) return;
                MediaStreamTrack track = transceiver.getReceiver().track();
                if (track instanceof VideoTrack) {
                    attachRemoteVideoTrack((VideoTrack) track);
                }
            }

            @Override
            public void onAddTrack(RtpReceiver receiver, MediaStream[] mediaStreams) {
                if (stopped.get() || receiver == null) return;
                MediaStreamTrack track = receiver.track();
                if (track instanceof VideoTrack) {
                    attachRemoteVideoTrack((VideoTrack) track);
                }
            }
        });

        if (peerConnection == null) {
            throw new IllegalStateException("PeerConnectionFactory returned null PeerConnection");
        }

        List<String> streamIds = Collections.singletonList("quacky_stream");
        if (localAudioTrack != null) {
            peerConnection.addTrack(localAudioTrack, streamIds);
        } else {
            peerConnection.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
                    new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY));
        }

        if (isVideo) {
            if (localVideoTrack != null) {
                peerConnection.addTrack(localVideoTrack, streamIds);
            } else {
                peerConnection.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                        new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY));
            }
        }
    }

    private void attachRemoteVideoTrack(VideoTrack track) {
        safeRtcExec(() -> {
            if (stopped.get()) return;
            if (remoteVideoTrack != null && remoteRenderer != null) {
                try { remoteVideoTrack.removeSink(remoteRenderer); } catch (Exception ignored) {}
            }
            remoteVideoTrack = track;
            if (remoteRenderer != null && remoteRendererInit) {
                track.addSink(remoteRenderer);
            }
            if (listener != null) {
                mainHandler.post(listener::onRemoteVideoTrackReceived);
            }
        });
    }

    private void handleIceStateChange(PeerConnection.IceConnectionState state) {
        if (stopped.get()) return;
        if (state == PeerConnection.IceConnectionState.CONNECTED || state == PeerConnection.IceConnectionState.COMPLETED) {
            if (rtcConnected.compareAndSet(false, true)) {
                iceRestartAttempts.set(0);
                startStatsLoop();
                if (listener != null) {
                    String summary = isVideo ? "WebRTC · HD Video" : "WebRTC · Opus Audio";
                    mainHandler.post(() -> listener.onWebRtcConnected(summary));
                }
            }
        } else if (state == PeerConnection.IceConnectionState.FAILED) {
            if (isCaller && iceRestartAttempts.incrementAndGet() <= 2) {
                safeRtcExec(() -> {
                    if (!stopped.get() && peerConnection != null) {
                        peerConnection.restartIce();
                        createAndSendOffer(true);
                    }
                });
            } else {
                triggerLegacyFallback("ICE connection failed");
            }
        }
    }

    private void createAndSendOffer(boolean iceRestart) {
        if (stopped.get() || peerConnection == null) return;
        MediaConstraints sdpConstraints = new MediaConstraints();
        sdpConstraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"));
        sdpConstraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveVideo", isVideo ? "true" : "false"));
        if (iceRestart) {
            sdpConstraints.mandatory.add(new MediaConstraints.KeyValuePair("IceRestart", "true"));
        }
        peerConnection.createOffer(new SimpleSdpObserver() {
            @Override
            public void onCreateSuccess(SessionDescription sdp) {
                if (stopped.get() || peerConnection == null) return;
                peerConnection.setLocalDescription(new SimpleSdpObserver() {
                    @Override
                    public void onSetSuccess() {
                        JsonObject p = new JsonObject();
                        p.addProperty("type", "offer");
                        p.addProperty("sdp", sdp.description);
                        p.addProperty("isVideo", isVideo);
                        sendSignalAsync("offer", p);
                    }
                }, sdp);
            }
        }, sdpConstraints);
    }

    public void handleIncomingSignalJson(JsonObject sig) {
        if (stopped.get() || sig == null) return;
        String sigCallId = sig.has("callId") && !sig.get("callId").isJsonNull() ? sig.get("callId").getAsString() : null;
        if (sigCallId != null && !sigCallId.equals(callId)) return;

        if (sig.has("id") && !sig.get("id").isJsonNull()) {
            String key = sig.get("id").getAsString();
            if (!processedSignalIds.add(key)) return;
        }

        final String signalType = sig.has("signalType") && !sig.get("signalType").isJsonNull()
                ? sig.get("signalType").getAsString().toLowerCase(Locale.ROOT)
                : "";
        final JsonObject payload = sig.has("payload") && sig.get("payload").isJsonObject()
                ? sig.getAsJsonObject("payload")
                : new JsonObject();

        if ("webrtc_ready".equals(signalType) || "offer".equals(signalType)
                || "answer".equals(signalType) || "ice-candidate".equals(signalType) || "ice-batch".equals(signalType)) {
            remoteSignalSeen.set(true);
        }

        safeRtcExec(() -> processSignalOnRtcThread(signalType, payload));
    }

    private void processSignalOnRtcThread(String signalType, JsonObject payload) {
        if (stopped.get() || peerConnection == null) return;

        if ("webrtc_ready".equals(signalType)) {
            if (isCaller && !rtcConnected.get()
                    && peerConnection.signalingState() == PeerConnection.SignalingState.HAVE_LOCAL_OFFER
                    && peerConnection.getLocalDescription() != null) {
                JsonObject p = new JsonObject();
                p.addProperty("type", "offer");
                p.addProperty("sdp", peerConnection.getLocalDescription().description);
                p.addProperty("isVideo", isVideo);
                sendSignalAsync("offer", p);
            }
            return;
        }

        if ("media-state".equals(signalType)) {
            boolean rMuted = payload.has("muted") && payload.get("muted").getAsBoolean();
            boolean rCamOn = !payload.has("cameraOn") || payload.get("cameraOn").getAsBoolean();
            if (listener != null) {
                mainHandler.post(() -> listener.onRemoteMediaState(rMuted, rCamOn));
            }
            return;
        }

        if ("offer".equals(signalType) && payload.has("sdp")) {
            String sdpText = payload.get("sdp").getAsString();
            SessionDescription remoteOffer = new SessionDescription(SessionDescription.Type.OFFER, sdpText);
            peerConnection.setRemoteDescription(new SimpleSdpObserver() {
                @Override
                public void onSetSuccess() {
                    safeRtcExec(() -> {
                        remoteDescSet = true;
                        flushPendingIceOnRtcThread();
                        MediaConstraints ansConstraints = new MediaConstraints();
                        ansConstraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"));
                        ansConstraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveVideo", isVideo ? "true" : "false"));
                        if (peerConnection == null || stopped.get()) return;
                        peerConnection.createAnswer(new SimpleSdpObserver() {
                            @Override
                            public void onCreateSuccess(SessionDescription ans) {
                                if (peerConnection == null || stopped.get()) return;
                                peerConnection.setLocalDescription(new SimpleSdpObserver() {
                                    @Override
                                    public void onSetSuccess() {
                                        JsonObject p = new JsonObject();
                                        p.addProperty("type", "answer");
                                        p.addProperty("sdp", ans.description);
                                        sendSignalAsync("answer", p);
                                    }
                                }, ans);
                            }
                        }, ansConstraints);
                    });
                }
            }, remoteOffer);
            return;
        }

        if ("answer".equals(signalType) && payload.has("sdp")) {
            if (peerConnection.signalingState() != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) return;
            String sdpText = payload.get("sdp").getAsString();
            SessionDescription remoteAnswer = new SessionDescription(SessionDescription.Type.ANSWER, sdpText);
            peerConnection.setRemoteDescription(new SimpleSdpObserver() {
                @Override
                public void onSetSuccess() {
                    safeRtcExec(() -> {
                        remoteDescSet = true;
                        flushPendingIceOnRtcThread();
                    });
                }
            }, remoteAnswer);
            return;
        }

        if ("ice-candidate".equals(signalType) && payload.has("candidate")) {
            enqueueOrAddIce(payload);
            return;
        }

        if ("ice-batch".equals(signalType) && payload.has("candidates") && payload.get("candidates").isJsonArray()) {
            for (JsonElement el : payload.getAsJsonArray("candidates")) {
                if (el.isJsonObject()) enqueueOrAddIce(el.getAsJsonObject());
            }
        }
    }

    private void enqueueOrAddIce(JsonObject payload) {
        String candidate = payload.has("candidate") && !payload.get("candidate").isJsonNull()
                ? payload.get("candidate").getAsString() : null;
        if (candidate == null || candidate.isEmpty()) return;
        String sdpMid = payload.has("sdpMid") && !payload.get("sdpMid").isJsonNull()
                ? payload.get("sdpMid").getAsString() : "";
        int sdpMLineIndex = payload.has("sdpMLineIndex") && !payload.get("sdpMLineIndex").isJsonNull()
                ? payload.get("sdpMLineIndex").getAsInt() : 0;

        IceCandidate ice = new IceCandidate(sdpMid, sdpMLineIndex, candidate);
        if (!remoteDescSet || peerConnection == null) {
            pendingRemoteIce.add(ice);
        } else {
            peerConnection.addIceCandidate(ice);
        }
    }

    private void flushPendingIceOnRtcThread() {
        if (!remoteDescSet || peerConnection == null || pendingRemoteIce.isEmpty()) return;
        for (IceCandidate c : pendingRemoteIce) {
            peerConnection.addIceCandidate(c);
        }
        pendingRemoteIce.clear();
    }

    private void startSignalPollingThread() {
        signalPollThread = new Thread(() -> {
            while (!stopped.get()) {
                try {
                    String url = ChatApiClient.getBaseUrl(appContext) + "/api/call/signals?callId=" + Uri.encode(callId);
                    Request req = ChatApiClient.authedBuilder(appContext, url).get().build();
                    try (Response resp = signalHttpClient.newCall(req).execute()) {
                        if (resp.isSuccessful() && resp.body() != null) {
                            JsonObject json = JsonParser.parseString(resp.body().string()).getAsJsonObject();
                            if (json.has("signals") && json.get("signals").isJsonArray()) {
                                for (JsonElement el : json.getAsJsonArray("signals")) {
                                    if (el.isJsonObject()) {
                                        handleIncomingSignalJson(el.getAsJsonObject());
                                    }
                                }
                            }
                        }
                    }
                    Thread.sleep(rtcConnected.get() ? 3500L : 700L);
                } catch (InterruptedException ie) {
                    break;
                } catch (Exception ignored) {
                    try { Thread.sleep(1000L); } catch (Exception ignored2) { break; }
                }
            }
        }, "QuackyRtcSignalPoll");
        signalPollThread.setDaemon(true);
        signalPollThread.start();
    }

    private void sendSignalAsync(String signalType, JsonObject payload) {
        if (stopped.get() || callId == null || peerId == null) return;
        try {
            String url = ChatApiClient.getBaseUrl(appContext) + "/api/call/signal";
            JsonObject body = new JsonObject();
            body.addProperty("callId", callId);
            body.addProperty("senderId", userId);
            body.addProperty("targetId", peerId);
            body.addProperty("signalType", signalType);
            body.add("payload", payload != null ? payload : new JsonObject());

            RequestBody rb = RequestBody.create(body.toString(), MediaType.parse("application/json; charset=utf-8"));
            Request req = ChatApiClient.authedBuilder(appContext, url).post(rb).build();
            signalHttpClient.newCall(req).enqueue(new okhttp3.Callback() {
                @Override public void onFailure(okhttp3.Call call, java.io.IOException e) {}
                @Override public void onResponse(okhttp3.Call call, Response response) {
                    try { if (response.body() != null) response.body().close(); } catch (Exception ignored) {}
                }
            });
        } catch (Exception ignored) {}
    }

    private void startStatsLoop() {
        statsExecutor.scheduleAtFixedRate(() -> {
            if (stopped.get() || peerConnection == null) return;
            try {
                peerConnection.getStats(this::handleStatsReport);
            } catch (Exception ignored) {}
        }, 1500, 2000, TimeUnit.MILLISECONDS);
    }

    private void handleStatsReport(RTCStatsReport report) {
        if (stopped.get() || report == null || listener == null) return;
        int rttMs = -1;
        int fps = 0;
        int height = 0;
        boolean relay = false;

        Map<String, RTCStats> map = report.getStatsMap();
        for (RTCStats stat : map.values()) {
            String type = stat.getType();
            Map<String, Object> members = stat.getMembers();
            if ("candidate-pair".equals(type)) {
                Object nominated = members.get("nominated");
                if (Boolean.TRUE.equals(nominated) && members.get("currentRoundTripTime") instanceof Number) {
                    rttMs = (int) Math.round(((Number) members.get("currentRoundTripTime")).doubleValue() * 1000.0);
                }
            } else if ("local-candidate".equals(type)) {
                Object cType = members.get("candidateType");
                if ("relay".equals(cType)) relay = true;
            } else if ("inbound-rtp".equals(type) && "video".equals(members.get("kind"))) {
                if (members.get("framesPerSecond") instanceof Number) {
                    fps = ((Number) members.get("framesPerSecond")).intValue();
                }
                if (members.get("frameHeight") instanceof Number) {
                    height = ((Number) members.get("frameHeight")).intValue();
                }
            }
        }

        StringBuilder sb = new StringBuilder("WebRTC");
        if (isVideo && height > 0) sb.append(" · ").append(height).append("p");
        else if (!isVideo) sb.append(" · Opus");
        if (isVideo && fps > 0) sb.append(" · ").append(fps).append("fps");
        if (relay) sb.append(" · TURN");
        if (rttMs >= 0) sb.append(" · ").append(rttMs).append("ms");
        final String badge = sb.toString();
        final int finalRtt = Math.max(0, rttMs);
        mainHandler.post(() -> listener.onStatsUpdated(badge, finalRtt));
    }

    public void setMuted(boolean isMuted) {
        muted.set(isMuted);
        safeRtcExec(() -> {
            if (localAudioTrack != null) {
                localAudioTrack.setEnabled(!isMuted);
            }
        });
        sendMediaStateSignal();
    }

    public void setCameraEnabled(boolean enabled) {
        cameraEnabled.set(enabled);
        safeRtcExec(() -> {
            if (localVideoTrack != null) {
                localVideoTrack.setEnabled(enabled);
            }
        });
        sendMediaStateSignal();
    }

    public void sendMediaStateSignal() {
        JsonObject p = new JsonObject();
        p.addProperty("muted", muted.get());
        p.addProperty("cameraOn", cameraEnabled.get());
        sendSignalAsync("media-state", p);
    }

    public void switchCamera(@Nullable CameraFlipCallback cb) {
        safeRtcExec(() -> {
            if (stopped.get() || videoCapturer == null) return;
            videoCapturer.switchCamera(new CameraVideoCapturer.CameraSwitchHandler() {
                @Override
                public void onCameraSwitchDone(boolean isFront) {
                    isFrontCamera.set(isFront);
                    mainHandler.post(() -> {
                        if (localRenderer != null && localRendererInit) {
                            localRenderer.setMirror(isFront);
                        }
                        if (cb != null) cb.onFlipped(isFront);
                    });
                }

                @Override
                public void onCameraSwitchError(String errorDescription) {
                    Log.w(TAG, "Camera switch error: " + errorDescription);
                }
            });
        });
    }

    public void setRemoteScalingFit(boolean fitCenter) {
        mainHandler.post(() -> {
            if (remoteRenderer != null && remoteRendererInit) {
                remoteRenderer.setScalingType(fitCenter
                        ? RendererCommon.ScalingType.SCALE_ASPECT_FIT
                        : RendererCommon.ScalingType.SCALE_ASPECT_FILL);
            }
        });
    }

    public boolean isConnected() {
        return rtcConnected.get();
    }

    public void enableAudioIfPermitted() {
        // JavaAudioDeviceModule initializes capture on WebRTC start; if RECORD_AUDIO was granted late, restart audio
    }

    private void triggerLegacyFallback(String reason) {
        if (stopped.get() || rtcConnected.get() || !fallbackTriggered.compareAndSet(false, true)) return;
        Log.w(TAG, "Switching to legacy relay fallback: " + reason);
        if (listener != null) {
            mainHandler.post(() -> listener.onFallbackToLegacyRequired(reason));
        }
    }

    public void stop() {
        if (!stopped.compareAndSet(false, true)) return;
        mainHandler.removeCallbacksAndMessages(null);
        ChatNotificationManager.getInstance().setCallSignalListener(null);

        if (signalPollThread != null) {
            signalPollThread.interrupt();
            signalPollThread = null;
        }
        statsExecutor.shutdownNow();

        rtcExecutor.execute(() -> {
            try {
                if (localVideoTrack != null && localRenderer != null && localRendererInit) {
                    localVideoTrack.removeSink(localRenderer);
                }
            } catch (Exception ignored) {}
            try {
                if (remoteVideoTrack != null && remoteRenderer != null && remoteRendererInit) {
                    remoteVideoTrack.removeSink(remoteRenderer);
                }
            } catch (Exception ignored) {}
            try {
                if (videoCapturer != null) {
                    videoCapturer.stopCapture();
                    videoCapturer.dispose();
                    videoCapturer = null;
                }
            } catch (Exception ignored) {}
            try { if (surfaceTextureHelper != null) { surfaceTextureHelper.dispose(); surfaceTextureHelper = null; } } catch (Exception ignored) {}
            try { if (localVideoTrack != null) { localVideoTrack.dispose(); localVideoTrack = null; } } catch (Exception ignored) {}
            try { if (videoSource != null) { videoSource.dispose(); videoSource = null; } } catch (Exception ignored) {}
            try { if (localAudioTrack != null) { localAudioTrack.dispose(); localAudioTrack = null; } } catch (Exception ignored) {}
            try { if (audioSource != null) { audioSource.dispose(); audioSource = null; } } catch (Exception ignored) {}
            try {
                if (peerConnection != null) {
                    peerConnection.close();
                    peerConnection.dispose();
                    peerConnection = null;
                }
            } catch (Exception ignored) {}
            try { if (audioDeviceModule != null) { audioDeviceModule.release(); audioDeviceModule = null; } } catch (Exception ignored) {}
            try { if (factory != null) { factory.dispose(); factory = null; } } catch (Exception ignored) {}
            mainHandler.post(() -> {
                try { if (localRenderer != null && localRendererInit) { localRenderer.release(); localRendererInit = false; } } catch (Exception ignored) {}
                try { if (remoteRenderer != null && remoteRendererInit) { remoteRenderer.release(); remoteRendererInit = false; } } catch (Exception ignored) {}
                try { if (rootEglBase != null) { rootEglBase.release(); rootEglBase = null; } } catch (Exception ignored) {}
            });
        });
        rtcExecutor.shutdown();
    }

    private static class SimpleSdpObserver implements SdpObserver {
        @Override public void onCreateSuccess(SessionDescription sessionDescription) {}
        @Override public void onSetSuccess() {}
        @Override public void onCreateFailure(String s) { Log.w(TAG, "SDP create failure: " + s); }
        @Override public void onSetFailure(String s) { Log.w(TAG, "SDP set failure: " + s); }
    }
}
