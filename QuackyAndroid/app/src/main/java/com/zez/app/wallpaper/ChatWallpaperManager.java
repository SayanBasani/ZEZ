package com.zez.app.wallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.zez.app.R;
import com.zez.app.theme.ThemeManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Centralized Chat Wallpaper Engine.
 * Handles effective wallpaper resolution (per-chat override -> global -> system default),
 * drawable/image rendering, brightness & dim overlays, and background-thread gallery import.
 */
public final class ChatWallpaperManager {

    private static final int MAX_IMPORT_DIMENSION = 1600;
    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public interface ImportCallback {
        void onSuccess(@NonNull ChatWallpaperModel importedModel);
        void onError(@NonNull String message);
    }

    private ChatWallpaperManager() {}

    @Nullable
    public static String resolveConversationKey(@Nullable String conversationId, @Nullable String otherUserId) {
        if (conversationId != null && !conversationId.trim().isEmpty()) {
            return conversationId.trim();
        }
        if (otherUserId != null && !otherUserId.trim().isEmpty()) {
            return "user_" + otherUserId.trim();
        }
        return null;
    }

    @NonNull
    public static ChatWallpaperModel getEffectiveWallpaper(@NonNull Context context, @Nullable String conversationKey) {
        return WallpaperPreferences.getEffectiveWallpaper(context, conversationKey);
    }

    @NonNull
    public static ChatWallpaperModel getWallpaperForConversation(@NonNull Context context, @Nullable String conversationId) {
        return getEffectiveWallpaper(context, conversationId);
    }

    @NonNull
    public static ChatWallpaperModel getGlobalWallpaper(@NonNull Context context) {
        return WallpaperPreferences.getGlobalWallpaper(context);
    }

    public static void setGlobalWallpaper(@NonNull Context context, @Nullable ChatWallpaperModel model) {
        WallpaperPreferences.setGlobalWallpaper(context, model);
    }

    public static void setConversationWallpaper(@NonNull Context context,
                                                @Nullable String conversationKey,
                                                @Nullable ChatWallpaperModel model) {
        WallpaperPreferences.setConversationWallpaper(context, conversationKey, model);
    }

    public static void resetConversationWallpaper(@NonNull Context context, @Nullable String conversationKey) {
        WallpaperPreferences.resetConversationWallpaper(context, conversationKey);
    }

    public static void resetGlobalWallpaper(@NonNull Context context) {
        WallpaperPreferences.resetGlobalWallpaper(context);
    }

    public static boolean hasConversationOverride(@NonNull Context context, @Nullable String conversationKey) {
        return WallpaperPreferences.hasConversationOverride(context, conversationKey);
    }

    /**
     * Applies a wallpaper configuration to a chat or preview container.
     * Supports SOLID, GRADIENT, BUILTIN_IMAGE, DOODLE, CUSTOM_IMAGE, and SYSTEM_DEFAULT.
     */
    public static void applyWallpaper(@NonNull Context context,
                                      @Nullable ImageView ivBackground,
                                      @Nullable View dimOverlay,
                                      @Nullable View rootFallback,
                                      @Nullable ChatWallpaperModel config) {
        applyWallpaper(context, ivBackground, dimOverlay, rootFallback, config, ThemeManager.isDarkMode(context));
    }

