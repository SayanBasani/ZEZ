package com.zez.app.wallpaper;

import android.graphics.Color;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Curated repository of built-in chat wallpapers organized across 9 categories.
 */
public final class WallpaperRepository {

    public static final String DOODLE_CLASSIC_CHAT = "doodle_classic_chat";
    public static final String DOODLE_NIGHT_STARS = "doodle_night_stars";
    public static final String DOODLE_BOTANICAL = "doodle_botanical";
    public static final String DOODLE_MEDIA_FUN = "doodle_media_fun";
    public static final String DOODLE_GEOMETRIC = "doodle_geometric";

    public static final String SCENE_NATURE_MOUNTAINS = "nature_mountains";
    public static final String SCENE_NATURE_PINE = "nature_pine";
    public static final String SCENE_NATURE_STARRY = "nature_starry";
    public static final String SCENE_NATURE_COAST = "nature_coast";
    public static final String SCENE_ABSTRACT_WAVES = "abstract_waves";
    public static final String SCENE_ABSTRACT_ARCS = "abstract_arcs";
    public static final String SCENE_ABSTRACT_PRISM = "abstract_prism";
    public static final String SCENE_ABSTRACT_ORBS = "abstract_orbs";
    public static final String SCENE_MINIMAL_PAPER = "minimal_paper";
    public static final String SCENE_MINIMAL_GRID = "minimal_grid";
    public static final String SCENE_MINIMAL_HORIZON = "minimal_horizon";

    private static final List<String> CATEGORIES = Collections.unmodifiableList(Arrays.asList(
            ChatWallpaperModel.CATEGORY_ALL,
            ChatWallpaperModel.CATEGORY_DOODLES,
            ChatWallpaperModel.CATEGORY_SOLID,
            ChatWallpaperModel.CATEGORY_GRADIENT,
            ChatWallpaperModel.CATEGORY_NATURE,
            ChatWallpaperModel.CATEGORY_ABSTRACT,
            ChatWallpaperModel.CATEGORY_MINIMAL,
            ChatWallpaperModel.CATEGORY_DARK,
            ChatWallpaperModel.CATEGORY_MY_PHOTOS
    ));

    private static List<ChatWallpaperModel> cachedAll;

    private WallpaperRepository() {}

    @NonNull
    public static List<String> getCategories() {
        return CATEGORIES;
    }

