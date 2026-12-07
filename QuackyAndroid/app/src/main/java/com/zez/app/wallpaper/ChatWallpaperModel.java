package com.zez.app.wallpaper;

import android.graphics.Color;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Immutable-friendly configuration model representing a chat wallpaper.
 * Supports solid colors, gradients, built-in scenic/abstract/minimal presets,
 * decorative repeating doodle patterns, and custom gallery images.
 */
public class ChatWallpaperModel {

    public enum Type {
        SYSTEM_DEFAULT,
        SOLID,
        GRADIENT,
        BUILTIN_IMAGE,
        DOODLE,
        CUSTOM_IMAGE
    }

    public enum ScaleMode {
        CENTER_CROP,
        FIT_CENTER,
        CENTER,
        FILL
    }

    public enum GradientDirection {
        TOP_BOTTOM,
        LEFT_RIGHT,
        TL_BR,
        BL_TR
    }

    public static final String CATEGORY_ALL = "All";
    public static final String CATEGORY_SOLID = "Solid Colours";
    public static final String CATEGORY_GRADIENT = "Gradients";
    public static final String CATEGORY_NATURE = "Nature";
    public static final String CATEGORY_ABSTRACT = "Abstract";
    public static final String CATEGORY_MINIMAL = "Minimal";
    public static final String CATEGORY_DARK = "Dark";
    public static final String CATEGORY_DOODLES = "Doodles";
    public static final String CATEGORY_MY_PHOTOS = "My Photos";

    private String id;
    private String title;
    private String category;
    private Type type;
    private int primaryColor;
    private int secondaryColor;
    private GradientDirection gradientDirection = GradientDirection.TL_BR;
    private String patternId;
    private String builtinPresetId;
    private String imageUri;
    private ScaleMode scaleMode = ScaleMode.CENTER_CROP;
    private float dimOverlay = 0.0f;         // 0.0f .. 0.85f (legacy / fallback)
    private float lightDimOverlay = 0.0f;    // 0.0f .. 0.85f (Light mode dimming)
    private float darkDimOverlay = 0.0f;     // 0.0f .. 0.85f (Dark mode dimming)
    private float brightness = 1.0f;         // 0.50f .. 1.30f
    private float patternIntensity = 0.55f;  // 0.15f .. 1.00f
    private boolean darkFriendly = false;

    public ChatWallpaperModel() {
        this.id = "system_default";
        this.title = "Theme Default";
        this.category = CATEGORY_MINIMAL;
        this.type = Type.SYSTEM_DEFAULT;
    }

    public ChatWallpaperModel(@NonNull ChatWallpaperModel other) {
        this.id = other.id;
        this.title = other.title;
        this.category = other.category;
        this.type = other.type;
        this.primaryColor = other.primaryColor;
        this.secondaryColor = other.secondaryColor;
        this.gradientDirection = other.gradientDirection;
        this.patternId = other.patternId;
        this.builtinPresetId = other.builtinPresetId;
        this.imageUri = other.imageUri;
        this.scaleMode = other.scaleMode;
        this.dimOverlay = other.dimOverlay;
        this.lightDimOverlay = other.lightDimOverlay;
        this.darkDimOverlay = other.darkDimOverlay;
        this.brightness = other.brightness;
        this.patternIntensity = other.patternIntensity;
        this.darkFriendly = other.darkFriendly;
    }

    public static ChatWallpaperModel systemDefault() {
        return new ChatWallpaperModel();
    }

    public static ChatWallpaperModel solid(String id, String title, String category, int color, boolean darkFriendly) {
        ChatWallpaperModel m = new ChatWallpaperModel();
        m.id = id;
        m.title = title;
        m.category = category;
        m.type = Type.SOLID;
        m.primaryColor = color;
        m.secondaryColor = color;
        m.darkFriendly = darkFriendly;
        return m;
    }

    public static ChatWallpaperModel gradient(String id, String title, String category,
                                              int startColor, int endColor,
                                              GradientDirection dir, boolean darkFriendly) {
        ChatWallpaperModel m = new ChatWallpaperModel();
        m.id = id;
        m.title = title;
        m.category = category;
        m.type = Type.GRADIENT;
        m.primaryColor = startColor;
        m.secondaryColor = endColor;
        m.gradientDirection = dir != null ? dir : GradientDirection.TL_BR;
        m.darkFriendly = darkFriendly;
        return m;
    }

