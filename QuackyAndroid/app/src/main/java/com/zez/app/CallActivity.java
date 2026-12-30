package com.zez.app;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.AudioManager;
import android.media.Image;
import android.media.ImageReader;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zez.app.util.ActiveCallManager;
import com.zez.app.util.CallMediaEngine;
import com.zez.app.util.ChatApiClient;
import com.zez.app.util.ChatNotificationManager;
import com.zez.app.util.ChatPreferencesHelper;
import com.zez.app.util.ContactAvatarHelper;
import com.zez.app.util.WebRtcCallEngine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class CallActivity extends AppCompatActivity {
    private static final String TAG = "CallActivity";

    public static final String EXTRA_CALL_ID = "extra_call_id";
    public static final String EXTRA_IS_CALLER = "extra_is_caller";
    public static final String EXTRA_CALL_TYPE = "extra_call_type";
    public static final String EXTRA_PEER_ID = "extra_peer_id";
    public static final String EXTRA_PEER_NAME = "extra_peer_name";
    public static final String EXTRA_PEER_AVATAR = "extra_peer_avatar";
    public static final String EXTRA_PEER_PHONE = "extra_peer_phone";
    public static final String EXTRA_ACCEPT_CALL = "extra_accept_call";

    private String callId;
    private boolean isCaller = false;
    private String callType = "video";
    private String peerId;
    private String peerName;
    private String peerAvatar;
    private String peerPhone;
    private String currentUserId;

    private View layoutCallRoot;
    private View layoutCallTopBar;
    private View layoutCallControls;
    private ImageView ivCallBackdrop;
    private View viewCallBackdropScrim;
    private ImageView ivRemoteVideo;
    private org.webrtc.SurfaceViewRenderer surfaceRemoteVideo;
    private LinearLayout layoutAudioContent;
    private View layoutAvatarBox;
    private TextView tvCallTypeLabel;
    private TextView tvPeerName;
    private TextView tvCallStatus;
    private TextView tvRemoteState;
    private ImageView ivPeerAvatar;
    private TextView tvPeerInitials;
    private View layoutEncryptionBadge;
    private TextView tvEncryptionNote;

    private CardView cardLocalPip;
    private TextureView textureLocalCamera;
    private org.webrtc.SurfaceViewRenderer surfaceLocalCamera;
    private ImageView ivLocalCamOff;
    private volatile boolean usingLegacyFallback = false;

    private ImageButton btnMinimize;
    private ImageButton btnMute;
    private ImageButton btnFlipCam;
    private ImageButton btnToggleCam;
    private ImageButton btnSpeaker;
    private ImageButton btnHangup;

    private boolean isMuted = false;
    private boolean isSpeakerOn = true;
    private int currentAudioRoute = ROUTE_SPEAKER;
    private static final int ROUTE_EARPIECE = 0;
    private static final int ROUTE_SPEAKER = 1;
    private static final int ROUTE_BLUETOOTH = 2;
    private static final int ROUTE_HEADSET = 3;
    private boolean isInPipMode = false;
    private boolean isCameraEnabled = true;
    private boolean isFrontCamera = true;
    private boolean isConnected = false;
    private boolean isDestroyed = false;
    private boolean hasStartedRingback = false;

    private AudioManager audioManager;
    private ToneGenerator outgoingTone;

    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private String frontCameraId;
    private String backCameraId;
    private Size previewSize = new Size(480, 360);
    private int sensorOrientation = 90;
    private HandlerThread videoThread;
    private Handler videoHandler;
    private ImageReader frameImageReader;
    private final ExecutorService decodeExecutor = Executors.newSingleThreadExecutor();
    private volatile long lastVideoSendTimeMs = 0L;
    private volatile boolean isFetchingRemoteFallback = false;
    private boolean isRemoteFitCenter = false;

    private final OkHttpClient httpClient = com.zez.app.util.ChatApiClient.getOkHttpClient();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Handler frameHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean isSendingFrame = new AtomicBoolean(false);
    private final AtomicBoolean isFetchingFrame = new AtomicBoolean(false);

    private int callDurationSeconds = 0;
    private final Runnable timerRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyed || !isConnected) return;
            callDurationSeconds++;
            int mins = callDurationSeconds / 60;
            int secs = callDurationSeconds % 60;
            String timeStr = String.format(Locale.getDefault(), "%02d:%02d", mins, secs);
            tvCallStatus.setText(timeStr);
            ActiveCallManager.getInstance().setDuration(callDurationSeconds);
            mainHandler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        com.zez.app.theme.ThemeManager.applyTheme(this, true);
        super.onCreate(savedInstanceState);
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        );

        setContentView(R.layout.activity_call);

        callId = getIntent().getStringExtra(EXTRA_CALL_ID);
        isCaller = getIntent().getBooleanExtra(EXTRA_IS_CALLER, false);
        callType = getIntent().getStringExtra(EXTRA_CALL_TYPE);
        if (callType == null) callType = "video";
        peerId = getIntent().getStringExtra(EXTRA_PEER_ID);
        peerName = getIntent().getStringExtra(EXTRA_PEER_NAME);
        peerAvatar = getIntent().getStringExtra(EXTRA_PEER_AVATAR);
        peerPhone = getIntent().getStringExtra(EXTRA_PEER_PHONE);
        currentUserId = ChatPreferencesHelper.getUserId(this);

        ActiveCallManager.getInstance().setCallStarted(callId, callType, isCaller, peerId, peerName, peerPhone, peerAvatar);
        handleAcceptFromNotificationIfNeeded(getIntent());

        initViews();
        setupAudio();
        checkPermissionsAndStart();
    }

    private void initViews() {
        layoutCallRoot = findViewById(R.id.layout_call_root);
        layoutCallTopBar = findViewById(R.id.layout_call_top_bar);
        layoutCallControls = findViewById(R.id.layout_call_controls);
        ivCallBackdrop = findViewById(R.id.iv_call_backdrop);
        viewCallBackdropScrim = findViewById(R.id.view_call_backdrop_scrim);
        ivRemoteVideo = findViewById(R.id.iv_call_remote_video);
        surfaceRemoteVideo = findViewById(R.id.surface_call_remote_video);
        layoutAudioContent = findViewById(R.id.layout_call_audio_content);
        layoutAvatarBox = findViewById(R.id.layout_call_avatar_box);
        tvCallTypeLabel = findViewById(R.id.tv_call_type_label);
        tvPeerName = findViewById(R.id.tv_call_peer_name);
        tvCallStatus = findViewById(R.id.tv_call_status);
        tvRemoteState = findViewById(R.id.tv_call_remote_state);
        ivPeerAvatar = findViewById(R.id.iv_call_peer_avatar);
        tvPeerInitials = findViewById(R.id.tv_call_peer_initials);
        layoutEncryptionBadge = findViewById(R.id.layout_call_encryption_badge);
        tvEncryptionNote = findViewById(R.id.tv_call_encryption_note);

        cardLocalPip = findViewById(R.id.card_call_local_pip);
        textureLocalCamera = findViewById(R.id.texture_call_local_camera);
        surfaceLocalCamera = findViewById(R.id.surface_call_local_camera);
        ivLocalCamOff = findViewById(R.id.iv_call_local_cam_off);

        btnMinimize = findViewById(R.id.btn_call_minimize);
        btnMute = findViewById(R.id.btn_call_mute);
        btnFlipCam = findViewById(R.id.btn_call_flip_cam);
        btnToggleCam = findViewById(R.id.btn_call_toggle_cam);
        btnSpeaker = findViewById(R.id.btn_call_speaker);
        btnHangup = findViewById(R.id.btn_call_hangup);

        boolean isVideo = "video".equalsIgnoreCase(callType);
        tvCallTypeLabel.setText(isVideo ? "Quacky Video Call" : "Quacky Voice Call");
        String displayPeer = (peerName != null && !peerName.trim().isEmpty())
                ? peerName.trim()
                : ((peerPhone != null && !peerPhone.trim().isEmpty()) ? peerPhone.trim() : "Contact");
        tvPeerName.setText(displayPeer);
        tvCallStatus.setText(isCaller ? "Calling..." : "Connecting...");

        if (ivPeerAvatar != null) {
            ContactAvatarHelper.bindAvatar(this, ivPeerAvatar, tvPeerInitials, peerAvatar, displayPeer);
        }
        loadBlurredPeerBackdrop();
        setupDraggableLocalPip();

        if (!isVideo) {
            cardLocalPip.setVisibility(View.GONE);
            if (surfaceLocalCamera != null) surfaceLocalCamera.setVisibility(View.GONE);
            btnFlipCam.setVisibility(View.GONE);
            btnToggleCam.setVisibility(View.GONE);
        } else {
            cardLocalPip.setVisibility(isConnected ? View.VISIBLE : View.GONE);
            if (surfaceLocalCamera != null) surfaceLocalCamera.setVisibility(View.VISIBLE);
            if (textureLocalCamera != null) textureLocalCamera.setVisibility(View.GONE);
            btnFlipCam.setVisibility(View.VISIBLE);
            btnToggleCam.setVisibility(View.VISIBLE);
            View.OnClickListener remoteFitClick = v -> {
                isRemoteFitCenter = !isRemoteFitCenter;
                ActiveCallManager.getInstance().setRemoteScalingFit(isRemoteFitCenter);
                if (ivRemoteVideo != null) {
                    ivRemoteVideo.setScaleType(isRemoteFitCenter ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
                }
                Toast.makeText(this, isRemoteFitCenter ? "Fit video to screen" : "Fill screen", Toast.LENGTH_SHORT).show();
            };
            if (ivRemoteVideo != null) ivRemoteVideo.setOnClickListener(remoteFitClick);
            if (surfaceRemoteVideo != null) surfaceRemoteVideo.setOnClickListener(remoteFitClick);
        }

        if (btnMinimize != null) {
            btnMinimize.setOnClickListener(v -> minimizeCall());
        }
        btnMute.setOnClickListener(v -> toggleMute());
        btnSpeaker.setOnClickListener(v -> toggleSpeaker());
        btnFlipCam.setOnClickListener(v -> flipCamera());
        btnToggleCam.setOnClickListener(v -> toggleVideo());
        btnHangup.setOnClickListener(v -> endCall(true));

        ActiveCallManager.getInstance().registerListener(new ActiveCallManager.CallStateListener() {
            @Override
            public void onCallStateChanged(boolean isActive, boolean isMinimized) {
                if (!isActive && !isFinishing()) {
                    finish();
                }
            }
            @Override public void onDurationTick(int durationSeconds) {}
            @Override
            public void onMuteStateChanged(boolean mutedState) {
                isMuted = mutedState;
                updateMuteUi();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        isMuted = ActiveCallManager.getInstance().isMuted();
        updateMuteUi();
        ActiveCallManager.getInstance().setMediaListeners(callMediaListener, webRtcListener);
        if (audioManager != null) {
            audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            applyAudioRoute(currentAudioRoute);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        ActiveCallManager.getInstance().setMinimized(false);
        handleAcceptFromNotificationIfNeeded(intent);
    }

    private void handleAcceptFromNotificationIfNeeded(Intent intent) {
        if (intent == null || isCaller || !intent.getBooleanExtra(EXTRA_ACCEPT_CALL, false)) return;
        intent.removeExtra(EXTRA_ACCEPT_CALL);
        com.zez.app.util.ChatNotificationHelper.cancelIncomingCallNotification(this);
        if (callId == null || callId.isEmpty()) return;

        String url = ChatApiClient.getBaseUrl(this) + "/api/call/respond";
        JsonObject body = new JsonObject();
        body.addProperty("callId", callId);
        if (currentUserId != null) body.addProperty("userId", currentUserId);
        body.addProperty("action", "accept");
        Request req = ChatApiClient.authedBuilder(this, url)
                .post(RequestBody.create(body.toString(), MediaType.parse("application/json; charset=utf-8")))
                .build();
        httpClient.newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                Log.w(TAG, "Accept-from-notification request failed: " + e.getMessage());
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                response.close();
            }
        });
    }

    private void minimizeCall() {
        if (tryEnterPictureInPicture()) {
            return;
        }
        ActiveCallManager.getInstance().setMinimized(true);
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(intent);
    }

    private boolean tryEnterPictureInPicture() {
        if (isDestroyed || isFinishing() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false;
        try {
            android.app.PictureInPictureParams params = new android.app.PictureInPictureParams.Builder()
                    .setAspectRatio(new android.util.Rational(9, 16))
                    .build();
            return enterPictureInPictureMode(params);
        } catch (Exception e) {
            Log.w(TAG, "PiP entry unavailable: " + e.getMessage());
            return false;
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (!isDestroyed && !isFinishing() && ActiveCallManager.getInstance().isCallActive()) {
            tryEnterPictureInPicture();
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, android.content.res.Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        this.isInPipMode = isInPictureInPictureMode;
        int vis = isInPictureInPictureMode ? View.GONE : View.VISIBLE;
        if (layoutCallTopBar != null) layoutCallTopBar.setVisibility(vis);
        if (layoutCallControls != null) layoutCallControls.setVisibility(vis);
        if (layoutEncryptionBadge != null) layoutEncryptionBadge.setVisibility(vis);
        if (cardLocalPip != null && "video".equalsIgnoreCase(callType)) {
            boolean showLocal = !isInPictureInPictureMode && isConnected;
            cardLocalPip.setVisibility(showLocal ? View.VISIBLE : View.GONE);
            if (surfaceLocalCamera != null && !usingLegacyFallback) {
                surfaceLocalCamera.setVisibility(showLocal && isCameraEnabled ? View.VISIBLE : View.GONE);
            }
        }
        if (tvCallStatus != null) {
            tvCallStatus.setVisibility(isInPictureInPictureMode ? View.GONE : View.VISIBLE);
        }
        if (tvPeerName != null) {
            tvPeerName.setTextSize(isInPictureInPictureMode ? 15f : 28f);
        }
    }

    private void loadBlurredPeerBackdrop() {
        if (ivCallBackdrop == null || peerAvatar == null || peerAvatar.trim().isEmpty()) return;
        String url = ChatApiClient.getAbsoluteMediaUrl(this, peerAvatar);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ivCallBackdrop.setRenderEffect(
                    android.graphics.RenderEffect.createBlurEffect(42f, 42f, android.graphics.Shader.TileMode.CLAMP)
            );
            Glide.with(this)
                    .load(url)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .centerCrop()
                    .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                        @Override
                        public boolean onLoadFailed(@Nullable com.bumptech.glide.load.engine.GlideException e, Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target, boolean isFirstResource) {
                            return false;
                        }
                        @Override
                        public boolean onResourceReady(android.graphics.drawable.Drawable resource, Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target, com.bumptech.glide.load.DataSource dataSource, boolean isFirstResource) {
                            ivCallBackdrop.setVisibility(View.VISIBLE);
                            if (viewCallBackdropScrim != null) viewCallBackdropScrim.setVisibility(View.VISIBLE);
                            return false;
                        }
                    })
                    .into(ivCallBackdrop);
        } else {
            Glide.with(this)
                    .asBitmap()
                    .load(url)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .override(64, 64)
                    .centerCrop()
                    .into(new com.bumptech.glide.request.target.CustomTarget<Bitmap>() {
                        @Override
                        public void onResourceReady(@NonNull Bitmap resource, @Nullable com.bumptech.glide.request.transition.Transition<? super Bitmap> transition) {
                            if (isDestroyed) return;
                            ivCallBackdrop.setImageBitmap(resource);
                            ivCallBackdrop.setVisibility(View.VISIBLE);
                            if (viewCallBackdropScrim != null) viewCallBackdropScrim.setVisibility(View.VISIBLE);
                        }
                        @Override
                        public void onLoadCleared(@Nullable android.graphics.drawable.Drawable placeholder) {}
                    });
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void setupDraggableLocalPip() {
        if (cardLocalPip == null || layoutCallRoot == null) return;
        final float[] dX = new float[1];
        final float[] dY = new float[1];
        cardLocalPip.setOnTouchListener((v, event) -> {
            if (isInPipMode) return false;
            float margin = 16f * getResources().getDisplayMetrics().density;
            float topSafe = 76f * getResources().getDisplayMetrics().density;
            float bottomSafe = 120f * getResources().getDisplayMetrics().density;
            int parentW = layoutCallRoot.getWidth();
            int parentH = layoutCallRoot.getHeight();
            if (parentW <= 0 || parentH <= 0) return false;

            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    dX[0] = v.getX() - event.getRawX();
                    dY[0] = v.getY() - event.getRawY();
                    v.animate().scaleX(1.04f).scaleY(1.04f).setDuration(90).start();
                    return true;
                case android.view.MotionEvent.ACTION_MOVE: {
                    float nx = Math.max(margin, Math.min(parentW - v.getWidth() - margin, event.getRawX() + dX[0]));
                    float ny = Math.max(topSafe, Math.min(parentH - v.getHeight() - bottomSafe, event.getRawY() + dY[0]));
                    v.setX(nx);
                    v.setY(ny);
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL: {
                    float targetX = (v.getX() + v.getWidth() * 0.5f < parentW * 0.5f)
                            ? margin
                            : (parentW - v.getWidth() - margin);
                    float targetY = (v.getY() + v.getHeight() * 0.5f < parentH * 0.5f)
                            ? topSafe
                            : (parentH - v.getHeight() - bottomSafe);
                    v.animate()
                            .x(targetX)
                            .y(targetY)
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(180)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator())
                            .start();
                    return true;
                }
                default:
                    return false;
            }
        });
    }

    private void setupAudio() {
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (audioManager != null) {
            audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            isSpeakerOn = "video".equalsIgnoreCase(callType);
            currentAudioRoute = isSpeakerOn ? ROUTE_SPEAKER : ROUTE_EARPIECE;
            applyAudioRoute(currentAudioRoute);
        }
    }

    private void startRingbackToneIfNeeded() {
        if (hasStartedRingback || !isCaller || isConnected || isDestroyed) return;
        hasStartedRingback = true;
        try {
            outgoingTone = new ToneGenerator(AudioManager.STREAM_VOICE_CALL, 60);
            outgoingTone.startTone(ToneGenerator.TONE_SUP_RINGTONE, 2500);
        } catch (Exception ignored) {}
    }

    private void checkPermissionsAndStart() {
        boolean isVideo = "video".equalsIgnoreCase(callType);
        boolean hasCamera = !isVideo || ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;

        if (!hasCamera || !hasMic) {
            java.util.List<String> perms = new java.util.ArrayList<>();
            if (!hasMic) perms.add(Manifest.permission.RECORD_AUDIO);
            if (isVideo && !hasCamera) perms.add(Manifest.permission.CAMERA);
            ActivityCompat.requestPermissions(this, perms.toArray(new String[0]), 101);
        } else {
            initCameraAndLifecycle();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        ActiveCallManager.getInstance().enableAudioIfPermitted();
        initCameraAndLifecycle();
    }

    private void startVideoBackgroundThread() {
        if (videoThread == null) {
            videoThread = new HandlerThread("CallVideoThread");
            videoThread.start();
            videoHandler = new Handler(videoThread.getLooper());
        }
    }

    private void stopVideoBackgroundThread() {
        if (videoThread != null) {
            videoThread.quitSafely();
            try { videoThread.join(400); } catch (InterruptedException ignored) {}
            videoThread = null;
            videoHandler = null;
        }
    }

    private void initCameraAndLifecycle() {
        if ("video".equalsIgnoreCase(callType) && usingLegacyFallback) {
            startLegacyCameraPreview();
        }

        if (isCaller) {
            ChatNotificationManager.getInstance().setCallSignalListener(new ChatNotificationManager.CallSignalListener() {
                @Override
                public void onCallSignal(com.google.gson.JsonObject signal) {}

                @Override
                public void onCallStatusUpdate(String statusCallId, String status) {
                    if (isDestroyed || statusCallId == null || !statusCallId.equals(callId)) return;
                    mainHandler.post(() -> {
                        if (isDestroyed || isConnected) return;
                        if ("ringing".equalsIgnoreCase(status)) {
                            tvCallStatus.setText("Ringing...");
                            startRingbackToneIfNeeded();
                        } else if ("connected".equalsIgnoreCase(status)) {
                            onCallConnected();
                        } else if ("rejected".equalsIgnoreCase(status) || "busy".equalsIgnoreCase(status)
                                || "ended".equalsIgnoreCase(status) || "missed".equalsIgnoreCase(status)) {
                            stopOutgoingTone();
                            String msg = "rejected".equalsIgnoreCase(status) ? "Call declined" : ("busy".equalsIgnoreCase(status) ? "User busy" : "Call ended");
                            tvCallStatus.setText(msg);
                            Toast.makeText(CallActivity.this, msg, Toast.LENGTH_SHORT).show();
                            ActiveCallManager.getInstance().endCall();
                            mainHandler.postDelayed(() -> finish(), 800);
                        }
                    });
                }
            });
            startCallerPolling();
        } else {
            // Callee accepted from IncomingCallActivity or notification action
            onCallConnected();
        }
    }

    private void startLegacyCameraPreview() {
        if (!"video".equalsIgnoreCase(callType)) return;
        startVideoBackgroundThread();
        setupCameraIds();
        if (textureLocalCamera != null) {
            textureLocalCamera.setVisibility(View.VISIBLE);
            if (textureLocalCamera.isAvailable()) {
                configureTransform(textureLocalCamera.getWidth(), textureLocalCamera.getHeight());
                openCamera();
            } else {
                textureLocalCamera.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                    @Override
                    public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
                        configureTransform(width, height);
                        openCamera();
                    }
                    @Override
                    public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
                        configureTransform(width, height);
                    }
                    @Override
                    public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) { return true; }
                    @Override
                    public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {}
                });
            }
        }
    }

    private Size chooseOptimalSize(Size[] choices) {
        if (choices == null || choices.length == 0) return new Size(640, 480);
        Size best = null;
        for (Size s : choices) {
            int w = s.getWidth();
            int h = s.getHeight();
            // Pick 4:3 resolution around 480x360 .. 640x480 for crisp unstretched video
            if (w >= 320 && w <= 640 && h >= 240 && h <= 480 && (w * 3 == h * 4)) {
                if (best == null || w > best.getWidth()) best = s;
            }
        }
        if (best != null) return best;
        for (Size s : choices) {
            if (s.getWidth() <= 640 && s.getHeight() <= 480) {
                if (best == null || s.getWidth() > best.getWidth()) best = s;
            }
        }
        return best != null ? best : choices[0];
    }

    private void setupCameraIds() {
        CameraManager manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) return;
        try {
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics chars = manager.getCameraCharacteristics(id);
                Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontCameraId = id;
                } else if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    backCameraId = id;
                }
            }
            if (frontCameraId == null && manager.getCameraIdList().length > 0) {
                frontCameraId = manager.getCameraIdList()[0];
            }
        } catch (Exception e) {
            Log.e(TAG, "Error enumerating cameras: " + e.getMessage());
        }
    }

    private void openCamera() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        CameraManager manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) return;

        String targetId = isFrontCamera ? (frontCameraId != null ? frontCameraId : backCameraId) : (backCameraId != null ? backCameraId : frontCameraId);
        if (targetId == null) return;

        try {
            closeCamera();
            CameraCharacteristics chars = manager.getCameraCharacteristics(targetId);
            Integer orient = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = (orient != null) ? orient : 90;
            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map != null) {
                previewSize = chooseOptimalSize(map.getOutputSizes(SurfaceTexture.class));
            }
            if (textureLocalCamera != null && textureLocalCamera.isAvailable()) {
                runOnUiThread(() -> configureTransform(textureLocalCamera.getWidth(), textureLocalCamera.getHeight()));
            }
            manager.openCamera(targetId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(@NonNull CameraDevice camera) {
                    cameraDevice = camera;
                    startCameraPreview();
                }

                @Override
                public void onDisconnected(@NonNull CameraDevice camera) {
                    camera.close();
                    cameraDevice = null;
                }

                @Override
                public void onError(@NonNull CameraDevice camera, int error) {
                    camera.close();
                    cameraDevice = null;
                }
            }, mainHandler);
        } catch (Exception e) {
            Log.e(TAG, "openCamera error: " + e.getMessage());
        }
    }

    private void configureTransform(int viewWidth, int viewHeight) {
        if (textureLocalCamera == null || !textureLocalCamera.isAvailable() || viewWidth <= 0 || viewHeight <= 0) return;
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        Matrix matrix = new Matrix();
        RectF viewRect = new RectF(0, 0, viewWidth, viewHeight);
        float centerX = viewRect.centerX();
        float centerY = viewRect.centerY();

        boolean swappedDimensions = (sensorOrientation == 90 || sensorOrientation == 270);
        if (Surface.ROTATION_90 == rotation || Surface.ROTATION_270 == rotation) {
            swappedDimensions = !swappedDimensions;
        }
        int contentW = swappedDimensions ? previewSize.getHeight() : previewSize.getWidth();
        int contentH = swappedDimensions ? previewSize.getWidth() : previewSize.getHeight();

        // Aspect-ratio-preserving center-crop scaling across ALL rotations (including ROTATION_0 portrait)
        float scaleX = (float) contentW / viewWidth;
        float scaleY = (float) contentH / viewHeight;
        float maxScale = Math.max(scaleX, scaleY);
        float targetScaleX = (maxScale > 0) ? (scaleX / maxScale) * ((float) viewHeight / contentH > (float) viewWidth / contentW ? ((float) viewHeight * contentW) / ((float) viewWidth * contentH) : 1.0f) : 1.0f;

        float ratioView = (float) viewWidth / (float) viewHeight;
        float ratioContent = (float) contentW / (float) contentH;
        if (ratioContent > ratioView) {
            matrix.setScale(ratioContent / ratioView, 1.0f, centerX, centerY);
        } else {
            matrix.setScale(1.0f, ratioView / ratioContent, centerX, centerY);
        }

        if (Surface.ROTATION_90 == rotation || Surface.ROTATION_270 == rotation) {
            matrix.postRotate(90 * (rotation - 2), centerX, centerY);
        } else if (Surface.ROTATION_180 == rotation) {
            matrix.postRotate(180, centerX, centerY);
        }
        textureLocalCamera.setTransform(matrix);
    }

    private int computeFrameRotationDegrees() {
        int displayRot = Surface.ROTATION_0;
        try {
            displayRot = getWindowManager().getDefaultDisplay().getRotation();
        } catch (Exception ignored) {}
        int deviceDegrees = displayRot * 90;
        if (isFrontCamera) {
            return (sensorOrientation + deviceDegrees) % 360;
        } else {
            return (sensorOrientation - deviceDegrees + 360) % 360;
        }
    }

    private void startCameraPreview() {
        if (cameraDevice == null || !textureLocalCamera.isAvailable()) return;
        try {
            SurfaceTexture texture = textureLocalCamera.getSurfaceTexture();
            if (texture == null) return;
            texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            Surface previewSurface = new Surface(texture);

            if (frameImageReader != null) {
                try { frameImageReader.close(); } catch (Exception ignored) {}
                frameImageReader = null;
            }
            startVideoBackgroundThread();
            frameImageReader = ImageReader.newInstance(
                    previewSize.getWidth(),
                    previewSize.getHeight(),
                    ImageFormat.YUV_420_888,
                    2
            );
            frameImageReader.setOnImageAvailableListener(reader -> {
                try (Image img = reader.acquireLatestImage()) {
                    if (img == null || isDestroyed || !isConnected || !isCameraEnabled) return;
                    long now = System.currentTimeMillis();
                    int tier = ActiveCallManager.getInstance().getNetworkTier();
                    long minIntervalMs = (tier == CallMediaEngine.TIER_LOW) ? 320L : ((tier == CallMediaEngine.TIER_MEDIUM) ? 180L : 95L);
                    if ((now - lastVideoSendTimeMs) < minIntervalMs) return;
                    if (!ActiveCallManager.getInstance().canSendVideoFrame()) return;
                    lastVideoSendTimeMs = now;

                    processAndSendCameraImage(img, tier);
                } catch (Exception ignored) {}
            }, videoHandler);

            Surface readerSurface = frameImageReader.getSurface();
            CaptureRequest.Builder builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            builder.addTarget(previewSurface);
            builder.addTarget(readerSurface);

            cameraDevice.createCaptureSession(Arrays.asList(previewSurface, readerSurface), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(@NonNull CameraCaptureSession session) {
                    captureSession = session;
                    try {
                        builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                        session.setRepeatingRequest(builder.build(), null, videoHandler != null ? videoHandler : mainHandler);
                    } catch (CameraAccessException ignored) {}
                }

                @Override
                public void onConfigureFailed(@NonNull CameraCaptureSession session) {}
            }, mainHandler);
        } catch (Exception e) {
            Log.e(TAG, "startCameraPreview error: " + e.getMessage());
        }
    }

    private void processAndSendCameraImage(Image image, int tier) {
        int width = image.getWidth();
        int height = image.getHeight();
        byte[] nv21 = yuv420ToNv21(image);
        if (nv21 == null) return;

        YuvImage yuvImage = new YuvImage(nv21, ImageFormat.NV21, width, height, null);
        ByteArrayOutputStream rawJpegOut = new ByteArrayOutputStream();
        yuvImage.compressToJpeg(new Rect(0, 0, width, height), 80, rawJpegOut);
        byte[] rawJpeg = rawJpegOut.toByteArray();

        Bitmap decoded = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.length);
        if (decoded == null) return;

        int rotationDeg = computeFrameRotationDegrees();
        int maxDim = (tier == CallMediaEngine.TIER_LOW) ? 224 : ((tier == CallMediaEngine.TIER_MEDIUM) ? 320 : 480);
        int quality = (tier == CallMediaEngine.TIER_LOW) ? 32 : ((tier == CallMediaEngine.TIER_MEDIUM) ? 46 : 62);

        int rotW = (rotationDeg == 90 || rotationDeg == 270) ? decoded.getHeight() : decoded.getWidth();
        int rotH = (rotationDeg == 90 || rotationDeg == 270) ? decoded.getWidth() : decoded.getHeight();
        float scale = Math.min(1.0f, Math.min((float) maxDim / Math.max(1, rotW), (float) maxDim / Math.max(1, rotH)));

        Matrix m = new Matrix();
        if (rotationDeg != 0) m.postRotate(rotationDeg);
        if (isFrontCamera) {
            // Un-mirror front camera only visually or mirror to match selfie consistency cleanly
            m.postScale(-scale, scale);
        } else {
            m.postScale(scale, scale);
        }

        Bitmap finalBmp = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), m, true);
        if (finalBmp != decoded) decoded.recycle();

        ByteArrayOutputStream finalOut = new ByteArrayOutputStream();
        finalBmp.compress(Bitmap.CompressFormat.JPEG, quality, finalOut);
        finalBmp.recycle();

        ActiveCallManager.getInstance().sendVideoFrame(finalOut.toByteArray());
    }

    private static byte[] yuv420ToNv21(Image image) {
        try {
            int width = image.getWidth();
            int height = image.getHeight();
            int ySize = width * height;
            int uvSize = ySize / 2;
            byte[] nv21 = new byte[ySize + uvSize];

            Image.Plane[] planes = image.getPlanes();
            ByteBuffer yBuffer = planes[0].getBuffer();
            ByteBuffer uBuffer = planes[1].getBuffer();
            ByteBuffer vBuffer = planes[2].getBuffer();

            int yRowStride = planes[0].getRowStride();
            int yPixelStride = planes[0].getPixelStride();
            int pos = 0;
            for (int row = 0; row < height; row++) {
                int rowStart = row * yRowStride;
                if (yPixelStride == 1) {
                    yBuffer.position(rowStart);
                    yBuffer.get(nv21, pos, width);
                    pos += width;
                } else {
                    for (int col = 0; col < width; col++) {
                        nv21[pos++] = yBuffer.get(rowStart + col * yPixelStride);
                    }
                }
            }

            int chromaHeight = height / 2;
            int chromaWidth = width / 2;
            int uRowStride = planes[1].getRowStride();
            int uPixelStride = planes[1].getPixelStride();
            int vRowStride = planes[2].getRowStride();
            int vPixelStride = planes[2].getPixelStride();
            int uvPos = ySize;
            for (int row = 0; row < chromaHeight; row++) {
                int uRowStart = row * uRowStride;
                int vRowStart = row * vRowStride;
                for (int col = 0; col < chromaWidth; col++) {
                    nv21[uvPos++] = vBuffer.get(vRowStart + col * vPixelStride);
                    nv21[uvPos++] = uBuffer.get(uRowStart + col * uPixelStride);
                }
            }
            return nv21;
        } catch (Exception e) {
            return null;
        }
    }

    private void closeCamera() {
        try {
            if (captureSession != null) {
                captureSession.close();
                captureSession = null;
            }
            if (cameraDevice != null) {
                cameraDevice.close();
                cameraDevice = null;
            }
            if (frameImageReader != null) {
                frameImageReader.close();
                frameImageReader = null;
            }
        } catch (Exception ignored) {}
    }

    private final CallMediaEngine.MediaListener callMediaListener = new CallMediaEngine.MediaListener() {
        @Override
        public void onRemoteVideoFrame(byte[] jpegBytes) {
            if (isDestroyed || jpegBytes == null) return;
            decodeExecutor.execute(() -> {
                Bitmap bmp = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length);
                if (bmp != null && !isDestroyed) {
                    runOnUiThread(() -> {
                        if (isDestroyed) {
                            bmp.recycle();
                            return;
                        }
                        if (ivRemoteVideo != null) {
                            ivRemoteVideo.setScaleType(isRemoteFitCenter ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
                            ivRemoteVideo.setImageBitmap(bmp);
                            ivRemoteVideo.setVisibility(View.VISIBLE);
                        }
                        if (layoutAvatarBox != null) layoutAvatarBox.setVisibility(View.GONE);
                        if (layoutEncryptionBadge != null) layoutEncryptionBadge.setVisibility(View.VISIBLE);
                        if (tvEncryptionNote != null) tvEncryptionNote.setVisibility(View.VISIBLE);
                    });
                }
            });
        }

        @Override
        public void onRemoteHangup(String reason) {
            if (isDestroyed) return;
            tvCallStatus.setText("Call ended");
            Toast.makeText(CallActivity.this, "Call ended", Toast.LENGTH_SHORT).show();
            endCall(false);
        }

        @Override
        public void onNetworkQualityChanged(int tier, int rttMs) {
            if (isDestroyed || tvEncryptionNote == null) return;
            if (tier == CallMediaEngine.TIER_LOW) {
                tvEncryptionNote.setText("Low network · Audio prioritized (" + rttMs + "ms)");
            } else if (tier == CallMediaEngine.TIER_MEDIUM) {
                tvEncryptionNote.setText("Adaptive quality (" + rttMs + "ms)");
            } else {
                tvEncryptionNote.setText("HD · Encrypted (" + rttMs + "ms)");
            }
        }

        @Override
        public void onRemoteMediaState(boolean remoteMuted, boolean remoteCameraOn) {
            if (isDestroyed) return;
            runOnUiThread(() -> {
                if (isDestroyed) return;
                boolean isVideo = "video".equalsIgnoreCase(callType);
                if (tvRemoteState != null) {
                    if (remoteMuted && isVideo && !remoteCameraOn) {
                        tvRemoteState.setText("Peer muted · Camera off");
                        tvRemoteState.setVisibility(View.VISIBLE);
                    } else if (remoteMuted) {
                        tvRemoteState.setText("Peer muted");
                        tvRemoteState.setVisibility(View.VISIBLE);
                    } else if (isVideo && !remoteCameraOn) {
                        tvRemoteState.setText("Peer camera off");
                        tvRemoteState.setVisibility(View.VISIBLE);
                    } else {
                        tvRemoteState.setVisibility(View.GONE);
                    }
                }
                if (isVideo && !remoteCameraOn) {
                    if (ivRemoteVideo != null) ivRemoteVideo.setVisibility(View.GONE);
                    if (surfaceRemoteVideo != null) surfaceRemoteVideo.setVisibility(View.GONE);
                    if (layoutAvatarBox != null) layoutAvatarBox.setVisibility(View.VISIBLE);
                } else if (isVideo && remoteCameraOn && !usingLegacyFallback && surfaceRemoteVideo != null) {
                    surfaceRemoteVideo.setVisibility(View.VISIBLE);
                    if (layoutAvatarBox != null) layoutAvatarBox.setVisibility(View.GONE);
                }
            });
        }
    };

    private final WebRtcCallEngine.WebRtcListener webRtcListener = new WebRtcCallEngine.WebRtcListener() {
        @Override
        public void onWebRtcConnected(String summary) {
            if (isDestroyed) return;
            runOnUiThread(() -> {
                if (isDestroyed) return;
                if (tvEncryptionNote != null) tvEncryptionNote.setText(summary);
                if (layoutEncryptionBadge != null) layoutEncryptionBadge.setVisibility(View.VISIBLE);
                if (tvEncryptionNote != null) tvEncryptionNote.setVisibility(View.VISIBLE);
                applyAudioRoute(currentAudioRoute);
            });
        }

        @Override
        public void onRemoteVideoTrackReceived() {
            if (isDestroyed) return;
            runOnUiThread(() -> {
                if (isDestroyed) return;
                if (ivRemoteVideo != null) ivRemoteVideo.setVisibility(View.GONE);
                if (surfaceRemoteVideo != null) surfaceRemoteVideo.setVisibility(View.VISIBLE);
                if (layoutAvatarBox != null) layoutAvatarBox.setVisibility(View.GONE);
                if (layoutEncryptionBadge != null) layoutEncryptionBadge.setVisibility(View.VISIBLE);
                if (tvEncryptionNote != null) tvEncryptionNote.setVisibility(View.VISIBLE);
            });
        }

        @Override
        public void onRemoteHangup(String reason) {
            if (isDestroyed) return;
            runOnUiThread(() -> {
                if (isDestroyed) return;
                tvCallStatus.setText("Call ended");
                Toast.makeText(CallActivity.this, "Call ended", Toast.LENGTH_SHORT).show();
                endCall(false);
            });
        }

        @Override
        public void onRemoteMediaState(boolean remoteMuted, boolean remoteCameraOn) {
            callMediaListener.onRemoteMediaState(remoteMuted, remoteCameraOn);
        }

        @Override
        public void onStatsUpdated(String badgeText, int rttMs) {
            if (isDestroyed || tvEncryptionNote == null) return;
            runOnUiThread(() -> {
                if (!isDestroyed && tvEncryptionNote != null) {
                    tvEncryptionNote.setText(badgeText);
                }
            });
        }

        @Override
        public void onFallbackToLegacyRequired(String reason) {
            if (isDestroyed) return;
            runOnUiThread(() -> {
                if (isDestroyed) return;
                usingLegacyFallback = true;
                if (surfaceRemoteVideo != null) surfaceRemoteVideo.setVisibility(View.GONE);
                if (surfaceLocalCamera != null) surfaceLocalCamera.setVisibility(View.GONE);
                if (tvEncryptionNote != null) {
                    tvEncryptionNote.setText(reason != null ? reason : "Compatibility relay mode");
                }
                if ("video".equalsIgnoreCase(callType)) {
                    startLegacyCameraPreview();
                    startHttpVideoFallbackPoller();
                }
            });
        }
    };

    private final Runnable pollStatusRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyed || isConnected) return;
            String url = ChatApiClient.getBaseUrl(CallActivity.this) + "/api/call/status?callId=" + callId;
            Request req = ChatApiClient.authedBuilder(CallActivity.this, url).build();
            httpClient.newCall(req).enqueue(new Callback() {
                @Override
                public void onFailure(Call call, IOException e) {
                    if (!isDestroyed && !isConnected) mainHandler.postDelayed(pollStatusRunnable, 650);
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    if (isDestroyed || isConnected) {
                        response.close();
                        return;
                    }
                    try (Response r = response) {
                        if (r.isSuccessful() && r.body() != null) {
                            String body = r.body().string();
                            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
                            String st = json.has("status") ? json.get("status").getAsString() : "";
                            if ("calling".equalsIgnoreCase(st)) {
                                mainHandler.post(() -> {
                                    if (!isConnected && !isDestroyed) tvCallStatus.setText("Calling...");
                                });
                            } else if ("ringing".equalsIgnoreCase(st)) {
                                mainHandler.post(() -> {
                                    if (!isConnected && !isDestroyed) {
                                        tvCallStatus.setText("Ringing...");
                                        startRingbackToneIfNeeded();
                                    }
                                });
                            } else if ("connected".equalsIgnoreCase(st)) {
                                mainHandler.post(() -> onCallConnected());
                                return;
                            } else if ("rejected".equalsIgnoreCase(st) || "busy".equalsIgnoreCase(st) || "ended".equalsIgnoreCase(st) || "missed".equalsIgnoreCase(st)) {
                                mainHandler.post(() -> {
                                    stopOutgoingTone();
                                    String msg = "rejected".equalsIgnoreCase(st) ? "Call declined" : ("busy".equalsIgnoreCase(st) ? "User busy" : "Call ended");
                                    tvCallStatus.setText(msg);
                                    Toast.makeText(CallActivity.this, msg, Toast.LENGTH_SHORT).show();
                                    ActiveCallManager.getInstance().endCall();
                                    mainHandler.postDelayed(() -> finish(), 1000);
                                });
                                return;
                            }
                        }
                    } catch (Exception ignored) {}
                    if (!isDestroyed && !isConnected) mainHandler.postDelayed(pollStatusRunnable, 650);
                }
            });
        }
    };

    private void startCallerPolling() {
        mainHandler.postDelayed(pollStatusRunnable, 500);
    }

    private void onCallConnected() {
        if (isConnected || isDestroyed) return;
        isConnected = true;
        stopOutgoingTone();

        tvCallStatus.setTextColor(android.graphics.Color.parseColor("#22C55E"));
        tvCallStatus.setText("00:00");
        mainHandler.post(timerRunnable);

        if ("video".equalsIgnoreCase(callType) && cardLocalPip != null && !isInPipMode) {
            cardLocalPip.setVisibility(View.VISIBLE);
            if (surfaceLocalCamera != null && !usingLegacyFallback) {
                surfaceLocalCamera.setVisibility(View.VISIBLE);
            }
        }
        if (tvEncryptionNote != null) {
            tvEncryptionNote.setText("Connecting WebRTC...");
        }

        ActiveCallManager.getInstance().startMedia(this, surfaceLocalCamera, surfaceRemoteVideo, callMediaListener, webRtcListener);
        startEndCallWatcher();
        if ("video".equalsIgnoreCase(callType) && usingLegacyFallback) {
            startHttpVideoFallbackPoller();
        }
    }

    private final Runnable endWatcherRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyed) return;
            String url = ChatApiClient.getBaseUrl(CallActivity.this) + "/api/call/status?callId=" + callId;
            Request req = ChatApiClient.authedBuilder(CallActivity.this, url).build();
            httpClient.newCall(req).enqueue(new Callback() {
                @Override
                public void onFailure(Call call, IOException e) {
                    if (!isDestroyed) mainHandler.postDelayed(endWatcherRunnable, 2000);
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    if (isDestroyed) {
                        response.close();
                        return;
                    }
                    try (Response r = response) {
                        if (r.isSuccessful() && r.body() != null) {
                            String body = r.body().string();
                            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
                            String st = json.has("status") ? json.get("status").getAsString() : "";
                            if ("ended".equalsIgnoreCase(st)) {
                                mainHandler.post(() -> {
                                    tvCallStatus.setText("Call ended");
                                    Toast.makeText(CallActivity.this, "Call ended", Toast.LENGTH_SHORT).show();
                                    endCall(false);
                                });
                                return;
                            }
                        }
                    } catch (Exception ignored) {}
                    if (!isDestroyed) mainHandler.postDelayed(endWatcherRunnable, 2000);
                }
            });
        }
    };

    private void startEndCallWatcher() {
        mainHandler.postDelayed(endWatcherRunnable, 2000);
    }

    private void startHttpVideoFallbackPoller() {
        Runnable fetchFallbackTask = new Runnable() {
            @Override
            public void run() {
                if (isDestroyed) return;
                // Only poll HTTP when WebSocket relay is unavailable
                if (!ActiveCallManager.getInstance().isCallActive()) return;
                boolean wsUp = isConnected && ActiveCallManager.getInstance().getNetworkTier() < 3 && isWsUpSafe();
                if (!wsUp && peerId != null && !peerId.isEmpty() && !isFetchingRemoteFallback) {
                    isFetchingRemoteFallback = true;
                    String url = ChatApiClient.getBaseUrl(CallActivity.this) + "/api/call/frame?callId=" + callId + "&senderId=" + peerId;
                    httpClient.newCall(ChatApiClient.authedBuilder(CallActivity.this, url).build()).enqueue(new Callback() {
                        @Override
                        public void onFailure(Call call, IOException e) {
                            isFetchingRemoteFallback = false;
                        }
                        @Override
                        public void onResponse(Call call, Response response) throws IOException {
                            try (Response r = response) {
                                if (!isDestroyed && r.isSuccessful() && r.body() != null) {
                                    JsonObject json = JsonParser.parseString(r.body().string()).getAsJsonObject();
                                    if (json.has("hasFrame") && json.get("hasFrame").getAsBoolean() && json.has("frame")) {
                                        byte[] bytes = Base64.decode(json.get("frame").getAsString(), Base64.DEFAULT);
                                        callMediaListener.onRemoteVideoFrame(bytes);
                                    }
                                }
                            } catch (Exception ignored) {}
                            isFetchingRemoteFallback = false;
                        }
                    });
                }
                if (!isDestroyed) frameHandler.postDelayed(this, 320);
            }
        };
        frameHandler.postDelayed(fetchFallbackTask, 600);
    }

    private boolean isWsUpSafe() {
        // Video streams over WebSocket whenever WebSocket connected; HTTP loop backs off automatically
        return ActiveCallManager.getInstance().isWsMediaConnected();
    }

    private void toggleMute() {
        isMuted = !isMuted;
        ActiveCallManager.getInstance().setMuted(this, isMuted);
        ActiveCallManager.getInstance().sendMediaState(isMuted, isCameraEnabled);
        updateMuteUi();
    }

    private void updateMuteUi() {
        if (btnMute == null) return;
        btnMute.setImageResource(isMuted ? R.drawable.ic_mic_off : R.drawable.ic_mic);
        btnMute.getBackground().mutate().setTint(isMuted ? android.graphics.Color.parseColor("#EF4444") : android.graphics.Color.parseColor("#40202C33"));
    }

    private void toggleSpeaker() {
        boolean hasBluetooth = hasOutputDeviceType(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO, android.media.AudioDeviceInfo.TYPE_BLE_HEADSET);
        boolean hasHeadset = hasOutputDeviceType(android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_USB_HEADSET);
        if (!hasBluetooth && !hasHeadset) {
            currentAudioRoute = (currentAudioRoute == ROUTE_SPEAKER) ? ROUTE_EARPIECE : ROUTE_SPEAKER;
            applyAudioRoute(currentAudioRoute);
            return;
        }
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Integer> routes = new java.util.ArrayList<>();
        labels.add("Speaker" + (currentAudioRoute == ROUTE_SPEAKER ? "  ✓" : ""));
        routes.add(ROUTE_SPEAKER);
        labels.add("Earpiece" + (currentAudioRoute == ROUTE_EARPIECE ? "  ✓" : ""));
        routes.add(ROUTE_EARPIECE);
        if (hasBluetooth) {
            labels.add("Bluetooth" + (currentAudioRoute == ROUTE_BLUETOOTH ? "  ✓" : ""));
            routes.add(ROUTE_BLUETOOTH);
        }
        if (hasHeadset) {
            labels.add("Wired Headset" + (currentAudioRoute == ROUTE_HEADSET ? "  ✓" : ""));
            routes.add(ROUTE_HEADSET);
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Audio output")
                .setItems(labels.toArray(new String[0]), (d, which) -> applyAudioRoute(routes.get(which)))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private boolean hasOutputDeviceType(int... types) {
        if (audioManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false;
        try {
            android.media.AudioDeviceInfo[] devs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (android.media.AudioDeviceInfo dev : devs) {
                int dt = dev.getType();
                for (int t : types) {
                    if (dt == t) return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void applyAudioRoute(int route) {
        currentAudioRoute = route;
        isSpeakerOn = (route == ROUTE_SPEAKER);
        if (audioManager != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    int[] desired = route == ROUTE_BLUETOOTH
                            ? new int[]{android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO, android.media.AudioDeviceInfo.TYPE_BLE_HEADSET}
                            : route == ROUTE_HEADSET
                            ? new int[]{android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_USB_HEADSET}
                            : route == ROUTE_SPEAKER
                            ? new int[]{android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER}
                            : new int[]{android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE};
                    boolean matched = false;
                    for (android.media.AudioDeviceInfo info : audioManager.getAvailableCommunicationDevices()) {
                        for (int t : desired) {
                            if (info.getType() == t) {
                                audioManager.setCommunicationDevice(info);
                                matched = true;
                                break;
                            }
                        }
                        if (matched) break;
                    }
                    if (!matched && route == ROUTE_SPEAKER) {
                        audioManager.setSpeakerphoneOn(true);
                    }
                } else {
                    if (route == ROUTE_BLUETOOTH) {
                        audioManager.setSpeakerphoneOn(false);
                        audioManager.startBluetoothSco();
                        audioManager.setBluetoothScoOn(true);
                    } else {
                        try {
                            audioManager.setBluetoothScoOn(false);
                            audioManager.stopBluetoothSco();
                        } catch (Exception ignored) {}
                        audioManager.setSpeakerphoneOn(route == ROUTE_SPEAKER);
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "applyAudioRoute failed: " + e.getMessage());
            }
        }
        updateSpeakerUi();
    }

    private void updateSpeakerUi() {
        int iconRes;
        int tintHex;
        switch (currentAudioRoute) {
            case ROUTE_BLUETOOTH:
                iconRes = R.drawable.ic_bluetooth;
                tintHex = 0xFF3B82F6;
                break;
            case ROUTE_HEADSET:
                iconRes = R.drawable.ic_headset;
                tintHex = 0xFF22C55E;
                break;
            case ROUTE_SPEAKER:
                iconRes = R.drawable.ic_volume_up;
                tintHex = 0xFF22C55E;
                break;
            default:
                iconRes = R.drawable.ic_volume_off;
                tintHex = 0x40202C33;
                break;
        }
        btnSpeaker.setImageResource(iconRes);
        btnSpeaker.getBackground().mutate().setTint(tintHex);
    }

    private void flipCamera() {
        if (!usingLegacyFallback && ActiveCallManager.getInstance().isWebRtcActive()) {
            ActiveCallManager.getInstance().switchWebRtcCamera(isFront -> runOnUiThread(() -> {
                if (isDestroyed) return;
                isFrontCamera = isFront;
                Toast.makeText(CallActivity.this, isFront ? "Front camera" : "Back camera", Toast.LENGTH_SHORT).show();
            }));
            return;
        }
        isFrontCamera = !isFrontCamera;
        if (textureLocalCamera != null && textureLocalCamera.isAvailable()) {
            configureTransform(textureLocalCamera.getWidth(), textureLocalCamera.getHeight());
        }
        openCamera();
        Toast.makeText(this, isFrontCamera ? "Front camera" : "Back camera", Toast.LENGTH_SHORT).show();
    }

    private void toggleVideo() {
        isCameraEnabled = !isCameraEnabled;
        if (!usingLegacyFallback && ActiveCallManager.getInstance().isWebRtcActive()) {
            ActiveCallManager.getInstance().setWebRtcCameraEnabled(isCameraEnabled);
            cardLocalPip.setVisibility(View.VISIBLE);
            if (surfaceLocalCamera != null) {
                surfaceLocalCamera.setVisibility(isCameraEnabled && !isInPipMode ? View.VISIBLE : View.GONE);
            }
            ivLocalCamOff.setVisibility(isCameraEnabled ? View.GONE : View.VISIBLE);
            btnToggleCam.setImageResource(isCameraEnabled ? R.drawable.ic_videocall : R.drawable.ic_videocam_off);
            btnToggleCam.getBackground().mutate().setTint(android.graphics.Color.parseColor(isCameraEnabled ? "#40202C33" : "#EF4444"));
            return;
        }
        if (isCameraEnabled) {
            openCamera();
            cardLocalPip.setVisibility(View.VISIBLE);
            ivLocalCamOff.setVisibility(View.GONE);
            btnToggleCam.setImageResource(R.drawable.ic_videocall);
            btnToggleCam.getBackground().mutate().setTint(android.graphics.Color.parseColor("#40202C33"));
        } else {
            closeCamera();
            ivLocalCamOff.setVisibility(View.VISIBLE);
            btnToggleCam.setImageResource(R.drawable.ic_videocam_off);
            btnToggleCam.getBackground().mutate().setTint(android.graphics.Color.parseColor("#EF4444"));
        }
        ActiveCallManager.getInstance().sendMediaState(isMuted, isCameraEnabled);
    }

    private void stopOutgoingTone() {
        try {
            if (outgoingTone != null) {
                outgoingTone.stopTone();
                outgoingTone.release();
                outgoingTone = null;
            }
        } catch (Exception ignored) {}
    }

    private void endCall(boolean notifyBackend) {
        if (isDestroyed) return;
        isDestroyed = true;
        if (!isConnected) {
            ChatNotificationManager.getInstance().setCallSignalListener(null);
        }
        ActiveCallManager.getInstance().endCall();
        stopOutgoingTone();
        closeCamera();
        stopVideoBackgroundThread();

        if (audioManager != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try { audioManager.clearCommunicationDevice(); } catch (Exception ignored) {}
            }
            audioManager.setMode(AudioManager.MODE_NORMAL);
            audioManager.setSpeakerphoneOn(false);
        }

        if (notifyBackend && callId != null && !callId.isEmpty()) {
            String url = ChatApiClient.getBaseUrl(this) + "/api/call/end";
            JsonObject json = new JsonObject();
            json.addProperty("callId", callId);
            json.addProperty("userId", currentUserId);

            RequestBody body = RequestBody.create(json.toString(), MediaType.parse("application/json; charset=utf-8"));
            Request req = ChatApiClient.authedBuilder(this, url).post(body).build();
            httpClient.newCall(req).enqueue(new Callback() {
                @Override
                public void onFailure(Call call, IOException e) {}
                @Override
                public void onResponse(Call call, Response response) {
                    try { if (response.body() != null) response.body().close(); } catch (Exception ignored) {}
                }
            });
        }

        finish();
    }

    @Override
    public void onBackPressed() {
        minimizeCall();
    }

    @Override
    protected void onDestroy() {
        isDestroyed = true;
        if (isFinishing() && !isConnected) {
            ChatNotificationManager.getInstance().setCallSignalListener(null);
        }
        stopOutgoingTone();
        closeCamera();
        stopVideoBackgroundThread();
        decodeExecutor.shutdownNow();
        mainHandler.removeCallbacksAndMessages(null);
        frameHandler.removeCallbacksAndMessages(null);
        if (audioManager != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try { audioManager.clearCommunicationDevice(); } catch (Exception ignored) {}
            }
            audioManager.setMode(AudioManager.MODE_NORMAL);
            audioManager.setSpeakerphoneOn(false);
        }
        super.onDestroy();
    }
}
