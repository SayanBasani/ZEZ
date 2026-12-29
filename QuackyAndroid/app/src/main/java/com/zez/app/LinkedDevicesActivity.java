package com.zez.app;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.text.InputType;
import android.util.Size;
import android.view.LayoutInflater;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.zez.app.theme.ThemeManager;
import com.zez.app.util.ChatApiClient;
import com.zez.app.util.ChatPreferencesHelper;
import com.zez.app.util.WebQrPayloadParser;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Linked Web Devices screen for QuackyAndroid:
 * - Live Camera2 + ZXing QR code scanner for pairing Quacky Web (/chat)
 * - Manual pairing code dialog fallback
 * - Explicit user confirmation before approving a browser session
 * - View & revoke individual or all linked browser sessions
 */
public class LinkedDevicesActivity extends AppCompatActivity {
    private static final int REQ_CAMERA = 4102;

    private MaterialButton btnScanQr;
    private MaterialButton btnUploadQr;
    private MaterialButton btnManualCode;
    private final ActivityResultLauncher<String> pickQrImageLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::handlePickedQrImageUri);
    private View scannerContainer;
    private TextureView tvCameraPreview;
    private TextView btnLogoutAll;
    private ProgressBar pbLoading;
    private TextView tvEmpty;
    private RecyclerView rvDevices;

    private LinkedDevicesAdapter adapter;
    private final List<ChatApiClient.LinkedWebDevice> devices = new ArrayList<>();

    // Camera2 QR scanner state
    private boolean isScanning = false;
    private boolean isApproving = false;
    private HandlerThread bgThread;
    private Handler bgHandler;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private ImageReader imageReader;
    private MultiFormatReader qrReader;
    private long lastDecodeAttemptMs = 0L;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(ThemeManager.wrapContext(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_linked_devices);

        qrReader = new MultiFormatReader();
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));
        qrReader.setHints(hints);

        ImageButton btnBack = findViewById(R.id.btn_linked_back);
        ImageButton btnRefresh = findViewById(R.id.btn_linked_refresh);
        btnScanQr = findViewById(R.id.btn_link_device_scan);
        btnUploadQr = findViewById(R.id.btn_link_device_gallery);
        btnManualCode = findViewById(R.id.btn_link_device_manual);
        scannerContainer = findViewById(R.id.layout_qr_scanner_container);
        tvCameraPreview = findViewById(R.id.tv_qr_camera_preview);
        btnLogoutAll = findViewById(R.id.btn_logout_all_web);
        pbLoading = findViewById(R.id.pb_linked_devices);
        tvEmpty = findViewById(R.id.tv_linked_empty);
        rvDevices = findViewById(R.id.rv_linked_devices);

        btnBack.setOnClickListener(v -> finish());
        btnRefresh.setOnClickListener(v -> loadLinkedDevices());

        adapter = new LinkedDevicesAdapter(devices, this::confirmRevokeDevice);
        rvDevices.setLayoutManager(new LinearLayoutManager(this));
        rvDevices.setAdapter(adapter);

        btnScanQr.setOnClickListener(v -> {
            if (!ChatPreferencesHelper.isChatRegistered(this)) {
                Toast.makeText(this, "Set up your chat profile first before linking a browser.", Toast.LENGTH_LONG).show();
                return;
            }
            if (isScanning) {
                stopScanner();
            } else {
                startScannerWithPermission();
            }
        });

        btnUploadQr.setOnClickListener(v -> {
            if (!ChatPreferencesHelper.isChatRegistered(this)) {
                Toast.makeText(this, "Set up your chat profile first before linking a browser.", Toast.LENGTH_LONG).show();
                return;
            }
            if (isScanning) stopScanner();
            pickQrImageLauncher.launch("image/*");
        });

        btnManualCode.setOnClickListener(v -> {
            if (!ChatPreferencesHelper.isChatRegistered(this)) {
                Toast.makeText(this, "Set up your chat profile first before linking a browser.", Toast.LENGTH_LONG).show();
                return;
            }
            showManualPairingDialog();
        });

        btnLogoutAll.setOnClickListener(v -> confirmLogoutAll());
        loadLinkedDevices();
    }

    private void loadLinkedDevices() {
        pbLoading.setVisibility(View.VISIBLE);
        tvEmpty.setVisibility(View.GONE);
        ChatApiClient.getLinkedWebDevices(this, new ChatApiClient.ChatCallback<List<ChatApiClient.LinkedWebDevice>>() {
            @Override
            public void onSuccess(List<ChatApiClient.LinkedWebDevice> result) {
                pbLoading.setVisibility(View.GONE);
                devices.clear();
                if (result != null) devices.addAll(result);
                adapter.notifyDataSetChanged();
                boolean hasAny = !devices.isEmpty();
                tvEmpty.setVisibility(hasAny ? View.GONE : View.VISIBLE);
                btnLogoutAll.setVisibility(hasAny ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onError(String errorMessage) {
                pbLoading.setVisibility(View.GONE);
                tvEmpty.setVisibility(devices.isEmpty() ? View.VISIBLE : View.GONE);
                Toast.makeText(LinkedDevicesActivity.this, errorMessage, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void startScannerWithPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        startScanner();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startScanner();
            } else {
                Toast.makeText(this, "Camera permission denied. You can still use Paste Code.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void startScanner() {
        isScanning = true;
        btnScanQr.setText("Close Scanner");
        scannerContainer.setVisibility(View.VISIBLE);
        startBgThread();
        if (tvCameraPreview.isAvailable()) {
            openBackCamera(tvCameraPreview.getWidth(), tvCameraPreview.getHeight());
        } else {
            tvCameraPreview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
                    if (isScanning) openBackCamera(width, height);
                }

                @Override public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {}
                @Override public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) { return true; }
                @Override public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {}
            });
        }
    }

    private void stopScanner() {
        isScanning = false;
        btnScanQr.setText("Scan QR Code");
        scannerContainer.setVisibility(View.GONE);
        closeCamera();
        stopBgThread();
    }

    private void startBgThread() {
        if (bgThread == null) {
            bgThread = new HandlerThread("QuackyQrCamera");
            bgThread.start();
            bgHandler = new Handler(bgThread.getLooper());
        }
    }

    private void stopBgThread() {
        if (bgThread != null) {
            bgThread.quitSafely();
            try {
                bgThread.join(400);
            } catch (InterruptedException ignored) {}
            bgThread = null;
            bgHandler = null;
        }
    }

    private void openBackCamera(int width, int height) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        CameraManager mgr = (CameraManager) getSystemService(CAMERA_SERVICE);
        if (mgr == null) return;
        try {
            String targetId = null;
            for (String cid : mgr.getCameraIdList()) {
                CameraCharacteristics ch = mgr.getCameraCharacteristics(cid);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    targetId = cid;
                    break;
                }
            }
            if (targetId == null && mgr.getCameraIdList().length > 0) {
                targetId = mgr.getCameraIdList()[0];
            }
            if (targetId == null) {
                Toast.makeText(this, "No camera available. Use Paste Code instead.", Toast.LENGTH_SHORT).show();
                stopScanner();
                return;
            }

            CameraCharacteristics chars = mgr.getCameraCharacteristics(targetId);
            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size previewSize = new Size(640, 480);
            if (map != null) {
                Size[] choices = map.getOutputSizes(SurfaceTexture.class);
                if (choices != null && choices.length > 0) {
                    for (Size s : choices) {
                        if (s.getWidth() <= 1280 && s.getHeight() <= 960) {
                            previewSize = s;
                            break;
                        }
                    }
                }
            }

            imageReader = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2);
            imageReader.setOnImageAvailableListener(reader -> {
                Image img = null;
                try {
                    img = reader.acquireLatestImage();
                    if (img == null || !isScanning || isApproving) return;
                    long now = System.currentTimeMillis();
                    if (now - lastDecodeAttemptMs < 180L) return;
                    lastDecodeAttemptMs = now;
                    decodeYuvQr(img);
                } catch (Exception ignored) {
                } finally {
                    if (img != null) img.close();
                }
            }, bgHandler);

            final Size chosen = previewSize;
            mgr.openCamera(targetId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(@NonNull CameraDevice camera) {
                    cameraDevice = camera;
                    startPreviewSession(chosen);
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
            }, bgHandler);
        } catch (Exception e) {
            Toast.makeText(this, "Camera unavailable: use Paste Code.", Toast.LENGTH_SHORT).show();
            stopScanner();
        }
    }

    private void startPreviewSession(Size size) {
        if (cameraDevice == null || !tvCameraPreview.isAvailable()) return;
        try {
            SurfaceTexture texture = tvCameraPreview.getSurfaceTexture();
            if (texture == null) return;
            texture.setDefaultBufferSize(size.getWidth(), size.getHeight());
            Surface previewSurface = new Surface(texture);
            Surface readerSurface = imageReader.getSurface();

            CaptureRequest.Builder reqBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            reqBuilder.addTarget(previewSurface);
            reqBuilder.addTarget(readerSurface);
            reqBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);

            cameraDevice.createCaptureSession(Arrays.asList(previewSurface, readerSurface),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(@NonNull CameraCaptureSession session) {
                            captureSession = session;
                            try {
                                session.setRepeatingRequest(reqBuilder.build(), null, bgHandler);
                            } catch (Exception ignored) {}
                        }

                        @Override
                        public void onConfigureFailed(@NonNull CameraCaptureSession session) {}
                    }, bgHandler);
        } catch (Exception ignored) {}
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
            if (imageReader != null) {
                imageReader.close();
                imageReader = null;
            }
        } catch (Exception ignored) {}
    }

    private void decodeYuvQr(Image image) {
        Image.Plane yPlane = image.getPlanes()[0];
        ByteBuffer buf = yPlane.getBuffer();
        int width = image.getWidth();
        int height = image.getHeight();
        int rowStride = yPlane.getRowStride();
        byte[] data = new byte[width * height];

        if (rowStride == width) {
            buf.get(data, 0, data.length);
        } else {
            byte[] rowBuf = new byte[rowStride];
            for (int r = 0; r < height; r++) {
                buf.get(rowBuf, 0, Math.min(rowStride, buf.remaining()));
                System.arraycopy(rowBuf, 0, data, r * width, width);
            }
        }

        PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(
                data, width, height, 0, 0, width, height, false);
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));
        try {
            Result res = qrReader.decodeWithState(bitmap);
            if (res != null && res.getText() != null) {
                handleScannedPayload(res.getText());
            }
        } catch (Exception ignored) {
        } finally {
            qrReader.reset();
        }
    }

    private void handleScannedPayload(String rawText) {
        ChatApiClient.QrPairChallenge challenge = ChatApiClient.parseWebQrPayload(rawText);
        runOnUiThread(() -> {
            if (challenge == null) {
                Toast.makeText(this, "Not a valid Quacky Web QR code.", Toast.LENGTH_SHORT).show();
                return;
            }
            stopScanner();
            confirmApproveChallenge(challenge);
        });
    }

    private void handlePickedQrImageUri(@Nullable Uri uri) {
        if (uri == null) return;
        pbLoading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String decodedText = decodeQrFromImageUri(uri);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                pbLoading.setVisibility(View.GONE);
                if (decodedText == null || decodedText.trim().isEmpty()) {
                    Toast.makeText(this, "No QR code found in that image.", Toast.LENGTH_SHORT).show();
                    return;
                }
                handleScannedPayload(decodedText);
            });
        }, "qr-gallery-decode").start();
    }

    @Nullable
    private String decodeQrFromImageUri(@NonNull Uri uri) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            int sample = 1;
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxDim / sample > 1400) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bitmap;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                bitmap = BitmapFactory.decodeStream(is, null, opts);
            }
            if (bitmap == null) return null;
            try {
                int[] angles = new int[]{0, 90, 180, 270};
                for (int angle : angles) {
                    Bitmap candidate = bitmap;
                    if (angle != 0) {
                        Matrix m = new Matrix();
                        m.postRotate(angle);
                        candidate = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), m, true);
                    }
                    try {
                        int w = candidate.getWidth();
                        int h = candidate.getHeight();
                        int[] pixels = new int[w * h];
                        candidate.getPixels(pixels, 0, w, 0, 0, w, h);
                        String decoded = WebQrPayloadParser.decodeQrFromArgbPixels(pixels, w, h);
                        if (decoded != null) return decoded;
                    } finally {
                        if (candidate != bitmap) {
                            candidate.recycle();
                        }
                    }
                }
                return null;
            } finally {
                bitmap.recycle();
            }
        } catch (Exception ignored) {
            return null;
        }
    }

    private void showManualPairingDialog() {
        EditText et = new EditText(this);
        et.setHint("quacky://link?cid=...");
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout wrap = new android.widget.FrameLayout(this);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(et);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Paste Pairing Code")
                .setMessage("Copy the pairing code shown under the QR code in Quacky Web and paste it here.")
                .setView(wrap)
                .setPositiveButton("Continue", (d, w) -> {
                    String raw = et.getText() != null ? et.getText().toString() : "";
                    ChatApiClient.QrPairChallenge parsed = ChatApiClient.parseWebQrPayload(raw);
                    if (parsed == null) {
                        Toast.makeText(this, "Invalid pairing code.", Toast.LENGTH_SHORT).show();
                    } else {
                        confirmApproveChallenge(parsed);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmApproveChallenge(ChatApiClient.QrPairChallenge challenge) {
        if (isApproving) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle("Link Quacky Web?")
                .setMessage("Approving this QR code signs the browser into your Quacky chats until you log it out from Linked Devices.")
                .setPositiveButton("Link Browser", (d, w) -> executeApprove(challenge))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void executeApprove(ChatApiClient.QrPairChallenge challenge) {
        isApproving = true;
        pbLoading.setVisibility(View.VISIBLE);
        ChatApiClient.approveWebQrChallenge(this, challenge.challengeId, challenge.nonce, new ChatApiClient.ChatCallback<String>() {
            @Override
            public void onSuccess(String browserLabel) {
                isApproving = false;
                pbLoading.setVisibility(View.GONE);
                Toast.makeText(LinkedDevicesActivity.this, "Linked " + browserLabel, Toast.LENGTH_LONG).show();
                loadLinkedDevices();
            }

            @Override
            public void onError(String errorMessage) {
                isApproving = false;
                pbLoading.setVisibility(View.GONE);
                Toast.makeText(LinkedDevicesActivity.this, errorMessage, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void confirmRevokeDevice(ChatApiClient.LinkedWebDevice dev) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Log out " + dev.browserLabel + "?")
                .setMessage("This browser will immediately lose access to your Quacky chats.")
                .setPositiveButton("Log out", (d, w) -> {
                    ChatApiClient.revokeLinkedWebDevice(this, dev.id, new ChatApiClient.ChatCallback<Boolean>() {
                        @Override
                        public void onSuccess(Boolean ok) {
                            Toast.makeText(LinkedDevicesActivity.this, "Logged out " + dev.browserLabel, Toast.LENGTH_SHORT).show();
                            loadLinkedDevices();
                        }

                        @Override
                        public void onError(String errorMessage) {
                            Toast.makeText(LinkedDevicesActivity.this, errorMessage, Toast.LENGTH_SHORT).show();
                        }
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmLogoutAll() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Log out all web devices?")
                .setMessage("All browsers currently linked to your account will be signed out immediately.")
                .setPositiveButton("Log out all", (d, w) -> {
                    ChatApiClient.revokeAllLinkedWebDevices(this, new ChatApiClient.ChatCallback<Boolean>() {
                        @Override
                        public void onSuccess(Boolean ok) {
                            Toast.makeText(LinkedDevicesActivity.this, "All linked browsers logged out.", Toast.LENGTH_SHORT).show();
                            loadLinkedDevices();
                        }

                        @Override
                        public void onError(String errorMessage) {
                            Toast.makeText(LinkedDevicesActivity.this, errorMessage, Toast.LENGTH_SHORT).show();
                        }
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (isScanning) stopScanner();
    }

    private static String formatRelativeTime(String iso) {
        if (iso == null || iso.isEmpty()) return "Active";
        try {
            SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            parser.setTimeZone(TimeZone.getTimeZone("UTC"));
            String prefix = iso.length() >= 19 ? iso.substring(0, 19) : iso;
            Date parsed = parser.parse(prefix);
            if (parsed == null) return "Active";
            SimpleDateFormat out = new SimpleDateFormat("MMM d, h:mm a", Locale.getDefault());
            return "Last active " + out.format(parsed);
        } catch (Exception e) {
            return "Active";
        }
    }

    private static class LinkedDevicesAdapter extends RecyclerView.Adapter<LinkedDevicesAdapter.Holder> {
        interface OnLogoutClick {
            void onLogout(ChatApiClient.LinkedWebDevice device);
        }

        private final List<ChatApiClient.LinkedWebDevice> items;
        private final OnLogoutClick listener;

        LinkedDevicesAdapter(List<ChatApiClient.LinkedWebDevice> items, OnLogoutClick listener) {
            this.items = items;
            this.listener = listener;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_linked_device, parent, false);
            return new Holder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            ChatApiClient.LinkedWebDevice d = items.get(position);
            h.tvName.setText(d.browserLabel);
            h.tvLastActive.setText(formatRelativeTime(d.lastActiveAt != null && !d.lastActiveAt.isEmpty() ? d.lastActiveAt : d.createdAt));
            h.btnLogout.setOnClickListener(v -> listener.onLogout(d));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class Holder extends RecyclerView.ViewHolder {
            final TextView tvName;
            final TextView tvLastActive;
            final MaterialButton btnLogout;

            Holder(@NonNull View itemView) {
                super(itemView);
                tvName = itemView.findViewById(R.id.tv_linked_browser_name);
                tvLastActive = itemView.findViewById(R.id.tv_linked_last_active);
                btnLogout = itemView.findViewById(R.id.btn_linked_logout_one);
            }
        }
    }
}
