package com.zez.manager.gallery.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class RecycleBinHelper {
    public static final int RETENTION_DAYS = 30;
    private static final String PREF_NAME = "zez_recycle_bin";
    private static final String KEY_DELETED_ITEMS = "deleted_media_ids";

    public static class RecycledItem {
        public long mediaId;
        public String uriString;
        public String name;
        public long deletedTime;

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

    public static List<RecycledItem> getRecycledItems(Context context) {
        String json = getPrefs(context).getString(KEY_DELETED_ITEMS, null);
        if (json == null) return new ArrayList<>();
        Type type = new TypeToken<List<RecycledItem>>(){}.getType();
        List<RecycledItem> parsed = new Gson().fromJson(json, type);
        return parsed != null ? parsed : new ArrayList<>();
    }

    public static void addToRecycleBin(Context context, long mediaId, String uriString, String name) {
        List<RecycledItem> list = getRecycledItems(context);
        list.removeIf(item -> item.mediaId == mediaId);
        list.add(0, new RecycledItem(mediaId, uriString, name, System.currentTimeMillis()));
        saveList(context, list);
    }

    public static void restoreItem(Context context, long mediaId) {
        List<RecycledItem> list = getRecycledItems(context);
        list.removeIf(item -> item.mediaId == mediaId);
        saveList(context, list);
    }

    public static void restoreItems(Context context, Set<Long> mediaIds) {
        removeIds(context, mediaIds);
    }

    public static void deleteItemsPermanently(Context context, Set<Long> mediaIds) {
        removeIds(context, mediaIds);
    }

    private static void removeIds(Context context, Set<Long> mediaIds) {
        if (mediaIds == null || mediaIds.isEmpty()) return;
        List<RecycledItem> list = getRecycledItems(context);
        Iterator<RecycledItem> it = list.iterator();
        while (it.hasNext()) {
            if (mediaIds.contains(it.next().mediaId)) {
                it.remove();
            }
        }
        saveList(context, list);
    }

    public static void restoreAll(Context context) {
        saveList(context, new ArrayList<>());
    }

    public static void clearRecycleBin(Context context) {
        saveList(context, new ArrayList<>());
    }

    public static boolean isRecycled(Context context, long mediaId) {
        List<RecycledItem> list = getRecycledItems(context);
        for (RecycledItem item : list) {
            if (item.mediaId == mediaId) return true;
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
