package com.zez.manager.music.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.zez.manager.music.model.MusicTrack;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Local playlist storage for YMusic (Library -> Playlists) stored cleanly in SharedPreferences.
 */
public final class MusicPlaylistManager {
    private static final String PREF_NAME = "zez_music_playlists";
    private static final String KEY_PLAYLISTS = "playlists_json";
    private static final Gson GSON = new Gson();

    public static class MusicPlaylist {
        public String id;
        public String name;
        public long updatedAt;
        public List<MusicTrack> tracks = new ArrayList<>();

        public MusicPlaylist() {}

        public MusicPlaylist(String id, String name) {
            this.id = id;
            this.name = name;
            this.updatedAt = System.currentTimeMillis();
        }
    }

    private MusicPlaylistManager() {}

    public static synchronized List<MusicPlaylist> getPlaylists(Context context) {
        if (context == null) return new ArrayList<>();
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String json = sp.getString(KEY_PLAYLISTS, null);
        if (json == null || json.isEmpty()) return new ArrayList<>();
        try {
            Type t = new TypeToken<List<MusicPlaylist>>() {}.getType();
            List<MusicPlaylist> parsed = GSON.fromJson(json, t);
            return parsed != null ? parsed : new ArrayList<>();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static synchronized void savePlaylists(Context context, List<MusicPlaylist> playlists) {
        if (context == null) return;
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PLAYLISTS, GSON.toJson(playlists))
                .apply();
    }

    public static synchronized MusicPlaylist createPlaylist(Context context, String name) {
        if (context == null || name == null || name.trim().isEmpty()) return null;
        List<MusicPlaylist> list = getPlaylists(context);
        MusicPlaylist created = new MusicPlaylist(UUID.randomUUID().toString(), name.trim());
        list.add(0, created);
        savePlaylists(context, list);
        return created;
    }

    public static synchronized void deletePlaylist(Context context, String playlistId) {
        if (context == null || playlistId == null) return;
        List<MusicPlaylist> list = getPlaylists(context);
        list.removeIf(p -> p != null && playlistId.equals(p.id));
        savePlaylists(context, list);
    }

    public static synchronized boolean addTrackToPlaylist(Context context, String playlistId, MusicTrack track) {
        if (context == null || playlistId == null || track == null || track.getId() == null) return false;
        List<MusicPlaylist> list = getPlaylists(context);
        for (MusicPlaylist p : list) {
            if (p != null && playlistId.equals(p.id)) {
                if (p.tracks == null) p.tracks = new ArrayList<>();
                for (MusicTrack existing : p.tracks) {
                    if (existing != null && track.getId().equals(existing.getId())) {
                        return false;
                    }
                }
                p.tracks.add(track);
                p.updatedAt = System.currentTimeMillis();
                savePlaylists(context, list);
                return true;
            }
        }
        return false;
    }

    public static synchronized void removeTrackFromPlaylist(Context context, String playlistId, String videoId) {
        if (context == null || playlistId == null || videoId == null) return;
        List<MusicPlaylist> list = getPlaylists(context);
        for (MusicPlaylist p : list) {
            if (p != null && playlistId.equals(p.id) && p.tracks != null) {
                p.tracks.removeIf(t -> t != null && videoId.equals(t.getId()));
                p.updatedAt = System.currentTimeMillis();
                savePlaylists(context, list);
                return;
            }
        }
    }
}