    public static void applyWallpaper(@NonNull Context context,
                                      @Nullable ImageView ivBackground,
                                      @Nullable View dimOverlay,
                                      @Nullable View rootFallback,
                                      @Nullable ChatWallpaperModel config,
                                      boolean isDarkMode) {
        ChatWallpaperModel model = config != null ? config : ChatWallpaperModel.systemDefault();

        if (dimOverlay != null) {
            float userDim = model.getDimOverlay(isDarkMode);
            float dim = computeEffectiveDim(userDim, isDarkMode, !model.isDarkFriendly(), model.getType());
            dimOverlay.setVisibility(dim > 0.005f ? View.VISIBLE : View.GONE);
            dimOverlay.setAlpha(dim);
        }

        if (model.getType() == ChatWallpaperModel.Type.SYSTEM_DEFAULT) {
            Drawable defaultDoodle = buildDefaultDoodleDrawable(context, isDarkMode);
            if (ivBackground != null) {
                ivBackground.setColorFilter(null);
                ivBackground.setScaleType(ImageView.ScaleType.CENTER_CROP);
                ivBackground.setImageDrawable(defaultDoodle);
                ivBackground.setVisibility(View.VISIBLE);
                if (rootFallback != null) {
                    rootFallback.setBackground(null);
                }
            } else if (rootFallback != null) {
                rootFallback.setBackground(defaultDoodle);
            }
            return;
        }

        if (model.getType() == ChatWallpaperModel.Type.CUSTOM_IMAGE) {
            applyCustomImage(context, ivBackground, rootFallback, model, isDarkMode);
            return;
        }

        Drawable drawable = buildDrawable(context, model, isDarkMode);
        applyBrightnessFilter(drawable, computeEffectiveBrightness(model.getBrightness(), isDarkMode, model.getType()));

        if (ivBackground != null) {
            ivBackground.setColorFilter(null);
            ivBackground.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ivBackground.setImageDrawable(drawable);
            ivBackground.setVisibility(View.VISIBLE);
            if (rootFallback != null) {
                rootFallback.setBackground(null);
            }
        } else if (rootFallback != null) {
            rootFallback.setBackground(drawable);
        }
    }

    /**
     * Renders a compact preview thumbnail for grid cards.
     */
    public static void applyThumbnail(@NonNull Context context,
                                      @NonNull ImageView ivThumb,
                                      @NonNull ChatWallpaperModel model) {
        ivThumb.setColorFilter(null);
        if (model.getType() == ChatWallpaperModel.Type.SYSTEM_DEFAULT) {
            ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ivThumb.setImageDrawable(buildDefaultDoodleDrawable(context, ThemeManager.isDarkMode(context)));
            return;
        }
        if (model.getType() == ChatWallpaperModel.Type.CUSTOM_IMAGE && model.getImageUri() != null) {
            ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Glide.with(context.getApplicationContext())
                    .load(Uri.parse(model.getImageUri()))
                    .override(240, 320)
                    .centerCrop()
                    .error(R.drawable.bg_chat_theme_default)
                    .into(ivThumb);
            return;
        }
        ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivThumb.setImageDrawable(buildDrawable(context, model, model.isDarkFriendly()));
    }

    @NonNull
    public static Drawable buildDrawable(@NonNull Context context, @NonNull ChatWallpaperModel model) {
        return buildDrawable(context, model, false);
    }

    @NonNull
    public static Drawable buildDrawable(@NonNull Context context, @NonNull ChatWallpaperModel model, boolean isDarkMode) {
        int primary = model.getPrimaryColor();
        int secondary = model.getSecondaryColor();
        float intensity = model.getPatternIntensity();

        String variantId = WallpaperThemeAdapter.resolveVariantId(model.getId(), isDarkMode);
        ChatWallpaperModel variant = variantId != null ? WallpaperRepository.findById(variantId) : null;
        if (variant != null) {
            primary = variant.getPrimaryColor();
            secondary = variant.getSecondaryColor();
        } else if (isDarkMode && !model.isDarkFriendly()) {
            primary = adaptColorForDarkMode(primary);
            secondary = adaptPatternAccentForDarkMode(secondary);
            intensity = intensity * 0.72f;
        } else if (!isDarkMode && model.isDarkFriendly()) {
            primary = WallpaperThemeAdapter.adaptColorForLightMode(primary);
            secondary = WallpaperThemeAdapter.adaptPatternAccentForLightMode(secondary);
        }

        switch (model.getType()) {
            case SOLID:
                return new ColorDrawable(primary);
            case GRADIENT:
                return new GradientDrawable(
                        mapGradientOrientation(model.getGradientDirection()),
                        new int[]{primary, secondary}
                );
            case DOODLE:
                return new DoodlePatternDrawable(
                        context,
                        model.getPatternId(),
                        primary,
                        secondary,
                        intensity
                );
            case BUILTIN_IMAGE:
                return new BuiltinSceneDrawable(
                        model.getBuiltinPresetId(),
                        primary,
                        secondary
                );
            case SYSTEM_DEFAULT:
            default:
                return buildDefaultDoodleDrawable(context, isDarkMode);
        }
    }