    @NonNull
    public static synchronized List<ChatWallpaperModel> getAllBuiltInWallpapers() {
        if (cachedAll != null) return cachedAll;

        List<ChatWallpaperModel> list = new ArrayList<>();

        // System Default
        list.add(ChatWallpaperModel.systemDefault());

        // Doodles (WhatsApp-inspired repeating decorative patterns)
        list.add(ChatWallpaperModel.doodle(
                "doodle_classic_sand", "Classic Sand Doodle", ChatWallpaperModel.CATEGORY_DOODLES,
                DOODLE_CLASSIC_CHAT, Color.parseColor("#EFEAE2"), Color.parseColor("#B8AFA3"), false));
        list.add(ChatWallpaperModel.doodle(
                "doodle_classic_dark", "Midnight Chat Doodle", ChatWallpaperModel.CATEGORY_DOODLES,
                DOODLE_CLASSIC_CHAT, Color.parseColor("#0B141A"), Color.parseColor("#2A3942"), true));
        list.add(ChatWallpaperModel.doodle(
                "doodle_night_sky", "Starry Night Doodle", ChatWallpaperModel.CATEGORY_DOODLES,
                DOODLE_NIGHT_STARS, Color.parseColor("#0F172A"), Color.parseColor("#38BDF8"), true));
        list.add(ChatWallpaperModel.doodle(
                "doodle_botanical_sage", "Botanical Sage", ChatWallpaperModel.CATEGORY_DOODLES,
                DOODLE_BOTANICAL, Color.parseColor("#E6F0EC"), Color.parseColor("#5B8C76"), false));
        list.add(ChatWallpaperModel.doodle(
                "doodle_media_pastel", "Playful Media", ChatWallpaperModel.CATEGORY_DOODLES,
                DOODLE_MEDIA_FUN, Color.parseColor("#EEF2FF"), Color.parseColor("#6366F1"), false));
        list.add(ChatWallpaperModel.doodle(
                "doodle_geo_charcoal", "Dark Geometry", ChatWallpaperModel.CATEGORY_DOODLES,
                DOODLE_GEOMETRIC, Color.parseColor("#13151A"), Color.parseColor("#475569"), true));

        // Solid Colours
        list.add(ChatWallpaperModel.solid("solid_soft_white", "Soft White", ChatWallpaperModel.CATEGORY_SOLID, Color.parseColor("#F8FAFC"), false));
        list.add(ChatWallpaperModel.solid("solid_cream", "Warm Cream", ChatWallpaperModel.CATEGORY_SOLID, Color.parseColor("#F5EFE6"), false));
        list.add(ChatWallpaperModel.solid("solid_slate", "Slate Mist", ChatWallpaperModel.CATEGORY_SOLID, Color.parseColor("#E8EEF5"), false));
        list.add(ChatWallpaperModel.solid("solid_sage", "Sage Green", ChatWallpaperModel.CATEGORY_SOLID, Color.parseColor("#E4EFE7"), false));
        list.add(ChatWallpaperModel.solid("solid_lavender", "Soft Lavender", ChatWallpaperModel.CATEGORY_SOLID, Color.parseColor("#EDE9FE"), false));
        list.add(ChatWallpaperModel.solid("solid_rose", "Blush Rose", ChatWallpaperModel.CATEGORY_SOLID, Color.parseColor("#F9E8EE"), false));
        list.add(ChatWallpaperModel.solid("solid_charcoal", "Charcoal Ink", ChatWallpaperModel.CATEGORY_SOLID, Color.parseColor("#181A20"), true));
        list.add(ChatWallpaperModel.solid("solid_amoled", "Pure AMOLED", ChatWallpaperModel.CATEGORY_SOLID, Color.parseColor("#000000"), true));
        list.add(ChatWallpaperModel.solid("solid_navy", "Deep Navy", ChatWallpaperModel.CATEGORY_SOLID, Color.parseColor("#0E1729"), true));
        list.add(ChatWallpaperModel.solid("solid_espresso", "Dark Espresso", ChatWallpaperModel.CATEGORY_SOLID, Color.parseColor("#1C1613"), true));

        // Gradients & Curated Messenger / Instagram Themes
        list.add(ChatWallpaperModel.gradient("theme_messenger_classic", "Messenger Sky", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#EEF4FF"), Color.parseColor("#DCE8FF"),
                ChatWallpaperModel.GradientDirection.TOP_BOTTOM, false));
        list.add(ChatWallpaperModel.gradient("theme_messenger_dark", "Messenger Midnight", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#0B152B"), Color.parseColor("#172B54"),
                ChatWallpaperModel.GradientDirection.TOP_BOTTOM, true));
        list.add(ChatWallpaperModel.gradient("theme_instagram_berry", "Instagram Berry", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#FDF2F8"), Color.parseColor("#EDE9FE"),
                ChatWallpaperModel.GradientDirection.TL_BR, false));
        list.add(ChatWallpaperModel.gradient("theme_instagram_berry_dark", "Berry Dusk", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#24112E"), Color.parseColor("#3B174A"),
                ChatWallpaperModel.GradientDirection.TL_BR, true));
        list.add(ChatWallpaperModel.gradient("theme_instagram_sunset", "Instagram Sunset", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#FFF1EB"), Color.parseColor("#FCE7F3"),
                ChatWallpaperModel.GradientDirection.BL_TR, false));
        list.add(ChatWallpaperModel.gradient("theme_instagram_sunset_dark", "Crimson Velvet", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#2A1424"), Color.parseColor("#431C30"),
                ChatWallpaperModel.GradientDirection.BL_TR, true));
        list.add(ChatWallpaperModel.gradient("theme_ocean_breeze", "Ocean Breeze", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#E0F7FA"), Color.parseColor("#E8F5E9"),
                ChatWallpaperModel.GradientDirection.TOP_BOTTOM, false));
        list.add(ChatWallpaperModel.gradient("theme_ocean_breeze_dark", "Ocean Deep", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#0B1E24"), Color.parseColor("#113038"),
                ChatWallpaperModel.GradientDirection.TOP_BOTTOM, true));
        list.add(ChatWallpaperModel.gradient("grad_ocean", "Deep Ocean", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#0F2027"), Color.parseColor("#2C5364"),
                ChatWallpaperModel.GradientDirection.TL_BR, true));
        list.add(ChatWallpaperModel.gradient("grad_emerald", "Emerald Forest", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#093028"), Color.parseColor("#237A57"),
                ChatWallpaperModel.GradientDirection.TOP_BOTTOM, true));
        list.add(ChatWallpaperModel.gradient("grad_sunset", "Golden Sunset", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#2B1B3D"), Color.parseColor("#C85A53"),
                ChatWallpaperModel.GradientDirection.BL_TR, true));
        list.add(ChatWallpaperModel.gradient("grad_twilight", "Twilight Indigo", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#141E30"), Color.parseColor("#243B55"),
                ChatWallpaperModel.GradientDirection.TOP_BOTTOM, true));
        list.add(ChatWallpaperModel.gradient("grad_morning", "Morning Sky", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#E0F2FE"), Color.parseColor("#F0FDFA"),
                ChatWallpaperModel.GradientDirection.TOP_BOTTOM, false));
        list.add(ChatWallpaperModel.gradient("grad_peach", "Soft Peach", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#FFF1EB"), Color.parseColor("#ACE0F9"),
                ChatWallpaperModel.GradientDirection.TL_BR, false));
        list.add(ChatWallpaperModel.gradient("grad_plum", "Midnight Purple", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#1F1135"), Color.parseColor("#4C1D95"),
                ChatWallpaperModel.GradientDirection.TL_BR, true));
        list.add(ChatWallpaperModel.gradient("grad_aurora", "Aurora Teal", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#0B132B"), Color.parseColor("#1C7C7D"),
                ChatWallpaperModel.GradientDirection.BL_TR, true));
        list.add(ChatWallpaperModel.gradient("grad_rose_gold", "Rose Gold", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#FDE2E4"), Color.parseColor("#E29578"),
                ChatWallpaperModel.GradientDirection.TL_BR, false));
        list.add(ChatWallpaperModel.gradient("grad_graphite", "Dark Graphite", ChatWallpaperModel.CATEGORY_GRADIENT,
                Color.parseColor("#111318"), Color.parseColor("#272B36"),
                ChatWallpaperModel.GradientDirection.TOP_BOTTOM, true));

        // Nature (Procedural Vector Scenes)
        list.add(ChatWallpaperModel.builtinScene("nature_mountains", "Misty Mountains", ChatWallpaperModel.CATEGORY_NATURE,
                SCENE_NATURE_MOUNTAINS, Color.parseColor("#1E3A5F"), Color.parseColor("#64748B"), true));
        list.add(ChatWallpaperModel.builtinScene("nature_pine", "Pine Horizon", ChatWallpaperModel.CATEGORY_NATURE,
                SCENE_NATURE_PINE, Color.parseColor("#0F2922"), Color.parseColor("#2E6F5E"), true));
        list.add(ChatWallpaperModel.builtinScene("nature_starry", "Starry Ridge", ChatWallpaperModel.CATEGORY_NATURE,
                SCENE_NATURE_STARRY, Color.parseColor("#090D16"), Color.parseColor("#1E293B"), true));
        list.add(ChatWallpaperModel.builtinScene("nature_coast", "Calm Coastline", ChatWallpaperModel.CATEGORY_NATURE,
                SCENE_NATURE_COAST, Color.parseColor("#DCEEF8"), Color.parseColor("#7FB3D5"), false));

        // Abstract
        list.add(ChatWallpaperModel.builtinScene("abstract_waves", "Flowing Waves", ChatWallpaperModel.CATEGORY_ABSTRACT,
                SCENE_ABSTRACT_WAVES, Color.parseColor("#111827"), Color.parseColor("#3B82F6"), true));
        list.add(ChatWallpaperModel.builtinScene("abstract_arcs", "Bauhaus Arcs", ChatWallpaperModel.CATEGORY_ABSTRACT,
                SCENE_ABSTRACT_ARCS, Color.parseColor("#F4F1EA"), Color.parseColor("#D97757"), false));
        list.add(ChatWallpaperModel.builtinScene("abstract_prism", "Prism Mesh", ChatWallpaperModel.CATEGORY_ABSTRACT,
                SCENE_ABSTRACT_PRISM, Color.parseColor("#1A1033"), Color.parseColor("#8B5CF6"), true));
        list.add(ChatWallpaperModel.builtinScene("abstract_orbs", "Soft Orbs", ChatWallpaperModel.CATEGORY_ABSTRACT,
                SCENE_ABSTRACT_ORBS, Color.parseColor("#ECFDF5"), Color.parseColor("#10B981"), false));

        // Minimal
        list.add(ChatWallpaperModel.builtinScene("minimal_paper", "Warm Paper", ChatWallpaperModel.CATEGORY_MINIMAL,
                SCENE_MINIMAL_PAPER, Color.parseColor("#FAF8F5"), Color.parseColor("#E5E0D8"), false));
        list.add(ChatWallpaperModel.builtinScene("minimal_grid", "Clean Grid", ChatWallpaperModel.CATEGORY_MINIMAL,
                SCENE_MINIMAL_GRID, Color.parseColor("#F1F5F9"), Color.parseColor("#CBD5E1"), false));
        list.add(ChatWallpaperModel.builtinScene("minimal_horizon", "Dark Horizon", ChatWallpaperModel.CATEGORY_MINIMAL,
                SCENE_MINIMAL_HORIZON, Color.parseColor("#0D1117"), Color.parseColor("#21262D"), true));

        cachedAll = Collections.unmodifiableList(list);
        return cachedAll;
    }

    @NonNull
    public static List<ChatWallpaperModel> getWallpapersByCategory(@NonNull String category) {
        List<ChatWallpaperModel> all = getAllBuiltInWallpapers();
        if (ChatWallpaperModel.CATEGORY_ALL.equals(category)) {
            return all;
        }
        List<ChatWallpaperModel> filtered = new ArrayList<>();
        for (ChatWallpaperModel item : all) {
            if (ChatWallpaperModel.CATEGORY_DARK.equals(category)) {
                if (item.isDarkFriendly()) filtered.add(item);
            } else if (category.equals(item.getCategory())) {
                filtered.add(item);
            }
        }
        return filtered;
    }

    @Nullable
    public static ChatWallpaperModel findById(@Nullable String id) {
        if (id == null) return null;
        for (ChatWallpaperModel item : getAllBuiltInWallpapers()) {
            if (id.equals(item.getId())) {
                return item;
            }
        }
        return null;
    }
}