    public static ChatWallpaperModel builtinScene(String id, String title, String category,
                                                  String presetId, int primaryColor, int secondaryColor,
                                                  boolean darkFriendly) {
        ChatWallpaperModel m = new ChatWallpaperModel();
        m.id = id;
        m.title = title;
        m.category = category;
        m.type = Type.BUILTIN_IMAGE;
        m.builtinPresetId = presetId;
        m.primaryColor = primaryColor;
        m.secondaryColor = secondaryColor;
        m.darkFriendly = darkFriendly;
        return m;
    }

    public static ChatWallpaperModel doodle(String id, String title, String category,
                                            String patternId, int bgColor, int strokeColor,
                                            boolean darkFriendly) {
        ChatWallpaperModel m = new ChatWallpaperModel();
        m.id = id;
        m.title = title;
        m.category = category;
        m.type = Type.DOODLE;
        m.patternId = patternId;
        m.primaryColor = bgColor;
        m.secondaryColor = strokeColor;
        m.darkFriendly = darkFriendly;
        return m;
    }

    public static ChatWallpaperModel customImage(String id, String title, String imageUri) {
        ChatWallpaperModel m = new ChatWallpaperModel();
        m.id = id;
        m.title = title;
        m.category = CATEGORY_MY_PHOTOS;
        m.type = Type.CUSTOM_IMAGE;
        m.imageUri = imageUri;
        m.scaleMode = ScaleMode.CENTER_CROP;
        m.primaryColor = Color.parseColor("#111827");
        m.secondaryColor = Color.parseColor("#1F2937");
        return m;
    }

    // Getters and Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTitle() { return title != null ? title : "Wallpaper"; }
    public void setTitle(String title) { this.title = title; }

    public String getCategory() { return category != null ? category : CATEGORY_ALL; }
    public void setCategory(String category) { this.category = category; }

    public Type getType() { return type != null ? type : Type.SYSTEM_DEFAULT; }
    public void setType(Type type) { this.type = type != null ? type : Type.SYSTEM_DEFAULT; }

    public int getPrimaryColor() { return primaryColor; }
    public void setPrimaryColor(int primaryColor) { this.primaryColor = primaryColor; }

    public int getSecondaryColor() { return secondaryColor; }
    public void setSecondaryColor(int secondaryColor) { this.secondaryColor = secondaryColor; }

    public GradientDirection getGradientDirection() {
        return gradientDirection != null ? gradientDirection : GradientDirection.TL_BR;
    }
    public void setGradientDirection(GradientDirection gradientDirection) {
        this.gradientDirection = gradientDirection != null ? gradientDirection : GradientDirection.TL_BR;
    }

    @Nullable
    public String getPatternId() { return patternId; }
    public void setPatternId(@Nullable String patternId) { this.patternId = patternId; }

    @Nullable
    public String getBuiltinPresetId() { return builtinPresetId; }
    public void setBuiltinPresetId(@Nullable String builtinPresetId) { this.builtinPresetId = builtinPresetId; }

    @Nullable
    public String getImageUri() { return imageUri; }
    public void setImageUri(@Nullable String imageUri) { this.imageUri = imageUri; }

    public ScaleMode getScaleMode() { return scaleMode != null ? scaleMode : ScaleMode.CENTER_CROP; }
    public void setScaleMode(ScaleMode scaleMode) {
        this.scaleMode = scaleMode != null ? scaleMode : ScaleMode.CENTER_CROP;
    }

    public float getDimOverlay() { return dimOverlay; }
    public void setDimOverlay(float dimOverlay) {
        float clamped = Math.max(0.0f, Math.min(0.85f, dimOverlay));
        this.dimOverlay = clamped;
        this.lightDimOverlay = clamped;
        this.darkDimOverlay = clamped;
    }

    public float getLightDimOverlay() { return lightDimOverlay; }
    public void setLightDimOverlay(float lightDimOverlay) {
        this.lightDimOverlay = Math.max(0.0f, Math.min(0.85f, lightDimOverlay));
    }

