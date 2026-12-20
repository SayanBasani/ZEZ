package com.zez.manager.music.util;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zez.manager.music.model.MusicTrack;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.Cookie;
import okhttp3.CookieJar;
import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class YouTubeApiHelper {
    private static final String TAG = "YouTubeApiHelper";
    private static final String SEARCH_URL = "https://www.youtube.com/youtubei/v1/search?prettyPrint=false";
    private static final String SUGGEST_URL = "https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&ds=yt&q=";
    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");

    private static YouTubeApiHelper instance;
    private final OkHttpClient httpClient;
    private final Handler mainHandler;

    private static class CachedStream {
        final String fastStreamUrl;
        final String fallbackStreamUrl;
        final String fastUserAgent;
        final String fallbackUserAgent;
        final long timestamp;
        CachedStream(String fastStreamUrl, String fallbackStreamUrl, String fastUserAgent, String fallbackUserAgent) {
            this.fastStreamUrl = fastStreamUrl;
            this.fallbackStreamUrl = fallbackStreamUrl;
            this.fastUserAgent = fastUserAgent;
            this.fallbackUserAgent = fallbackUserAgent;
            this.timestamp = System.currentTimeMillis();
        }
        boolean isValid() {
            return (System.currentTimeMillis() - timestamp) < (4 * 3600 * 1000L); // 4 hours
        }
    }
    public static class VideoStreamOption {
        public final String qualityLabel;
        public final int height;
        public final String url;
        public final int itag;
        public final boolean hasAudio;
        public final String mimeType;
        public final long contentLength;
        public final String userAgent;

        public VideoStreamOption(String qualityLabel, int height, String url, int itag, boolean hasAudio,
                                 String mimeType, long contentLength, String userAgent) {
            this.qualityLabel = qualityLabel;
            this.height = height;
            this.url = url;
            this.itag = itag;
            this.hasAudio = hasAudio;
            this.mimeType = mimeType;
            this.contentLength = contentLength;
            this.userAgent = userAgent;
        }
    }

    private final Map<String, CachedStream> streamCache = new ConcurrentHashMap<>();
    private final Map<String, List<VideoStreamOption>> videoStreamCache = new ConcurrentHashMap<>();
    private final Map<String, Long> videoStreamCacheTs = new ConcurrentHashMap<>();
    private final Map<String, String> streamUserAgents = new ConcurrentHashMap<>();
    private final Map<String, Object> streamLocks = new ConcurrentHashMap<>();
    private final ExecutorService apiExecutor = Executors.newFixedThreadPool(6);

    public static final String UA_ANDROID_VR = "com.google.android.apps.youtube.vr.oculus/1.71.26 (Linux; U; Android 12L; Quest 3 Build/SQ3A.220605.009.A1)";
    public static final String UA_VISIONOS = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15";
    public static final String UA_IOS = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X; en_IN)";

    public OkHttpClient getHttpClient() {
        return httpClient;
    }

    public static class LyricsResult {
        public final String trackName;
        public final String artistName;
        public final String plainLyrics;
        public final String syncedLyrics;

        public LyricsResult(String trackName, String artistName, String plainLyrics, String syncedLyrics) {
            this.trackName = trackName;
            this.artistName = artistName;
            this.plainLyrics = plainLyrics;
            this.syncedLyrics = syncedLyrics;
        }
    }

    public String getStreamUserAgent(String streamUrl) {
        if (streamUrl != null) {
            String ua = streamUserAgents.get(streamUrl);
            if (ua != null) return ua;
        }
        return resolveClientUserAgentFromUrl(streamUrl);
    }

    /**
     * Infers the Innertube client User-Agent directly from googlevideo query parameters
     * so redirected or replayed URLs always keep matching headers.
     */
    public static String resolveClientUserAgentFromUrl(String streamUrl) {
        if (streamUrl != null) {
            if (streamUrl.contains("c=VISIONOS") || streamUrl.contains("c%3DVISIONOS")) return UA_VISIONOS;
            if (streamUrl.contains("c=IOS") || streamUrl.contains("c%3DIOS")) return UA_IOS;
            if (streamUrl.contains("c=ANDROID_VR") || streamUrl.contains("c%3DANDROID_VR")) return UA_ANDROID_VR;
        }
        return UA_ANDROID_VR;
    }

    public boolean isVisionOsStream(String streamUrl) {
        String ua = getStreamUserAgent(streamUrl);
        return UA_VISIONOS.equals(ua) || UA_IOS.equals(ua);
    }

    private static class CachedSearch {
        final SearchResult result;
        final long timestamp;
        CachedSearch(SearchResult result) {
            this.result = result;
            this.timestamp = System.currentTimeMillis();
        }
        boolean isValid() {
            return (System.currentTimeMillis() - timestamp) < (10 * 60 * 1000L);
        }
    }
    private final Map<String, CachedSearch> searchCache = new ConcurrentHashMap<>();
    private final Map<String, List<MusicTrack>> relatedCache = new ConcurrentHashMap<>();

    public interface Callback<T> {
        void onSuccess(T result);
        void onError(Exception e);
    }

    private YouTubeApiHelper() {
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .addInterceptor(com.zez.manager.util.BackendFailoverManager.createFailoverInterceptor(null))
                .cookieJar(new CookieJar() {
                    private final Map<String, List<Cookie>> cookieStore = new ConcurrentHashMap<>();

                    @Override
                    public void saveFromResponse(HttpUrl url, List<Cookie> cookies) {
                        if (cookies != null && !cookies.isEmpty()) {
                            cookieStore.put(url.host(), cookies);
                        }
                    }

                    @Override
                    public List<Cookie> loadForRequest(HttpUrl url) {
                        List<Cookie> cookies = cookieStore.get(url.host());
                        return cookies != null ? cookies : new ArrayList<>();
                    }
                })
                .dns(new Dns() {
                    @Override
                    public List<InetAddress> lookup(String hostname) throws UnknownHostException {
                        try {
                            return Dns.SYSTEM.lookup(hostname);
                        } catch (Exception e) {
                            try {
                                List<InetAddress> doh = com.zez.manager.util.BackendFailoverManager.getResilientDns().lookup(hostname);
                                if (doh != null && !doh.isEmpty()) {
                                    return doh;
                                }
                            } catch (Exception ignored) {}
                            Log.w(TAG, "System/DoH DNS failed for " + hostname + ", using fallback resolver");
                            List<InetAddress> fallback = resolveFallback(hostname);
                            if (fallback != null && !fallback.isEmpty()) {
                                return fallback;
                            }
                            throw new UnknownHostException("Could not resolve " + hostname);
                        }
                    }
                })
                .build();
        this.mainHandler = new Handler(Looper.getMainLooper());
        warmVisitorDataAsync();
    }

    private void warmVisitorDataAsync() {
        apiExecutor.execute(this::ensureVisitorData);
    }

    private static List<InetAddress> resolveFallback(String hostname) {
        List<InetAddress> list = new ArrayList<>();
        try {
            if ("www.youtube.com".equalsIgnoreCase(hostname)) {
                for (String ip : Arrays.asList("142.251.154.4", "142.251.150.4", "142.251.157.4", "142.251.155.4")) {
                    list.add(InetAddress.getByAddress(hostname, InetAddress.getByName(ip).getAddress()));
                }
                return list;
            } else if ("suggestqueries-clients6.youtube.com".equalsIgnoreCase(hostname)) {
                for (String ip : Arrays.asList("142.250.193.142", "142.251.150.4")) {
                    list.add(InetAddress.getByAddress(hostname, InetAddress.getByName(ip).getAddress()));
                }
                return list;
            } else if ("i.ytimg.com".equalsIgnoreCase(hostname)) {
                for (String ip : Arrays.asList("142.251.148.6", "142.251.146.6", "192.178.41.6")) {
                    list.add(InetAddress.getByAddress(hostname, InetAddress.getByName(ip).getAddress()));
                }
                return list;
            } else if ("m.youtube.com".equalsIgnoreCase(hostname)) {
                for (String ip : Arrays.asList("142.250.122.102", "142.250.122.100", "142.250.122.138")) {
                    list.add(InetAddress.getByAddress(hostname, InetAddress.getByName(ip).getAddress()));
                }
                return list;
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static synchronized YouTubeApiHelper getInstance() {
        if (instance == null) {
            instance = new YouTubeApiHelper();
        }
        return instance;
    }

    public static class SearchResult {
        private final List<MusicTrack> tracks;
        private final String continuationToken;

        public SearchResult(List<MusicTrack> tracks, String continuationToken) {
            this.tracks = tracks != null ? tracks : new ArrayList<>();
            this.continuationToken = continuationToken;
        }

        public List<MusicTrack> getTracks() {
            return tracks;
        }

        public String getContinuationToken() {
            return continuationToken;
        }

        public boolean hasMore() {
            return continuationToken != null && !continuationToken.isEmpty();
        }
    }

    public void search(String query, Callback<SearchResult> callback) {
        searchInternal(query, null, callback);
    }

    public void searchTracks(String query, Callback<List<MusicTrack>> callback) {
        search(query, new Callback<SearchResult>() {
            @Override
            public void onSuccess(SearchResult result) {
                callback.onSuccess(result.getTracks());
            }

            @Override
            public void onError(Exception e) {
                callback.onError(e);
            }
        });
    }

    public void searchContinuation(String continuationToken, Callback<SearchResult> callback) {
        searchInternal(null, continuationToken, callback);
    }

    private void searchInternal(String query, String continuationToken, Callback<SearchResult> callback) {
        if (continuationToken == null && query != null) {
            CachedSearch cached = searchCache.get(query.trim().toLowerCase(java.util.Locale.US));
            if (cached != null && cached.isValid()) {
                mainHandler.post(() -> callback.onSuccess(cached.result));
                return;
            }
        }
        apiExecutor.execute(() -> {
            try {
                SearchResult result = executeSearchSync(query, continuationToken);
                if (continuationToken == null && query != null && !result.getTracks().isEmpty()) {
                    List<MusicTrack> ranked = MusicRecommendationEngine.rankSearchResults(query, result.getTracks());
                    result = new SearchResult(ranked, result.getContinuationToken());
                    searchCache.put(query.trim().toLowerCase(java.util.Locale.US), new CachedSearch(result));
                }
                final SearchResult finalRes = result;
                mainHandler.post(() -> callback.onSuccess(finalRes));
            } catch (Throwable e) {
                Log.e(TAG, "Search error: " + e.getMessage(), e);
                mainHandler.post(() -> callback.onError(new Exception(e.getMessage())));
            }
        });
    }

    public SearchResult executeSearchSync(String query, String continuationToken) throws IOException {
        JsonObject clientObj = new JsonObject();
        clientObj.addProperty("clientName", "WEB");
        clientObj.addProperty("clientVersion", "2.20240101.01.00");
        clientObj.addProperty("hl", "en");
        clientObj.addProperty("gl", "US");

        JsonObject contextObj = new JsonObject();
        contextObj.add("client", clientObj);

        JsonObject bodyObj = new JsonObject();
        bodyObj.add("context", contextObj);

        if (continuationToken != null && !continuationToken.isEmpty()) {
            bodyObj.addProperty("continuation", continuationToken);
        } else if (query != null) {
            bodyObj.addProperty("query", query);
        }

        RequestBody body = RequestBody.create(bodyObj.toString(), JSON_MEDIA_TYPE);
        Request request = new Request.Builder()
                .url(SEARCH_URL)
                .post(body)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/")
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("Unexpected HTTP code " + response.code());
            }
            String responseStr = response.body().string();
            return parseSearchResultWithContinuation(responseStr);
        }
    }

    private static final String FEED_DISK_PREF = "ymusic_feed_disk_cache_v4";
    private static final long FEED_DISK_TTL_MS = 20 * 60 * 1000L; // 20 min fast-boot TTL
    private static final com.google.gson.Gson FEED_GSON = new com.google.gson.Gson();

    public List<MusicTrack> getCachedFeedSync(android.content.Context context, String category) {
        if (context == null || category == null) return new ArrayList<>();
        try {
            android.content.SharedPreferences sp = context.getSharedPreferences(FEED_DISK_PREF, android.content.Context.MODE_PRIVATE);
            String key = category.toLowerCase(java.util.Locale.US).replaceAll("[^a-z0-9]", "_");
            String json = sp.getString("tracks_" + key, null);
            if (json == null || json.isEmpty()) return new ArrayList<>();
            java.lang.reflect.Type t = new com.google.gson.reflect.TypeToken<List<MusicTrack>>() {}.getType();
            List<MusicTrack> list = FEED_GSON.fromJson(json, t);
            return list != null ? list : new ArrayList<>();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public boolean isDiskFeedFresh(android.content.Context context, String category) {
        if (context == null || category == null) return false;
        android.content.SharedPreferences sp = context.getSharedPreferences(FEED_DISK_PREF, android.content.Context.MODE_PRIVATE);
        String key = category.toLowerCase(java.util.Locale.US).replaceAll("[^a-z0-9]", "_");
        long ts = sp.getLong("ts_" + key, 0L);
        return (System.currentTimeMillis() - ts) < FEED_DISK_TTL_MS;
    }

    private void saveCachedFeedSync(android.content.Context context, String category, List<MusicTrack> tracks) {
        if (context == null || category == null || tracks == null || tracks.isEmpty()) return;
        try {
            android.content.SharedPreferences sp = context.getSharedPreferences(FEED_DISK_PREF, android.content.Context.MODE_PRIVATE);
            String key = category.toLowerCase(java.util.Locale.US).replaceAll("[^a-z0-9]", "_");
            int limit = Math.min(35, tracks.size());
            sp.edit()
                    .putString("tracks_" + key, FEED_GSON.toJson(tracks.subList(0, limit)))
                    .putLong("ts_" + key, System.currentTimeMillis())
                    .apply();
        } catch (Exception ignored) {}
    }

    public void getRelatedRadioTracks(String videoId, Callback<List<MusicTrack>> callback) {
        getSmartUpNextTracks(null, videoId, null, null, null, callback);
    }

    /**
     * Unbreakable multi-source Up Next / Smart Radio fetcher:
     * 1) YouTube WEB /next (playlistPanelVideoRenderer + secondaryResults lockupViewModel + compactVideoRenderer)
     * 2) YouTube Music WEB_REMIX /next (RDAMVM<videoId>)
     * 3) Artist/Mix search fallback + offline harvested cache
     */
    public void getSmartUpNextTracks(
            android.content.Context context,
            String videoId,
            String artistHint,
            java.util.Set<String> excludeIds,
            java.util.Set<String> excludeTitleKeys,
            Callback<List<MusicTrack>> callback) {
        if (videoId == null || videoId.isEmpty()) {
            mainHandler.post(() -> callback.onError(new IllegalArgumentException("Video ID is empty")));
            return;
        }
        apiExecutor.execute(() -> {
            try {
                java.util.Set<String> blockedIds = new java.util.HashSet<>();
                blockedIds.add(videoId);
                if (excludeIds != null) blockedIds.addAll(excludeIds);
                java.util.Set<String> blockedTitles = new java.util.HashSet<>();
                if (excludeTitleKeys != null) blockedTitles.addAll(excludeTitleKeys);

                List<MusicTrack> collected = new ArrayList<>();
                List<MusicTrack> rawCached = relatedCache.get(videoId);
                if (rawCached != null && !rawCached.isEmpty()) {
                    appendFilteredUnique(rawCached, collected, blockedIds, blockedTitles, 20);
                }

                if (collected.size() < 6) {
                    List<MusicTrack> webNext = fetchNextRadioSync(videoId, false);
                    if (!webNext.isEmpty()) {
                        relatedCache.put(videoId, webNext);
                        if (context != null) {
                            MusicRecommendationEngine.harvestRelatedTracks(context, videoId, webNext);
                        }
                        appendFilteredUnique(webNext, collected, blockedIds, blockedTitles, 20);
                    }
                }

                if (collected.size() < 5) {
                    List<MusicTrack> ytMusicNext = fetchNextRadioSync(videoId, true);
                    if (!ytMusicNext.isEmpty()) {
                        if (context != null) {
                            MusicRecommendationEngine.harvestRelatedTracks(context, videoId, ytMusicNext);
                        }
                        appendFilteredUnique(ytMusicNext, collected, blockedIds, blockedTitles, 20);
                    }
                }

                if (collected.size() < 4 && artistHint != null && !artistHint.trim().isEmpty()
                        && !"YouTube Music".equalsIgnoreCase(artistHint)
                        && !"YouTube Artist".equalsIgnoreCase(artistHint)
                        && !"Unknown Artist".equalsIgnoreCase(artistHint)) {
                    try {
                        SearchResult sr = executeSearchSync(artistHint.trim() + " best hits mix", null);
                        if (sr != null && sr.getTracks() != null) {
                            appendFilteredUnique(sr.getTracks(), collected, blockedIds, blockedTitles, 20);
                        }
                    } catch (Exception ignored) {}
                }

                if (collected.size() < 4 && context != null) {
                    List<MusicTrack> offline = MusicRecommendationEngine.getOfflineHarvestedRecommendations(
                            context, blockedIds, blockedTitles, 10);
                    appendFilteredUnique(offline, collected, blockedIds, blockedTitles, 20);
                }

                final List<MusicTrack> out = collected;
                mainHandler.post(() -> callback.onSuccess(out));
            } catch (Exception e) {
                Log.w(TAG, "Smart Up Next fallback triggered for " + videoId + ": " + e.getMessage());
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    private void appendFilteredUnique(
            List<MusicTrack> src,
            List<MusicTrack> dst,
            java.util.Set<String> blockedIds,
            java.util.Set<String> blockedTitles,
            int maxTotal) {
        if (src == null) return;
        for (MusicTrack t : src) {
            if (dst.size() >= maxTotal) break;
            if (t == null || t.getId() == null || !blockedIds.add(t.getId())) continue;
            int sec = com.zez.manager.music.player.MusicPlayerManager.parseDurationToSeconds(t.getDuration());
            if (sec > 0 && (sec < 40 || sec > 1200)) continue;
            String tKey = MusicRecommendationEngine.normalizeTitleKey(t.getTitle());
            if (tKey.length() >= 4 && !blockedTitles.add(tKey)) continue;
            dst.add(t);
        }
    }

    private List<MusicTrack> fetchNextRadioSync(String videoId, boolean useYtMusicRemix) {
        try {
            JsonObject clientObj = new JsonObject();
            String url;
            Request.Builder reqBuilder = new Request.Builder();
            if (useYtMusicRemix) {
                clientObj.addProperty("clientName", "WEB_REMIX");
                clientObj.addProperty("clientVersion", "1.20260707.12.00");
                clientObj.addProperty("hl", "en");
                clientObj.addProperty("gl", "IN");
                url = "https://music.youtube.com/youtubei/v1/next?prettyPrint=false";
                reqBuilder.header("Origin", "https://music.youtube.com")
                        .header("Referer", "https://music.youtube.com/")
                        .header("X-Youtube-Client-Name", "67")
                        .header("X-Youtube-Client-Version", "1.20260707.12.00");
            } else {
                clientObj.addProperty("clientName", "WEB");
                clientObj.addProperty("clientVersion", "2.20250101.01.00");
                clientObj.addProperty("hl", "en");
                clientObj.addProperty("gl", "IN");
                url = "https://www.youtube.com/youtubei/v1/next?prettyPrint=false";
                reqBuilder.header("Origin", "https://www.youtube.com")
                        .header("Referer", "https://www.youtube.com/");
            }

            JsonObject contextObj = new JsonObject();
            contextObj.add("client", clientObj);

            JsonObject bodyObj = new JsonObject();
            bodyObj.add("context", contextObj);
            bodyObj.addProperty("videoId", videoId);
            bodyObj.addProperty("playlistId", (useYtMusicRemix ? "RDAMVM" : "RD") + videoId);
            if (useYtMusicRemix) {
                bodyObj.addProperty("isAudioOnly", true);
                bodyObj.addProperty("enablePersistentPlaylistPanel", true);
            }

            Request req = reqBuilder
                    .url(url)
                    .post(RequestBody.create(bodyObj.toString(), JSON_MEDIA_TYPE))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .build();

            try (Response resp = httpClient.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) {
                    return new ArrayList<>();
                }
                return parseRelatedNextTracks(resp.body().string(), videoId);
            }
        } catch (Exception e) {
            Log.w(TAG, "fetchNextRadioSync(" + useYtMusicRemix + ") failed: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    private List<MusicTrack> parseRelatedNextTracks(String jsonStr, String seedVideoId) {
        List<MusicTrack> tracks = new ArrayList<>();
        java.util.HashSet<String> seenIds = new java.util.HashSet<>();
        if (seedVideoId != null) seenIds.add(seedVideoId);
        try {
            JsonObject root = JsonParser.parseString(jsonStr).getAsJsonObject();
            List<JsonObject> nodes = new ArrayList<>();
            findVideoNodes(root, nodes);
            for (JsonObject node : nodes) {
                MusicTrack parsed = parseAnyVideoNode(node);
                if (parsed != null && parsed.getId() != null && seenIds.add(parsed.getId())) {
                    tracks.add(parsed);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Error parsing /next related tracks: " + e.getMessage());
        }
        return tracks;
    }

    private static String extractText(JsonElement el) {
        if (el == null || el.isJsonNull()) return "";
        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();
            if (o.has("simpleText")) return o.get("simpleText").getAsString();
            if (o.has("runs") && o.get("runs").isJsonArray()) {
                StringBuilder sb = new StringBuilder();
                for (JsonElement r : o.getAsJsonArray("runs")) {
                    if (r.isJsonObject() && r.getAsJsonObject().has("text")) {
                        sb.append(r.getAsJsonObject().get("text").getAsString());
                    }
                }
                return sb.toString().trim();
            }
        }
        return "";
    }

    public void getPersonalizedFeed(android.content.Context context, String category, boolean forceRefresh, Callback<SearchResult> callback) {
        if (!forceRefresh && context != null) {
            List<MusicTrack> cachedDisk = getCachedFeedSync(context, category);
            if (!cachedDisk.isEmpty() && isDiskFeedFresh(context, category)) {
                mainHandler.post(() -> callback.onSuccess(new SearchResult(cachedDisk, null)));
                return;
            }
        }
        apiExecutor.execute(() -> {
            try {
                if ("YT Music".equalsIgnoreCase(category) || "Charts".equalsIgnoreCase(category) || "Explore".equalsIgnoreCase(category)) {
                    String browseId = "Charts".equalsIgnoreCase(category) ? "FEmusic_charts"
                            : ("Explore".equalsIgnoreCase(category) ? "FEmusic_explore" : "FEmusic_home");
                    List<MusicTrack> ytm = fetchYtMusicBrowseSync(browseId);
                    if (!ytm.isEmpty()) {
                        if (context != null) saveCachedFeedSync(context, category, ytm);
                        final SearchResult ytmRes = new SearchResult(ytm, null);
                        mainHandler.post(() -> callback.onSuccess(ytmRes));
                        return;
                    }
                }
                List<String> queries = MusicRecommendationEngine.buildHomeQueries(context, category, forceRefresh);
                List<java.util.concurrent.Future<SearchResult>> futures = new ArrayList<>();
                for (String q : queries) {
                    futures.add(apiExecutor.submit(() -> {
                        String cacheKey = "feed:" + q.toLowerCase(java.util.Locale.US);
                        if (!forceRefresh) {
                            CachedSearch cached = searchCache.get(cacheKey);
                            if (cached != null && cached.isValid()) return cached.result;
                        }
                        try {
                            SearchResult sr = executeSearchSync(q, null);
                            if (sr != null && !sr.getTracks().isEmpty()) {
                                searchCache.put(cacheKey, new CachedSearch(sr));
                            }
                            return sr;
                        } catch (Exception ignored) {
                            return null;
                        }
                    }));
                }
                List<List<MusicTrack>> buckets = new ArrayList<>();
                String lastCont = null;
                for (java.util.concurrent.Future<SearchResult> f : futures) {
                    try {
                        SearchResult sr = f.get(10, TimeUnit.SECONDS);
                        if (sr != null && !sr.getTracks().isEmpty()) {
                            buckets.add(sr.getTracks());
                            lastCont = sr.getContinuationToken();
                        }
                    } catch (Exception ignored) {}
                }
                List<MusicTrack> merged = MusicRecommendationEngine.mergeDiverseFeed(context, buckets);
                if (merged.isEmpty()) {
                    List<MusicTrack> fallbackHist = MusicHistoryManager.getPlaybackHistory(context);
                    if (!fallbackHist.isEmpty()) {
                        final SearchResult offlineRes = new SearchResult(fallbackHist, null);
                        mainHandler.post(() -> callback.onSuccess(offlineRes));
                        return;
                    }
                    mainHandler.post(() -> callback.onError(new IOException("Unable to load feed")));
                    return;
                }
                if (context != null) saveCachedFeedSync(context, category, merged);
                final SearchResult res = new SearchResult(merged, lastCont);
                mainHandler.post(() -> callback.onSuccess(res));
            } catch (Throwable t) {
                List<MusicTrack> fallbackHist = MusicHistoryManager.getPlaybackHistory(context);
                if (!fallbackHist.isEmpty()) {
                    mainHandler.post(() -> callback.onSuccess(new SearchResult(fallbackHist, null)));
                } else {
                    mainHandler.post(() -> callback.onError(new Exception(t.getMessage())));
                }
            }
        });
    }

    private List<MusicTrack> fetchYtMusicBrowseSync(String browseId) {
        try {
            JsonObject clientObj = new JsonObject();
            clientObj.addProperty("clientName", "WEB_REMIX");
            clientObj.addProperty("clientVersion", "1.20260707.12.00");
            clientObj.addProperty("hl", "en");
            clientObj.addProperty("gl", "IN");

            JsonObject contextObj = new JsonObject();
            contextObj.add("client", clientObj);
            JsonObject bodyObj = new JsonObject();
            bodyObj.add("context", contextObj);
            bodyObj.addProperty("browseId", browseId);

            Request req = new Request.Builder()
                    .url("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false")
                    .post(RequestBody.create(bodyObj.toString(), JSON_MEDIA_TYPE))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
                    .header("Origin", "https://music.youtube.com")
                    .header("Referer", "https://music.youtube.com/")
                    .header("X-Youtube-Client-Name", "67")
                    .header("X-Youtube-Client-Version", "1.20260707.12.00")
                    .build();

            try (Response resp = httpClient.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return new ArrayList<>();
                JsonObject root = JsonParser.parseString(resp.body().string()).getAsJsonObject();
                List<JsonObject> nodes = new ArrayList<>();
                findVideoNodes(root, nodes);
                List<MusicTrack> out = new ArrayList<>();
                java.util.HashSet<String> seen = new java.util.HashSet<>();
                for (JsonObject node : nodes) {
                    MusicTrack t = parseAnyVideoNode(node);
                    if (t != null && t.getId() != null && seen.add(t.getId())) {
                        out.add(t);
                    }
                }
                return out;
            }
        } catch (Exception e) {
            Log.w(TAG, "fetchYtMusicBrowseSync(" + browseId + ") failed: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    public void getTrending(String category, Callback<SearchResult> callback) {
        String searchQuery = "Trending Music";
        if (category != null && !category.isEmpty()) {
            if ("Viral 50".equalsIgnoreCase(category) || "Viral".equalsIgnoreCase(category)) {
                searchQuery = "Viral 50 Global Songs Trending Music Hits";
            } else if ("Top tracks".equalsIgnoreCase(category) || "Top Charts".equalsIgnoreCase(category)) {
                searchQuery = "Top 100 Songs Global Billboard Music Charts";
            } else if ("YT Music".equalsIgnoreCase(category) || "YouTube Music".equalsIgnoreCase(category)) {
                searchQuery = "YouTube Music Top Charts and Viral Hits";
            } else if ("New releases".equalsIgnoreCase(category)) {
                searchQuery = "New Music Releases Official Audio";
            } else if ("Recommended".equalsIgnoreCase(category)) {
                searchQuery = "Popular Music Hits";
            } else if ("Charts".equalsIgnoreCase(category)) {
                searchQuery = "Top 50 Songs Billboard Charts";
            } else {
                searchQuery = category + " Music";
            }
        }
        search(searchQuery, callback);
    }

    public void getSuggestions(String query, Callback<List<String>> callback) {
        if (query == null || query.trim().isEmpty()) {
            mainHandler.post(() -> callback.onSuccess(new ArrayList<>()));
            return;
        }

        new Thread(() -> {
            try {
                String encoded = URLEncoder.encode(query.trim(), "UTF-8");
                Request request = new Request.Builder()
                        .url(SUGGEST_URL + encoded)
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                        .build();

                Response response = httpClient.newCall(request).execute();
                if (!response.isSuccessful() || response.body() == null) {
                    mainHandler.post(() -> callback.onSuccess(new ArrayList<>()));
                    return;
                }

                String body = response.body().string();
                List<String> suggestions = parseSuggestions(body);
                mainHandler.post(() -> callback.onSuccess(suggestions));
            } catch (Exception e) {
                Log.e(TAG, "Suggest error", e);
                mainHandler.post(() -> callback.onSuccess(new ArrayList<>()));
            }
        }).start();
    }

    private SearchResult parseSearchResultWithContinuation(String jsonStr) {
        List<MusicTrack> tracks = new ArrayList<>();
        String nextToken = null;
        try {
            JsonObject root = JsonParser.parseString(jsonStr).getAsJsonObject();
            List<JsonObject> videoNodes = new ArrayList<>();
            findVideoNodes(root, videoNodes);
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (JsonObject v : videoNodes) {
                MusicTrack track = parseAnyVideoNode(v);
                if (track != null && track.getId() != null && seen.add(track.getId())) {
                    tracks.add(track);
                }
            }
            nextToken = findContinuationToken(root);
        } catch (Exception e) {
            Log.e(TAG, "Error parsing search results", e);
        }
        return new SearchResult(tracks, nextToken);
    }

    private void findVideoNodes(JsonElement el, List<JsonObject> list) {
        if (el == null || el.isJsonNull()) return;
        if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            for (String nodeKey : new String[]{
                    "videoRenderer",
                    "compactVideoRenderer",
                    "gridVideoRenderer",
                    "playlistPanelVideoRenderer",
                    "lockupViewModel",
                    "musicResponsiveListItemRenderer",
                    "musicTwoRowItemRenderer"
            }) {
                if (obj.has(nodeKey) && obj.get(nodeKey).isJsonObject()) {
                    JsonObject wrapped = new JsonObject();
                    wrapped.addProperty("_nodeType", nodeKey);
                    wrapped.add("data", obj.getAsJsonObject(nodeKey));
                    list.add(wrapped);
                    return;
                }
            }
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                findVideoNodes(entry.getValue(), list);
            }
        } else if (el.isJsonArray()) {
            for (JsonElement item : el.getAsJsonArray()) {
                findVideoNodes(item, list);
            }
        }
    }

    private MusicTrack parseAnyVideoNode(JsonObject wrapper) {
        if (wrapper == null) return null;
        String type = wrapper.has("_nodeType") ? wrapper.get("_nodeType").getAsString() : "";
        JsonObject data = wrapper.has("data") ? wrapper.getAsJsonObject("data") : wrapper;
        if ("lockupViewModel".equals(type)) {
            return parseLockupViewModel(data);
        }
        if ("musicResponsiveListItemRenderer".equals(type)) {
            return parseMusicResponsiveItem(data);
        }
        if ("musicTwoRowItemRenderer".equals(type)) {
            return parseMusicTwoRowItem(data);
        }
        return parseSingleVideoRenderer(data);
    }

    private MusicTrack parseLockupViewModel(JsonObject lv) {
        try {
            String videoId = lv.has("contentId") ? lv.get("contentId").getAsString() : null;
            String ctype = lv.has("contentType") ? lv.get("contentType").getAsString() : "";
            if (videoId == null || videoId.length() != 11) return null;
            if (!ctype.isEmpty() && !ctype.contains("VIDEO")) return null;

            String title = "";
            String artist = "YouTube Music";
            String views = "";
            if (lv.has("metadata") && lv.getAsJsonObject("metadata").has("lockupMetadataViewModel")) {
                JsonObject meta = lv.getAsJsonObject("metadata").getAsJsonObject("lockupMetadataViewModel");
                if (meta.has("title")) {
                    title = extractLockupText(meta.get("title"));
                }
                if (meta.has("metadata") && meta.getAsJsonObject("metadata").has("contentMetadataViewModel")) {
                    JsonObject cm = meta.getAsJsonObject("metadata").getAsJsonObject("contentMetadataViewModel");
                    if (cm.has("metadataRows") && cm.get("metadataRows").isJsonArray()) {
                        JsonArray rows = cm.getAsJsonArray("metadataRows");
                        if (rows.size() > 0) artist = extractLockupRowText(rows.get(0));
                        if (rows.size() > 1) views = extractLockupRowText(rows.get(1));
                    }
                }
            }
            if (title.isEmpty()) return null;
            if (artist.isEmpty()) artist = "YouTube Music";

            String thumbUrl = extractThumbFromSources(lv);
            String duration = extractBadgeDuration(lv.get("contentImage"));
            return new MusicTrack(videoId, title, artist, duration, MusicTrack.normalizeThumbUrl(thumbUrl, videoId), views);
        } catch (Exception ignored) {
            return null;
        }
    }

    private MusicTrack parseMusicTwoRowItem(JsonObject r) {
        try {
            if (!r.has("navigationEndpoint") || !r.get("navigationEndpoint").isJsonObject()) return null;
            JsonObject nav = r.getAsJsonObject("navigationEndpoint");
            if (!nav.has("watchEndpoint") || !nav.getAsJsonObject("watchEndpoint").has("videoId")) return null;
            String videoId = nav.getAsJsonObject("watchEndpoint").get("videoId").getAsString();
            String title = extractText(r.get("title"));
            if (videoId == null || videoId.isEmpty() || title.isEmpty()) return null;
            String sub = extractText(r.get("subtitle"));
            String artist = sub.isEmpty() ? "YouTube Music" : sub;
            String rawThumb = extractMusicThumbnailUrl(r.get("thumbnailRenderer"));
            return new MusicTrack(videoId, title, artist, "--:--", MusicTrack.normalizeThumbUrl(rawThumb, videoId), "");
        } catch (Exception ignored) {
            return null;
        }
    }

    private MusicTrack parseMusicResponsiveItem(JsonObject r) {
        try {
            String videoId = null;
            if (r.has("playlistItemData") && r.getAsJsonObject("playlistItemData").has("videoId")) {
                videoId = r.getAsJsonObject("playlistItemData").get("videoId").getAsString();
            }
            if ((videoId == null || videoId.isEmpty()) && r.has("overlay")) {
                videoId = findNestedString(r.get("overlay"), "videoId");
            }
            if (videoId == null || videoId.isEmpty()) return null;

            String title = "";
            String artist = "YouTube Music";
            String duration = "--:--";
            if (r.has("flexColumns") && r.get("flexColumns").isJsonArray()) {
                JsonArray cols = r.getAsJsonArray("flexColumns");
                if (cols.size() > 0 && cols.get(0).isJsonObject()) {
                    JsonObject c0 = cols.get(0).getAsJsonObject().getAsJsonObject("musicResponsiveListItemFlexColumnRenderer");
                    if (c0 != null) title = extractText(c0.get("text"));
                }
                if (cols.size() > 1 && cols.get(1).isJsonObject()) {
                    JsonObject c1 = cols.get(1).getAsJsonObject().getAsJsonObject("musicResponsiveListItemFlexColumnRenderer");
                    if (c1 != null) {
                        String sub = extractText(c1.get("text"));
                        if (!sub.isEmpty()) {
                            String[] parts = sub.split("•");
                            artist = parts[0].trim();
                            for (String p : parts) {
                                String pt = p.trim();
                                if (pt.matches("^\\d+:\\d{2}(:\\d{2})?$")) {
                                    duration = pt;
                                }
                            }
                        }
                    }
                }
            }
            if (title.isEmpty()) return null;
            String rawThumb = extractMusicThumbnailUrl(r.get("thumbnail"));
            return new MusicTrack(videoId, title, artist, duration, MusicTrack.normalizeThumbUrl(rawThumb, videoId), "");
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String extractLockupText(JsonElement el) {
        if (el == null || !el.isJsonObject()) return extractText(el);
        JsonObject obj = el.getAsJsonObject();
        if (obj.has("content")) return obj.get("content").getAsString().trim();
        return extractText(el);
    }

    private static String extractLockupRowText(JsonElement rowEl) {
        if (rowEl == null || !rowEl.isJsonObject()) return "";
        JsonObject row = rowEl.getAsJsonObject();
        if (!row.has("metadataParts") || !row.get("metadataParts").isJsonArray()) return "";
        StringBuilder sb = new StringBuilder();
        for (JsonElement p : row.getAsJsonArray("metadataParts")) {
            if (!p.isJsonObject()) continue;
            JsonObject po = p.getAsJsonObject();
            String t = extractLockupText(po.get("text"));
            if (!t.isEmpty() && !t.toLowerCase(java.util.Locale.US).contains("view full")) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(t);
            }
        }
        return sb.toString();
    }

    private static String extractThumbFromSources(JsonObject lv) {
        try {
            JsonObject ci = lv.getAsJsonObject("contentImage");
            if (ci == null) return "";
            JsonElement sourcesEl = findNestedElement(ci, "sources");
            if (sourcesEl != null && sourcesEl.isJsonArray()) {
                JsonArray arr = sourcesEl.getAsJsonArray();
                if (arr.size() > 0 && arr.get(arr.size() - 1).isJsonObject()) {
                    JsonObject last = arr.get(arr.size() - 1).getAsJsonObject();
                    if (last.has("url")) return last.get("url").getAsString();
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static String extractMusicThumbnailUrl(JsonElement thumbRenderer) {
        try {
            if (thumbRenderer == null || !thumbRenderer.isJsonObject()) return "";
            JsonObject mtr = thumbRenderer.getAsJsonObject().getAsJsonObject("musicThumbnailRenderer");
            if (mtr == null || !mtr.has("thumbnail")) return "";
            JsonArray arr = mtr.getAsJsonObject("thumbnail").getAsJsonArray("thumbnails");
            if (arr != null && arr.size() > 0) {
                String url = arr.get(arr.size() - 1).getAsJsonObject().get("url").getAsString();
                if (url.contains("googleusercontent.com/") && url.contains("=w")) {
                    url = url.replaceAll("=w\\d+-h\\d+", "=w480-h480");
                }
                return url;
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static String extractBadgeDuration(JsonElement el) {
        if (el == null || el.isJsonNull()) return "--:--";
        if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("thumbnailBadgeViewModel") && obj.get("thumbnailBadgeViewModel").isJsonObject()) {
                JsonObject b = obj.getAsJsonObject("thumbnailBadgeViewModel");
                if (b.has("text")) {
                    String txt = b.get("text").getAsString().trim();
                    if (txt.matches("^\\d+(:\\d{1,2}){1,2}$")) return txt;
                }
            }
            for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                String found = extractBadgeDuration(e.getValue());
                if (!"--:--".equals(found)) return found;
            }
        } else if (el.isJsonArray()) {
            for (JsonElement child : el.getAsJsonArray()) {
                String found = extractBadgeDuration(child);
                if (!"--:--".equals(found)) return found;
            }
        }
        return "--:--";
    }

    private static JsonElement findNestedElement(JsonElement el, String key) {
        if (el == null || el.isJsonNull()) return null;
        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();
            if (o.has(key)) return o.get(key);
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                JsonElement r = findNestedElement(e.getValue(), key);
                if (r != null) return r;
            }
        } else if (el.isJsonArray()) {
            for (JsonElement c : el.getAsJsonArray()) {
                JsonElement r = findNestedElement(c, key);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static String findNestedString(JsonElement el, String key) {
        JsonElement found = findNestedElement(el, key);
        return found != null && found.isJsonPrimitive() ? found.getAsString() : null;
    }

    private String findContinuationToken(JsonElement el) {
        if (el == null) return null;
        if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("continuationCommand") && obj.get("continuationCommand").isJsonObject()) {
                JsonObject cmd = obj.getAsJsonObject("continuationCommand");
                if (cmd.has("token") && !cmd.get("token").getAsString().isEmpty()) {
                    return cmd.get("token").getAsString();
                }
            }
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                String token = findContinuationToken(entry.getValue());
                if (token != null) return token;
            }
        } else if (el.isJsonArray()) {
            for (JsonElement item : el.getAsJsonArray()) {
                String token = findContinuationToken(item);
                if (token != null) return token;
            }
        }
        return null;
    }

    private MusicTrack parseSingleVideoRenderer(JsonObject v) {
        if (v == null) return null;
        try {
            String videoId = v.has("videoId") ? v.get("videoId").getAsString() : null;
            if (videoId == null || videoId.isEmpty()) return null;

            // Extract title
            String title = "";
            if (v.has("title")) {
                JsonObject titleObj = v.getAsJsonObject("title");
                if (titleObj.has("runs")) {
                    JsonArray runs = titleObj.getAsJsonArray("runs");
                    if (runs.size() > 0) {
                        title = runs.get(0).getAsJsonObject().get("text").getAsString();
                    }
                } else if (titleObj.has("simpleText")) {
                    title = titleObj.get("simpleText").getAsString();
                }
            }

            // Extract artist
            String artist = "YouTube Artist";
            if (v.has("ownerText")) {
                JsonObject ownerObj = v.getAsJsonObject("ownerText");
                if (ownerObj.has("runs")) {
                    JsonArray runs = ownerObj.getAsJsonArray("runs");
                    if (runs.size() > 0) {
                        artist = runs.get(0).getAsJsonObject().get("text").getAsString();
                    }
                }
            } else if (v.has("shortBylineText")) {
                JsonObject shortObj = v.getAsJsonObject("shortBylineText");
                if (shortObj.has("runs")) {
                    JsonArray runs = shortObj.getAsJsonArray("runs");
                    if (runs.size() > 0) {
                        artist = runs.get(0).getAsJsonObject().get("text").getAsString();
                    }
                }
            }

            // Extract duration
            String duration = "--:--";
            if (v.has("lengthText")) {
                JsonObject lenObj = v.getAsJsonObject("lengthText");
                if (lenObj.has("simpleText")) {
                    duration = lenObj.get("simpleText").getAsString();
                } else if (lenObj.has("runs")) {
                    JsonArray runs = lenObj.getAsJsonArray("runs");
                    if (runs.size() > 0 && runs.get(0).getAsJsonObject().has("text")) {
                        duration = runs.get(0).getAsJsonObject().get("text").getAsString();
                    }
                }
            }
            if ("--:--".equals(duration) && v.has("thumbnailOverlays")) {
                try {
                    JsonArray overlays = v.getAsJsonArray("thumbnailOverlays");
                    for (JsonElement o : overlays) {
                        if (!o.isJsonObject()) continue;
                        JsonObject ro = o.getAsJsonObject();
                        if (ro.has("thumbnailOverlayTimeStatusRenderer")) {
                            JsonObject timeObj = ro.getAsJsonObject("thumbnailOverlayTimeStatusRenderer");
                            if (timeObj != null && timeObj.has("text")) {
                                JsonObject textObj = timeObj.getAsJsonObject("text");
                                if (textObj.has("simpleText")) {
                                    duration = textObj.get("simpleText").getAsString();
                                    break;
                                } else if (textObj.has("runs")) {
                                    JsonArray r = textObj.getAsJsonArray("runs");
                                    if (r.size() > 0 && r.get(0).getAsJsonObject().has("text")) {
                                        duration = r.get(0).getAsJsonObject().get("text").getAsString();
                                        break;
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }

            // Extract view count
            String views = "";
            if (v.has("viewCountText")) {
                JsonObject viewObj = v.getAsJsonObject("viewCountText");
                if (viewObj.has("simpleText")) {
                    views = viewObj.get("simpleText").getAsString();
                } else if (viewObj.has("runs")) {
                    StringBuilder sb = new StringBuilder();
                    for (JsonElement r : viewObj.getAsJsonArray("runs")) {
                        sb.append(r.getAsJsonObject().get("text").getAsString());
                    }
                    views = sb.toString();
                }
            }

            // Extract best thumbnail
            String thumbUrl = "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg";
            if (v.has("thumbnail")) {
                JsonObject thumbObj = v.getAsJsonObject("thumbnail");
                if (thumbObj.has("thumbnails")) {
                    JsonArray thumbs = thumbObj.getAsJsonArray("thumbnails");
                    if (thumbs.size() > 0) {
                        thumbUrl = thumbs.get(thumbs.size() - 1).getAsJsonObject().get("url").getAsString();
                    }
                }
            }

            return new MusicTrack(videoId, title, artist, duration, MusicTrack.normalizeThumbUrl(thumbUrl, videoId), views);
        } catch (Exception ignored) {
            return null;
        }
    }

    private List<MusicTrack> parseSearchResults(String jsonStr) {
        return parseSearchResultWithContinuation(jsonStr).getTracks();
    }

    public void extractAudioStream(String videoId, Callback<String> callback) {
        if (videoId == null || videoId.isEmpty()) {
            mainHandler.post(() -> callback.onError(new IllegalArgumentException("Video ID is empty")));
            return;
        }

        CachedStream cached = streamCache.get(videoId);
        if (cached != null && cached.isValid() && cached.fastStreamUrl != null) {
            mainHandler.post(() -> callback.onSuccess(cached.fastStreamUrl));
            return;
        }

        apiExecutor.execute(() -> {
            Object lock = streamLocks.computeIfAbsent(videoId, k -> new Object());
            synchronized (lock) {
                String url = getStreamUrlSync(videoId, true);
                if (url != null && !url.isEmpty()) {
                    mainHandler.post(() -> callback.onSuccess(url));
                } else {
                    mainHandler.post(() -> callback.onError(new IOException("Could not resolve playable audio stream for " + videoId)));
                }
            }
        });
    }

    private String cachedVisitorData = null;
    private int cachedSts = 20775;

    private synchronized String ensureVisitorData() {
        if (cachedVisitorData != null && !cachedVisitorData.isEmpty()) {
            return cachedVisitorData;
        }
        OkHttpClient fastClient = httpClient.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .build();

        // 1. Fast lightweight ~200B Innertube visitor_id probe first (avoids 700KB HTML stall on cold mobile launch)
        try {
            JsonObject clientObj = new JsonObject();
            clientObj.addProperty("clientName", "WEB");
            clientObj.addProperty("clientVersion", "2.20250101.01.00");
            clientObj.addProperty("hl", "en");
            clientObj.addProperty("gl", "IN");

            JsonObject contextObj = new JsonObject();
            contextObj.add("client", clientObj);

            JsonObject bodyObj = new JsonObject();
            bodyObj.add("context", contextObj);

            Request req = new Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
                    .post(RequestBody.create(bodyObj.toString(), JSON_MEDIA_TYPE))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
                    .header("Origin", "https://www.youtube.com")
                    .header("Referer", "https://www.youtube.com/")
                    .build();

            try (Response resp = fastClient.newCall(req).execute()) {
                if (resp.isSuccessful() && resp.body() != null) {
                    JsonObject resJson = JsonParser.parseString(resp.body().string()).getAsJsonObject();
                    if (resJson.has("responseContext")) {
                        JsonObject ctx = resJson.getAsJsonObject("responseContext");
                        if (ctx.has("visitorData")) {
                            cachedVisitorData = ctx.get("visitorData").getAsString();
                            Log.i(TAG, "Acquired visitorData fast length=" + cachedVisitorData.length());
                            return cachedVisitorData;
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Fast visitor_id probe failed: " + e.getMessage());
        }

        // 2. Secondary: official homepage ytcfg scrape for VISITOR_DATA & STS
        try {
            Request req = new Request.Builder()
                    .url("https://www.youtube.com/")
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .build();

            try (Response resp = fastClient.newCall(req).execute()) {
                if (resp.isSuccessful() && resp.body() != null) {
                    String html = resp.body().string();
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("ytcfg\\.set\\((\\{.+?\\})\\);").matcher(html);
                    if (m.find()) {
                        JsonObject ytcfg = JsonParser.parseString(m.group(1)).getAsJsonObject();
                        if (ytcfg.has("VISITOR_DATA")) {
                            cachedVisitorData = ytcfg.get("VISITOR_DATA").getAsString();
                            Log.i(TAG, "Acquired official VISITOR_DATA length=" + cachedVisitorData.length());
                        }
                        if (ytcfg.has("STS")) {
                            cachedSts = ytcfg.get("STS").getAsInt();
                            Log.i(TAG, "Acquired official STS=" + cachedSts);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not acquire VISITOR_DATA from homepage: " + e.getMessage());
        }
        return cachedVisitorData;
    }

    public void invalidateCachedStream(String videoId) {
        if (videoId != null) {
            streamCache.remove(videoId);
        }
    }

    public OkHttpClient getDownloadHttpClient() {
        return httpClient.newBuilder()
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
    }

    public String getStreamUrlSync(String videoId) {
        return getStreamUrlSync(videoId, true);
    }

    /**
     * Resolves an AAC (.m4a) stream URL first for universal device & MediaPlayer compatibility.
     */
    public String getDownloadAudioUrlSync(String videoId) {
        return getStreamUrlSync(videoId, false);
    }

    public void prefetchAudioStream(String videoId) {
        if (videoId == null || videoId.isEmpty()) return;
        CachedStream cached = streamCache.get(videoId);
        if (cached != null && cached.isValid() && cached.fastStreamUrl != null) return;
        apiExecutor.execute(() -> {
            Object lock = streamLocks.computeIfAbsent(videoId, k -> new Object());
            synchronized (lock) {
                CachedStream recheck = streamCache.get(videoId);
                if (recheck == null || !recheck.isValid()) {
                    getStreamUrlSync(videoId, true);
                }
            }
        });
    }

    public String getCachedAudioStreamIfValid(String videoId) {
        if (videoId == null || videoId.isEmpty()) return null;
        CachedStream cached = streamCache.get(videoId);
        if (cached != null && cached.isValid()) {
            return cached.fastStreamUrl != null ? cached.fastStreamUrl : cached.fallbackStreamUrl;
        }
        return null;
    }

    public VideoStreamOption pickPreferredVideoOptionSync(String videoId, String preferredLabel) {
        if (videoId == null || videoId.isEmpty()) return null;
        List<VideoStreamOption> list = videoStreamCache.get(videoId);
        Long ts = videoStreamCacheTs.get(videoId);
        if (list == null || list.isEmpty() || ts == null || (System.currentTimeMillis() - ts) >= (4 * 3600 * 1000L)) {
            Object lock = streamLocks.computeIfAbsent(videoId, k -> new Object());
            synchronized (lock) {
                getStreamUrlSync(videoId, true);
                list = videoStreamCache.get(videoId);
            }
        }
        return selectPreferredVideoOption(list, preferredLabel);
    }

    /**
     * Picks the user's explicit video quality when set, or prefers fast single-stream muxed MP4
     * (360p/480p with embedded audio) for Auto mode so video playback starts immediately without
     * waiting for two separate adaptive streams to sync.
     */
    public static VideoStreamOption selectPreferredVideoOption(List<VideoStreamOption> list, String preferredLabel) {
        if (list == null || list.isEmpty()) return null;
        if (preferredLabel != null && !"Auto".equalsIgnoreCase(preferredLabel)) {
            for (VideoStreamOption o : list) {
                if (preferredLabel.equalsIgnoreCase(o.qualityLabel)) return o;
            }
        }
        for (VideoStreamOption o : list) {
            if (o.hasAudio && o.height >= 360) return o;
        }
        for (VideoStreamOption o : list) {
            if (o.height == 360 || o.height == 480) return o;
        }
        return list.get(list.size() - 1);
    }

    public void fetchLyrics(String rawTitle, String rawArtist, Callback<LyricsResult> callback) {
        apiExecutor.execute(() -> {
            try {
                String cleanTitle = MusicRecommendationEngine.normalizeTitleKey(rawTitle);
                if (cleanTitle.isEmpty()) cleanTitle = rawTitle != null ? rawTitle : "";
                String cleanArtist = MusicRecommendationEngine.normalizeArtistKey(rawArtist);
                String q = URLEncoder.encode((cleanTitle + " " + cleanArtist).trim(), "UTF-8");
                Request req = new Request.Builder()
                        .url("https://lrclib.net/api/search?q=" + q)
                        .header("User-Agent", "YMusicV4-Android/1.0")
                        .build();
                try (Response resp = httpClient.newCall(req).execute()) {
                    if (resp.isSuccessful() && resp.body() != null) {
                        JsonArray arr = JsonParser.parseString(resp.body().string()).getAsJsonArray();
                        for (JsonElement el : arr) {
                            if (!el.isJsonObject()) continue;
                            JsonObject obj = el.getAsJsonObject();
                            String plain = obj.has("plainLyrics") && !obj.get("plainLyrics").isJsonNull()
                                    ? obj.get("plainLyrics").getAsString() : "";
                            String synced = obj.has("syncedLyrics") && !obj.get("syncedLyrics").isJsonNull()
                                    ? obj.get("syncedLyrics").getAsString() : "";
                            if (!plain.isEmpty() || !synced.isEmpty()) {
                                String tName = obj.has("trackName") ? obj.get("trackName").getAsString() : rawTitle;
                                String aName = obj.has("artistName") ? obj.get("artistName").getAsString() : rawArtist;
                                LyricsResult res = new LyricsResult(tName, aName, plain, synced);
                                mainHandler.post(() -> callback.onSuccess(res));
                                return;
                            }
                        }
                    }
                }
                mainHandler.post(() -> callback.onError(new IOException("No lyrics found for this song")));
            } catch (Exception e) {
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    public String getFallbackStreamUrlSync(String videoId) {
        if (videoId == null || videoId.isEmpty()) return null;
        CachedStream cached = streamCache.get(videoId);
        if (cached != null && cached.isValid() && cached.fallbackStreamUrl != null) {
            if (cached.fastStreamUrl != null && !cached.fallbackStreamUrl.equals(cached.fastStreamUrl)) {
                return cached.fallbackStreamUrl;
            }
        }
        invalidateCachedStream(videoId);
        // Try ANDROID_VR directly as alternate fallback if VISIONOS was primary
        try {
            String[] vr = fetchPlayerFromAndroidVr(videoId, cachedVisitorData);
            if (vr[0] != null || vr[1] != null) {
                return vr[1] != null ? vr[1] : vr[0];
            }
        } catch (Exception ignored) {}
        return getStreamUrlSync(videoId, false);
    }

    private String[] fetchPlayerFromVisionOs(String videoId, String visitorData) {
        try {
            JsonObject playbackContext = new JsonObject();
            JsonObject contentPlaybackContext = new JsonObject();
            contentPlaybackContext.addProperty("html5Preference", "HTML5_PREF_WANTS");
            contentPlaybackContext.addProperty("signatureTimestamp", cachedSts > 0 ? cachedSts : 20802);
            playbackContext.add("contentPlaybackContext", contentPlaybackContext);

            JsonObject clientObj = new JsonObject();
            clientObj.addProperty("clientName", "VISIONOS");
            clientObj.addProperty("clientVersion", "1.02");
            clientObj.addProperty("deviceMake", "Apple");
            clientObj.addProperty("deviceModel", "RealityDevice17,1");
            clientObj.addProperty("userAgent", UA_VISIONOS);
            clientObj.addProperty("osName", "visionOS");
            clientObj.addProperty("osVersion", "26.5.23O471");
            clientObj.addProperty("hl", "en");
            clientObj.addProperty("gl", "IN");
            if (visitorData != null && !visitorData.isEmpty()) {
                clientObj.addProperty("visitorData", visitorData);
            }
            JsonObject contextObj = new JsonObject();
            contextObj.add("client", clientObj);

            JsonObject playerBody = new JsonObject();
            playerBody.add("context", contextObj);
            playerBody.addProperty("videoId", videoId);
            playerBody.add("playbackContext", playbackContext);
            playerBody.addProperty("contentCheckOk", true);
            playerBody.addProperty("racyCheckOk", true);

            Request.Builder playerReqBuilder = new Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .post(RequestBody.create(playerBody.toString(), JSON_MEDIA_TYPE))
                    .header("User-Agent", UA_VISIONOS)
                    .header("X-YouTube-Client-Name", "101")
                    .header("X-YouTube-Client-Version", "1.02")
                    .header("Origin", "https://www.youtube.com");
            if (visitorData != null && !visitorData.isEmpty()) {
                playerReqBuilder.header("X-Goog-Visitor-Id", visitorData);
            }

            try (Response playerResp = httpClient.newCall(playerReqBuilder.build()).execute()) {
                if (playerResp.isSuccessful() && playerResp.body() != null) {
                    String visionJson = playerResp.body().string();
                    String[] streams = parseAudioStreams(visionJson);
                    parseAndCacheVideoStreams(videoId, visionJson, UA_VISIONOS);
                    if (streams[0] == null && streams[1] == null) {
                        logPlayabilityFailure("VISIONOS", videoId, visionJson);
                    }
                    return streams;
                } else {
                    Log.w(TAG, "VISIONOS Player failed code=" + playerResp.code());
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "VISIONOS error: " + e.getMessage());
        }
        return new String[]{null, null};
    }

    private String[] fetchPlayerFromIos(String videoId, String visitorData) {
        try {
            JsonObject clientObj = new JsonObject();
            clientObj.addProperty("clientName", "IOS");
            clientObj.addProperty("clientVersion", "20.10.4");
            clientObj.addProperty("deviceMake", "Apple");
            clientObj.addProperty("deviceModel", "iPhone16,2");
            clientObj.addProperty("osName", "iPhone");
            clientObj.addProperty("osVersion", "18.3.2.22D82");
            clientObj.addProperty("hl", "en");
            clientObj.addProperty("gl", "IN");
            if (visitorData != null && !visitorData.isEmpty()) {
                clientObj.addProperty("visitorData", visitorData);
            }
            JsonObject contextObj = new JsonObject();
            contextObj.add("client", clientObj);

            JsonObject body = new JsonObject();
            body.add("context", contextObj);
            body.addProperty("videoId", videoId);
            body.addProperty("contentCheckOk", true);
            body.addProperty("racyCheckOk", true);

            Request.Builder reqBuilder = new Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .post(RequestBody.create(body.toString(), JSON_MEDIA_TYPE))
                    .header("User-Agent", UA_IOS)
                    .header("X-YouTube-Client-Name", "5")
                    .header("X-YouTube-Client-Version", "20.10.4");
            if (visitorData != null && !visitorData.isEmpty()) {
                reqBuilder.header("X-Goog-Visitor-Id", visitorData);
            }
            try (Response resp = httpClient.newCall(reqBuilder.build()).execute()) {
                if (resp.isSuccessful() && resp.body() != null) {
                    String json = resp.body().string();
                    String[] streams = parseAudioStreams(json);
                    parseAndCacheVideoStreams(videoId, json, UA_IOS);
                    if (streams[0] == null && streams[1] == null) {
                        logPlayabilityFailure("IOS", videoId, json);
                    }
                    return streams;
                } else {
                    Log.w(TAG, "IOS Player failed code=" + resp.code());
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "IOS error: " + e.getMessage());
        }
        return new String[]{null, null};
    }

    private void logPlayabilityFailure(String clientTag, String videoId, String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (root.has("playabilityStatus")) {
                JsonObject ps = root.getAsJsonObject("playabilityStatus");
                String status = ps.has("status") ? ps.get("status").getAsString() : "UNKNOWN";
                String reason = ps.has("reason") ? ps.get("reason").getAsString() : "";
                Log.w(TAG, clientTag + " no streams for " + videoId + ": status=" + status + " reason=" + reason);
            }
        } catch (Exception ignored) {}
    }

    private String[] fetchPlayerFromAndroidVr(String videoId, String visitorData) {
        try {
            JsonObject playbackContext = new JsonObject();
            JsonObject contentPlaybackContext = new JsonObject();
            contentPlaybackContext.addProperty("html5Preference", "HTML5_PREF_WANTS");
            contentPlaybackContext.addProperty("signatureTimestamp", cachedSts > 0 ? cachedSts : 20802);
            playbackContext.add("contentPlaybackContext", contentPlaybackContext);

            JsonObject vrClient = new JsonObject();
            vrClient.addProperty("clientName", "ANDROID_VR");
            vrClient.addProperty("clientVersion", "1.71.26");
            vrClient.addProperty("androidSdkVersion", 32);
            vrClient.addProperty("deviceMake", "Oculus");
            vrClient.addProperty("deviceModel", "Quest 3");
            vrClient.addProperty("osName", "Android");
            vrClient.addProperty("osVersion", "12L");
            vrClient.addProperty("hl", "en");
            vrClient.addProperty("gl", "IN");
            if (visitorData != null && !visitorData.isEmpty()) {
                vrClient.addProperty("visitorData", visitorData);
            }
            JsonObject vrContext = new JsonObject();
            vrContext.add("client", vrClient);
            JsonObject vrBody = new JsonObject();
            vrBody.add("context", vrContext);
            vrBody.addProperty("videoId", videoId);
            vrBody.add("playbackContext", playbackContext);
            vrBody.addProperty("contentCheckOk", true);
            vrBody.addProperty("racyCheckOk", true);

            Request.Builder vrReqBuilder = new Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .post(RequestBody.create(vrBody.toString(), JSON_MEDIA_TYPE))
                    .header("User-Agent", UA_ANDROID_VR)
                    .header("X-YouTube-Client-Name", "28")
                    .header("X-YouTube-Client-Version", "1.71.26");
            if (visitorData != null && !visitorData.isEmpty()) {
                vrReqBuilder.header("X-Goog-Visitor-Id", visitorData);
            }
            try (Response vrResp = httpClient.newCall(vrReqBuilder.build()).execute()) {
                if (vrResp.isSuccessful() && vrResp.body() != null) {
                    String resStr = vrResp.body().string();
                    try {
                        JsonObject root = JsonParser.parseString(resStr).getAsJsonObject();
                        if (root.has("responseContext")) {
                            JsonObject ctx = root.getAsJsonObject("responseContext");
                            if (ctx.has("visitorData")) {
                                cachedVisitorData = ctx.get("visitorData").getAsString();
                            }
                        }
                    } catch (Exception ignored) {}
                    String[] vrStreams = parseAudioStreams(resStr);
                    parseAndCacheVideoStreams(videoId, resStr, UA_ANDROID_VR);
                    return vrStreams;
                } else {
                    Log.w(TAG, "ANDROID_VR player failed code=" + vrResp.code());
                }
            }
        } catch (Exception vre) {
            Log.w(TAG, "ANDROID_VR error: " + vre.getMessage());
        }
        return new String[]{null, null};
    }

    public String getStreamUrlSync(String videoId, boolean preferFastLowBandwidth) {
        if (videoId == null || videoId.isEmpty()) return null;
        CachedStream cached = streamCache.get(videoId);
        if (cached != null && cached.isValid()) {
            if (preferFastLowBandwidth && cached.fastStreamUrl != null) {
                return cached.fastStreamUrl;
            }
            if (!preferFastLowBandwidth && cached.fallbackStreamUrl != null) {
                return cached.fallbackStreamUrl;
            }
            if (cached.fastStreamUrl != null) return cached.fastStreamUrl;
            if (cached.fallbackStreamUrl != null) return cached.fallbackStreamUrl;
        }

        try {
            String visitorData = cachedVisitorData;
            if (visitorData == null || visitorData.isEmpty()) {
                visitorData = ensureVisitorData();
            }

            // 1. Primary: VISIONOS client (returns HTTP 200/206 reliably without bot/403 blocks + full video/audio formats)
            String[] streams = fetchPlayerFromVisionOs(videoId, visitorData);
            String fastStream = streams[0];
            String fallbackStream = streams[1];
            String resolvedUa = UA_VISIONOS;

            // 2. Fallback: ANDROID_VR 1.71.26 if VISIONOS returned null
            if (fastStream == null && fallbackStream == null) {
                resolvedUa = UA_ANDROID_VR;
                streams = fetchPlayerFromAndroidVr(videoId, visitorData);
                fastStream = streams[0];
                fallbackStream = streams[1];
            }

            // 3. Fallback: IOS client if both VISIONOS and ANDROID_VR returned null
            if (fastStream == null && fallbackStream == null) {
                resolvedUa = UA_IOS;
                streams = fetchPlayerFromIos(videoId, visitorData);
                fastStream = streams[0];
                fallbackStream = streams[1];
            }

            if (fastStream != null || fallbackStream != null) {
                String primary = fastStream != null ? fastStream : fallbackStream;
                String secondary = fallbackStream != null ? fallbackStream : fastStream;
                Log.i(TAG, "Audio stream resolved via " + resolvedUa
                        + " for " + videoId + " (fast=" + (fastStream != null) + ", fallback=" + (fallbackStream != null) + ")");
                if (fastStream != null) streamUserAgents.put(fastStream, resolvedUa);
                if (fallbackStream != null) streamUserAgents.put(fallbackStream, resolvedUa);
                streamCache.put(videoId, new CachedStream(primary, secondary, resolvedUa, resolvedUa));
                return preferFastLowBandwidth ? primary : secondary;
            } else {
                Log.w(TAG, "VISIONOS, ANDROID_VR, and IOS returned null streams for " + videoId);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error resolving audio stream for " + videoId, e);
        }
        return null;
    }

    public void extractVideoQualities(String videoId, Callback<List<VideoStreamOption>> callback) {
        if (videoId == null || videoId.isEmpty()) {
            mainHandler.post(() -> callback.onError(new IllegalArgumentException("Video ID is empty")));
            return;
        }
        List<VideoStreamOption> cached = videoStreamCache.get(videoId);
        Long ts = videoStreamCacheTs.get(videoId);
        if (cached != null && !cached.isEmpty() && ts != null && (System.currentTimeMillis() - ts) < (4 * 3600 * 1000L)) {
            mainHandler.post(() -> callback.onSuccess(new ArrayList<>(cached)));
            return;
        }
        apiExecutor.execute(() -> {
            Object lock = streamLocks.computeIfAbsent(videoId, k -> new Object());
            synchronized (lock) {
                getStreamUrlSync(videoId, true);
                List<VideoStreamOption> list = videoStreamCache.get(videoId);
                if (list != null && !list.isEmpty()) {
                    mainHandler.post(() -> callback.onSuccess(new ArrayList<>(list)));
                } else {
                    mainHandler.post(() -> callback.onError(new IOException("No playable video qualities found")));
                }
            }
        });
    }

    private void parseAndCacheVideoStreams(String videoId, String jsonStr, String userAgent) {
        try {
            JsonObject root = JsonParser.parseString(jsonStr).getAsJsonObject();
            JsonObject streamingData = root.getAsJsonObject("streamingData");
            if (streamingData == null) return;

            java.util.LinkedHashMap<Integer, VideoStreamOption> byHeight = new java.util.LinkedHashMap<>();

            JsonArray combined = streamingData.getAsJsonArray("formats");
            if (combined != null) {
                for (JsonElement el : combined) {
                    if (!el.isJsonObject()) continue;
                    JsonObject f = el.getAsJsonObject();
                    if (!f.has("url")) continue;
                    String mime = f.has("mimeType") ? f.get("mimeType").getAsString() : "";
                    if (!mime.contains("video/mp4")) continue;
                    String u = f.get("url").getAsString();
                    int itag = f.has("itag") ? f.get("itag").getAsInt() : 0;
                    int height = f.has("height") ? f.get("height").getAsInt() : (itag == 22 ? 720 : 360);
                    String label = f.has("qualityLabel") ? f.get("qualityLabel").getAsString() : (height + "p");
                    long cl = f.has("contentLength") ? parseLongSafe(f.get("contentLength").getAsString()) : 0L;
                    streamUserAgents.put(u, userAgent);
                    byHeight.put(height, new VideoStreamOption(label, height, u, itag, true, mime, cl, userAgent));
                }
            }

            JsonArray adaptive = streamingData.getAsJsonArray("adaptiveFormats");
            if (adaptive != null) {
                for (JsonElement el : adaptive) {
                    if (!el.isJsonObject()) continue;
                    JsonObject f = el.getAsJsonObject();
                    if (!f.has("url")) continue;
                    String mime = f.has("mimeType") ? f.get("mimeType").getAsString() : "";
                    if (!mime.startsWith("video/mp4")) continue;
                    int height = f.has("height") ? f.get("height").getAsInt() : 0;
                    if (height <= 0) continue;
                    if (byHeight.containsKey(height)) continue;
                    String u = f.get("url").getAsString();
                    int itag = f.has("itag") ? f.get("itag").getAsInt() : 0;
                    String label = f.has("qualityLabel") ? f.get("qualityLabel").getAsString() : (height + "p");
                    long cl = f.has("contentLength") ? parseLongSafe(f.get("contentLength").getAsString()) : 0L;
                    streamUserAgents.put(u, userAgent);
                    byHeight.put(height, new VideoStreamOption(label, height, u, itag, false, mime, cl, userAgent));
                }
            }

            if (!byHeight.isEmpty()) {
                List<VideoStreamOption> sorted = new ArrayList<>(byHeight.values());
                java.util.Collections.sort(sorted, (a, b) -> Integer.compare(b.height, a.height));
                videoStreamCache.put(videoId, sorted);
                videoStreamCacheTs.put(videoId, System.currentTimeMillis());
            }
        } catch (Exception e) {
            Log.w(TAG, "Error parsing video qualities: " + e.getMessage());
        }
    }

    private static long parseLongSafe(String s) {
        try { return Long.parseLong(s); } catch (Exception e) { return 0L; }
    }

    private String[] parseAudioStreams(String jsonStr) {
        String fastUrl = null;
        String fallbackUrl = null;
        try {
            JsonObject root = JsonParser.parseString(jsonStr).getAsJsonObject();
            JsonObject streamingData = root.getAsJsonObject("streamingData");
            if (streamingData == null) {
                return new String[]{null, null};
            }

            JsonArray formats = streamingData.getAsJsonArray("adaptiveFormats");
            if (formats != null) {
                String opus70 = null;
                String opus50 = null;
                String aac48 = null;
                String aac128 = null;
                String opus160 = null;
                String genericAudio = null;

                for (JsonElement el : formats) {
                    if (!el.isJsonObject()) continue;
                    JsonObject f = el.getAsJsonObject();
                    if (!f.has("url")) continue;
                    String u = f.get("url").getAsString();
                    int itag = f.has("itag") ? f.get("itag").getAsInt() : 0;
                    String mime = f.has("mimeType") ? f.get("mimeType").getAsString() : "";

                    if (itag == 250) opus70 = u;
                    else if (itag == 249) opus50 = u;
                    else if (itag == 139) aac48 = u;
                    else if (itag == 140) aac128 = u;
                    else if (itag == 251) opus160 = u;
                    else if (mime.startsWith("audio/")) {
                        if (genericAudio == null) genericAudio = u;
                    }
                }

                // Prefer M4A AAC (140/139) for universal instant seeking & MergingMediaSource parity, then Opus
                if (aac128 != null) fastUrl = aac128;
                else if (opus70 != null) fastUrl = opus70;
                else if (aac48 != null) fastUrl = aac48;
                else if (opus50 != null) fastUrl = opus50;
                else if (opus160 != null) fastUrl = opus160;
                else fastUrl = genericAudio;

                if (aac128 != null) fallbackUrl = aac128;
                else if (opus160 != null) fallbackUrl = opus160;
                else if (opus70 != null) fallbackUrl = opus70;
                else if (aac48 != null) fallbackUrl = aac48;
                else fallbackUrl = fastUrl;
            }

            // Fallback: combined formats
            if (fastUrl == null) {
                JsonArray combinedFormats = streamingData.getAsJsonArray("formats");
                if (combinedFormats != null) {
                    for (JsonElement el : combinedFormats) {
                        if (!el.isJsonObject()) continue;
                        JsonObject f = el.getAsJsonObject();
                        if (f.has("url")) {
                            fastUrl = f.get("url").getAsString();
                            fallbackUrl = fastUrl;
                            break;
                        }
                    }
                }
            }

            // Fallback: HLS master manifest
            if (fastUrl == null && streamingData.has("hlsManifestUrl")) {
                fastUrl = streamingData.get("hlsManifestUrl").getAsString();
                fallbackUrl = fastUrl;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error parsing audio stream URLs", e);
        }
        return new String[]{fastUrl, fallbackUrl};
    }

    private List<String> parseSuggestions(String body) {
        List<String> list = new ArrayList<>();
        if (body == null || body.trim().isEmpty()) return list;
        try {
            String jsonStr;
            int start = body.indexOf('(');
            int end = body.lastIndexOf(')');
            if (start != -1 && end != -1 && end > start) {
                jsonStr = body.substring(start + 1, end).trim();
            } else {
                jsonStr = body.trim();
            }
            JsonArray rootArr = JsonParser.parseString(jsonStr).getAsJsonArray();
            if (rootArr.size() > 1 && rootArr.get(1).isJsonArray()) {
                JsonArray suggArr = rootArr.get(1).getAsJsonArray();
                for (JsonElement el : suggArr) {
                    if (el.isJsonArray()) {
                        JsonArray item = el.getAsJsonArray();
                        if (item.size() > 0) {
                            list.add(item.get(0).getAsString());
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error parsing suggestions", e);
        }
        return list;
    }
}