    /**
     * WhatsApp-inspired default chat background: subtle vector doodle tile that adapts cleanly
     * between warm sand in Light Mode and deep slate in Dark Mode.
     */
    @NonNull
    public static Drawable buildDefaultDoodleDrawable(@NonNull Context context, boolean isDarkMode) {
        int bgColor = isDarkMode ? Color.parseColor("#0B141A") : Color.parseColor("#EFEAE2");
        int patternColor = isDarkMode ? Color.parseColor("#2A3942") : Color.parseColor("#B8AFA3");
        float intensity = isDarkMode ? 0.55f : 0.42f;
        return new DoodlePatternDrawable(
                context,
                WallpaperRepository.DOODLE_CLASSIC_CHAT,
                bgColor,
                patternColor,
                intensity
        );
    }

    public static int adaptColorForDarkMode(int color) {
        return WallpaperThemeAdapter.adaptColorForDarkMode(color);
    }

    public static int adaptPatternAccentForDarkMode(int color) {
        return WallpaperThemeAdapter.adaptPatternAccentForDarkMode(color);
    }

    public static float computeEffectiveDim(float userDim, boolean isDarkMode, boolean isLightWallpaper, ChatWallpaperModel.Type type) {
        return WallpaperThemeAdapter.computeEffectiveDim(userDim, isDarkMode, isLightWallpaper, type);
    }

    public static float computeEffectiveBrightness(float userBrightness, boolean isDarkMode, ChatWallpaperModel.Type type) {
        return WallpaperThemeAdapter.computeEffectiveBrightness(userBrightness, isDarkMode, type);
    }

    private static void applyCustomImage(@NonNull Context context,
                                         @Nullable ImageView ivBackground,
                                         @Nullable View rootFallback,
                                         @NonNull ChatWallpaperModel model,
                                         boolean isDarkMode) {
        String uriStr = model.getImageUri();
        if (ivBackground == null || uriStr == null || uriStr.trim().isEmpty()) {
            if (rootFallback != null) rootFallback.setBackgroundResource(R.drawable.bg_chat_theme_default);
            return;
        }

        Uri uri = Uri.parse(uriStr);
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            File f = new File(uri.getPath());
            if (!f.exists() || !f.canRead()) {
                ivBackground.setVisibility(View.GONE);
                if (rootFallback != null) rootFallback.setBackgroundResource(R.drawable.bg_chat_theme_default);
                return;
            }
        }

        ivBackground.setVisibility(View.VISIBLE);
        ivBackground.setScaleType(mapScaleType(model.getScaleMode()));
        applyBrightnessFilter(ivBackground, computeEffectiveBrightness(model.getBrightness(), isDarkMode, model.getType()));
        if (rootFallback != null) {
            rootFallback.setBackground(null);
        }

        Glide.with(context.getApplicationContext())
                .load(uri)
                .listener(new RequestListener<Drawable>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e, Object m,
                                                Target<Drawable> target, boolean isFirstResource) {
                        ivBackground.post(() -> {
                            ivBackground.setVisibility(View.GONE);
                            if (rootFallback != null) {
                                rootFallback.setBackgroundResource(R.drawable.bg_chat_theme_default);
                            }
                        });
                        return false;
                    }