    public float getDarkDimOverlay() { return darkDimOverlay; }
    public void setDarkDimOverlay(float darkDimOverlay) {
        this.darkDimOverlay = Math.max(0.0f, Math.min(0.85f, darkDimOverlay));
    }

    public float getDimOverlay(boolean isDarkMode) {
        return isDarkMode ? darkDimOverlay : lightDimOverlay;
    }

    public void setDimOverlay(boolean isDarkMode, float dim) {
        float clamped = Math.max(0.0f, Math.min(0.85f, dim));
        if (isDarkMode) {
            this.darkDimOverlay = clamped;
        } else {
            this.lightDimOverlay = clamped;
        }
        this.dimOverlay = clamped;
    }

    public float getBrightness() { return brightness; }
    public void setBrightness(float brightness) {
        this.brightness = Math.max(0.50f, Math.min(1.30f, brightness));
    }

    public float getPatternIntensity() { return patternIntensity; }
    public void setPatternIntensity(float patternIntensity) {
        this.patternIntensity = Math.max(0.15f, Math.min(1.00f, patternIntensity));
    }

    public boolean isDarkFriendly() { return darkFriendly; }
    public void setDarkFriendly(boolean darkFriendly) { this.darkFriendly = darkFriendly; }

    public String toJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("id", id);
            obj.put("title", title);
            obj.put("category", category);
            obj.put("type", getType().name());
            obj.put("primaryColor", primaryColor);
            obj.put("secondaryColor", secondaryColor);
            obj.put("gradientDirection", getGradientDirection().name());
            if (patternId != null) obj.put("patternId", patternId);
            if (builtinPresetId != null) obj.put("builtinPresetId", builtinPresetId);
            if (imageUri != null) obj.put("imageUri", imageUri);
            obj.put("scaleMode", getScaleMode().name());
            obj.put("dimOverlay", (double) dimOverlay);
            obj.put("lightDimOverlay", (double) lightDimOverlay);
            obj.put("darkDimOverlay", (double) darkDimOverlay);
            obj.put("brightness", (double) brightness);
            obj.put("patternIntensity", (double) patternIntensity);
            obj.put("darkFriendly", darkFriendly);
        } catch (JSONException ignored) {}
        return obj.toString();
    }

    @Nullable
    public static ChatWallpaperModel fromJson(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            JSONObject obj = new JSONObject(raw);
            ChatWallpaperModel m = new ChatWallpaperModel();
            m.id = obj.optString("id", "system_default");
            m.title = obj.optString("title", "Theme Default");
            m.category = obj.optString("category", CATEGORY_MINIMAL);
            m.type = parseEnum(Type.class, obj.optString("type"), Type.SYSTEM_DEFAULT);
            m.primaryColor = obj.optInt("primaryColor", 0);
            m.secondaryColor = obj.optInt("secondaryColor", 0);
            m.gradientDirection = parseEnum(GradientDirection.class, obj.optString("gradientDirection"), GradientDirection.TL_BR);
            m.patternId = obj.has("patternId") ? obj.optString("patternId", null) : null;
            m.builtinPresetId = obj.has("builtinPresetId") ? obj.optString("builtinPresetId", null) : null;
            m.imageUri = obj.has("imageUri") ? obj.optString("imageUri", null) : null;
            m.scaleMode = parseEnum(ScaleMode.class, obj.optString("scaleMode"), ScaleMode.CENTER_CROP);
            float baseDim = (float) obj.optDouble("dimOverlay", 0.0);
            m.setDimOverlay(baseDim);
            if (obj.has("lightDimOverlay")) {
                m.setLightDimOverlay((float) obj.optDouble("lightDimOverlay", baseDim));
            }
            if (obj.has("darkDimOverlay")) {
                m.setDarkDimOverlay((float) obj.optDouble("darkDimOverlay", baseDim));
            }
            m.setBrightness((float) obj.optDouble("brightness", 1.0));
            m.setPatternIntensity((float) obj.optDouble("patternIntensity", 0.55));
            m.darkFriendly = obj.optBoolean("darkFriendly", false);
            return m;
        } catch (Exception e) {
            return null;
        }
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> cls, String value, E fallback) {
        if (value == null || value.isEmpty()) return fallback;
        try {
            return Enum.valueOf(cls, value);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
