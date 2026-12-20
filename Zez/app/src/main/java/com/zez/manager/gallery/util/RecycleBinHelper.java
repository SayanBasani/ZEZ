package com.zez.manager.gallery.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class RecycleBinHelper {
    public static final int RETENTION_DAYS = 30;
    private static final String PREF_NAME = "zez_recycle_bin";
    private static final String KEY_DELETED_ITEMS = "deleted_media_ids";

    public static class RecycledItem {
        @SerializedName("mediaId")
        public long mediaId;
        @SerializedName("uriString")
        public String uriString;
        @SerializedName("name")
        public String name;
        @SerializedName("deletedTime")
        public long deletedTime;

        public RecycledItem() {}

        public RecycledItem(long mediaId, String uriString, String name, long deletedTime) {
            this.mediaId = mediaId;
            this.uriString = uriString;
            this.name = name;
            this.deletedTime = deletedTime;
        }
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static List<RecycledItem> parseRecycledItemsJson(String json) {
        if (json == null || json.trim().isEmpty()) return new ArrayList<>();
        try {
            Type type = new TypeToken<List<RecycledItem>>(){}.getType();
            List<RecycledItem> parsed = new Gson().fromJson(json, type);
            if (parsed == null) return new ArrayList<>();
            List<RecycledItem> clean = new ArrayList<>(parsed.size());
            for (RecycledItem item : parsed) {
                if (item != null && item.uriString != null && !item.uriString.trim().isEmpty()) {
                    if (item.name == null || item.name.trim().isEmpty()) {
                        item.name = "Media_" + item.mediaId;
                    }
                    clean.add(item);
                }
            }
            return clean;
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
    }

    public static List<RecycledItem> getRecycledItems(Context context) {
        if (context == null) return new ArrayList<>();
        String json = getPrefs(context).getString(KEY_DELETED_ITEMS, null);
        return parseRecycledItemsJson(json);
    }

    public static void addToRecycleBin(Context context, long mediaId, String uriString, String name) {
        if (context == null || uriString == null || uriString.trim().isEmpty()) return;
        String safeName = (name == null || name.trim().isEmpty()) ? ("Media_" + mediaId) : name;
        List<RecycledItem> list = getRecycledItems(context);
        list.removeIf(item -> item == null || item.mediaId == mediaId);
        list.add(0, new RecycledItem(mediaId, uriString, safeName, System.currentTimeMillis()));
        saveList(context, list);
    }

    public static void addAllToRecycleBin(Context context, List<RecycledItem> additions) {
        if (context == null || additions == null || additions.isEmpty()) return;
        List<RecycledItem> list = getRecycledItems(context);
        Set<Long> incomingIds = new HashSet<>();
        for (RecycledItem item : additions) {
            if (item != null && item.uriString != null && !item.uriString.trim().isEmpty()) {
                incomingIds.add(item.mediaId);
            }
        }
        if (incomingIds.isEmpty()) return;
        list.removeIf(item -> item == null || incomingIds.contains(item.mediaId));
        long now = System.currentTimeMillis();
        for (int i = additions.size() - 1; i >= 0; i--) {
            RecycledItem item = additions.get(i);
            if (item == null || item.uriString == null || item.uriString.trim().isEmpty()) continue;
            String safeName = (item.name == null || item.name.trim().isEmpty())
                    ? ("Media_" + item.mediaId)
                    : item.name;
            list.add(0, new RecycledItem(item.mediaId, item.uriString, safeName,
                    item.deletedTime > 0 ? item.deletedTime : now));
        }
        saveList(context, list);
    }

    public static void restoreItem(Context context, long mediaId) {
        if (context == null) return;
        List<RecycledItem> list = getRecycledItems(context);
        list.removeIf(item -> item == null || item.mediaId == mediaId);
        saveList(context, list);
    }

    public static void restoreItems(Context context, Set<Long> mediaIds) {
        removeIds(context, mediaIds);
    }

    public static void deleteItemsPermanently(Context context, Set<Long> mediaIds) {
        removeIds(context, mediaIds);
    }

    private static void removeIds(Context context, Set<Long> mediaIds) {
        if (context == null || mediaIds == null || mediaIds.isEmpty()) return;
        List<RecycledItem> list = getRecycledItems(context);
        Iterator<RecycledItem> it = list.iterator();
        while (it.hasNext()) {
            RecycledItem item = it.next();
            if (item == null || mediaIds.contains(item.mediaId)) {
                it.remove();
            }
        }
        saveList(context, list);
    }

    public static void restoreAll(Context context) {
        if (context == null) return;
        saveList(context, new ArrayList<>());
    }

    public static void clearRecycleBin(Context context) {
        if (context == null) return;
        saveList(context, new ArrayList<>());
    }

    public static boolean isRecycled(Context context, long mediaId) {
        if (context == null) return false;
        List<RecycledItem> list = getRecycledItems(context);
        for (RecycledItem item : list) {
            if (item != null && item.mediaId == mediaId) return true;
        }
        return false;
    }

    public static int calculateDaysRemaining(long deletedTime, long nowMs) {
        if (deletedTime <= 0L || nowMs <= deletedTime) return RETENTION_DAYS;
        long elapsedDays = TimeUnit.MILLISECONDS.toDays(nowMs - deletedTime);
        return (int) Math.max(0L, RETENTION_DAYS - elapsedDays);
    }

    public static String formatDaysRemainingBadge(long deletedTime, long nowMs) {
        int remaining = calculateDaysRemaining(deletedTime, nowMs);
        if (remaining <= 0) return "Today";
        return remaining + "d";
    }

    private static void saveList(Context context, List<RecycledItem> list) {
        String json = new Gson().toJson(list);
        getPrefs(context).edit().putString(KEY_DELETED_ITEMS, json).apply();
    }
}