                    @Override
                    public boolean onResourceReady(Drawable resource, Object m,
                                                   Target<Drawable> target, DataSource dataSource,
                                                   boolean isFirstResource) {
                        return false;
                    }
                })
                .into(ivBackground);
    }

    private static void applyBrightnessFilter(@Nullable ImageView iv, float brightness) {
        if (iv == null) return;
        if (Math.abs(brightness - 1.0f) < 0.02f) {
            iv.setColorFilter(null);
            return;
        }
        ColorMatrix cm = new ColorMatrix(new float[]{
                brightness, 0, 0, 0, 0,
                0, brightness, 0, 0, 0,
                0, 0, brightness, 0, 0,
                0, 0, 0, 1, 0
        });
        iv.setColorFilter(new ColorMatrixColorFilter(cm));
    }

    private static void applyBrightnessFilter(@Nullable Drawable drawable, float brightness) {
        if (drawable == null) return;
        if (Math.abs(brightness - 1.0f) < 0.02f) {
            drawable.setColorFilter(null);
            return;
        }
        ColorMatrix cm = new ColorMatrix(new float[]{
                brightness, 0, 0, 0, 0,
                0, brightness, 0, 0, 0,
                0, 0, brightness, 0, 0,
                0, 0, 0, 1, 0
        });
        drawable.setColorFilter(new ColorMatrixColorFilter(cm));
    }

    private static ImageView.ScaleType mapScaleType(ChatWallpaperModel.ScaleMode mode) {
        switch (mode) {
            case FIT_CENTER:
                return ImageView.ScaleType.FIT_CENTER;
            case CENTER:
                return ImageView.ScaleType.CENTER;
            case FILL:
                return ImageView.ScaleType.FIT_XY;
            case CENTER_CROP:
            default:
                return ImageView.ScaleType.CENTER_CROP;
        }
    }

    private static GradientDrawable.Orientation mapGradientOrientation(ChatWallpaperModel.GradientDirection dir) {
        switch (dir) {
            case TOP_BOTTOM:
                return GradientDrawable.Orientation.TOP_BOTTOM;
            case LEFT_RIGHT:
                return GradientDrawable.Orientation.LEFT_RIGHT;
            case BL_TR:
                return GradientDrawable.Orientation.BL_TR;
            case TL_BR:
            default:
                return GradientDrawable.Orientation.TL_BR;
        }
    }

    /**
     * Imports and downsamples a user-selected gallery image on a background thread
     * into app-private storage (filesDir/wallpapers/) so the wallpaper remains
     * accessible across app/device restarts even if temporary URI grants expire.
     */
    public static void importGalleryImage(@NonNull Context context,
                                          @NonNull Uri sourceUri,
                                          @NonNull ImportCallback callback) {
        final Context appCtx = context.getApplicationContext();
        IO_EXECUTOR.execute(() -> {
            Bitmap sampled = null;
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                try (InputStream is = appCtx.getContentResolver().openInputStream(sourceUri)) {
                    if (is == null) {
                        postError(callback, "Unable to read selected image.");
                        return;
                    }
                    BitmapFactory.decodeStream(is, null, bounds);
                }

                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    postError(callback, "Unsupported or corrupted image format.");
                    return;
                }

                int sampleSize = 1;
                while ((bounds.outWidth / sampleSize) > MAX_IMPORT_DIMENSION
                        || (bounds.outHeight / sampleSize) > MAX_IMPORT_DIMENSION) {
                    sampleSize *= 2;
                }

                BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
                decodeOpts.inSampleSize = sampleSize;
                decodeOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                try (InputStream is = appCtx.getContentResolver().openInputStream(sourceUri)) {
                    if (is == null) {
                        postError(callback, "Unable to open selected image.");
                        return;
                    }
                    sampled = BitmapFactory.decodeStream(is, null, decodeOpts);
                }

                if (sampled == null) {
                    postError(callback, "Could not decode image.");
                    return;
                }

                File dir = new File(appCtx.getFilesDir(), "wallpapers");
                if (!dir.exists() && !dir.mkdirs()) {
                    postError(callback, "Unable to create wallpaper storage directory.");
                    return;
                }

                String fileName = "wp_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8) + ".jpg";
                File outFile = new File(dir, fileName);
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    sampled.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                    fos.flush();
                }

                ChatWallpaperModel model = ChatWallpaperModel.customImage(
                        "custom_" + System.currentTimeMillis(),
                        "My Photo",
                        Uri.fromFile(outFile).toString()
                );
                MAIN_HANDLER.post(() -> callback.onSuccess(model));
            } catch (Exception e) {
                postError(callback, e.getMessage() != null ? e.getMessage() : "Failed to import image.");
            } finally {
                if (sampled != null && !sampled.isRecycled()) {
                    sampled.recycle();
                }
            }
        });
    }

    private static void postError(@NonNull ImportCallback callback, @NonNull String message) {
        MAIN_HANDLER.post(() -> callback.onError(message));
    }
}
