package com.zez.app.music.util;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zez.app.music.model.MusicTrack;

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
        final long timestamp;
        CachedStream(String fastStreamUrl, String fallbackStreamUrl) {
            this.fastStreamUrl = fastStreamUrl;
            this.fallbackStreamUrl = fallbackStreamUrl;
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

    public static final String UA_ANDROID_VR = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; Quest 3 Build/SQ3A.220605.009.A1)";
    public static final String UA_VISIONOS = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15";

    public String getStreamUserAgent(String streamUrl) {
        if (streamUrl != null) {
            String ua = streamUserAgents.get(streamUrl);
            if (ua != null) return ua;
        }
        return UA_ANDROID_VR;
    }

    public boolean isVisionOsStream(String streamUrl) {
        return UA_VISIONOS.equals(getStreamUserAgent(streamUrl));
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
                .addInterceptor(com.zez.app.util.BackendFailoverManager.createFailoverInterceptor(null))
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
                                List<InetAddress> doh = com.zez.app.util.BackendFailoverManager.getResilientDns().lookup(hostname);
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

    public void getRelatedRadioTracks(String videoId, Callback<List<MusicTrack>> callback) {
        if (videoId == null || videoId.isEmpty()) {
            mainHandler.post(() -> callback.onError(new IllegalArgumentException("Video ID is empty")));
            return;
        }
        List<MusicTrack> cached = relatedCache.get(videoId);
        if (cached != null && !cached.isEmpty()) {
            mainHandler.post(() -> callback.onSuccess(new ArrayList<>(cached)));
            return;
        }
        apiExecutor.execute(() -> {
            try {
                JsonObject clientObj = new JsonObject();
                clientObj.addProperty("clientName", "WEB");
                clientObj.addProperty("clientVersion", "2.20240101.01.00");
                clientObj.addProperty("hl", "en");
                clientObj.addProperty("gl", "IN");

                JsonObject contextObj = new JsonObject();
                contextObj.add("client", clientObj);

                JsonObject bodyObj = new JsonObject();
                bodyObj.add("context", contextObj);
                bodyObj.addProperty("videoId", videoId);
                bodyObj.addProperty("playlistId", "RD" + videoId);

                Request req = new Request.Builder()
                        .url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
                        .post(RequestBody.create(bodyObj.toString(), JSON_MEDIA_TYPE))
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                        .header("Accept-Language", "en-US,en;q=0.9")
                        .build();

                try (Response resp = httpClient.newCall(req).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        throw new IOException("HTTP " + resp.code());
                    }
                    String jsonStr = resp.body().string();
                    List<MusicTrack> tracks = parseRelatedNextTracks(jsonStr, videoId);
                    if (!tracks.isEmpty()) {
                        relatedCache.put(videoId, tracks);
                    }
                    mainHandler.post(() -> callback.onSuccess(new ArrayList<>(tracks)));
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed fetching YouTube Radio /next for " + videoId + ": " + e.getMessage());
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    private List<MusicTrack> parseRelatedNextTracks(String jsonStr, String seedVideoId) {
        List<MusicTrack> tracks = new ArrayList<>();
        java.util.HashSet<String> seenIds = new java.util.HashSet<>();
        if (seedVideoId != null) seenIds.add(seedVideoId);
        try {
            JsonObject root = JsonParser.parseString(jsonStr).getAsJsonObject();
            JsonObject contents = root.getAsJsonObject("contents");
            if (contents == null) return tracks;
            JsonObject twoCol = contents.getAsJsonObject("twoColumnWatchNextResults");
            if (twoCol == null) return tracks;

            // 1. Primary: YouTube Mix / Radio playlist (RD<videoId>)
            JsonObject playlistWrap = twoCol.getAsJsonObject("playlist");
            if (playlistWrap != null && playlistWrap.has("playlist")) {
                JsonObject playlist = playlistWrap.getAsJsonObject("playlist");
                JsonArray items = playlist.getAsJsonArray("contents");
                if (items != null) {
                    for (JsonElement el : items) {
                        if (!el.isJsonObject()) continue;
                        JsonObject obj = el.getAsJsonObject();
                        if (!obj.has("playlistPanelVideoRenderer")) continue;
                        JsonObject r = obj.getAsJsonObject("playlistPanelVideoRenderer");
                        String vid = r.has("videoId") ? r.get("videoId").getAsString() : null;
                        if (vid == null || vid.isEmpty() || seenIds.contains(vid)) continue;
                        seenIds.add(vid);

                        String title = extractText(r.get("title"));
                        String artist = extractText(r.get("longBylineText"));
                        if (artist.isEmpty()) artist = extractText(r.get("shortBylineText"));
                        if (artist.isEmpty()) artist = "YouTube Music";
                        String duration = extractText(r.get("lengthText"));
                        String thumb = "https://i.ytimg.com/vi/" + vid + "/hqdefault.jpg";
                        if (r.has("thumbnail")) {
                            JsonObject thObj = r.getAsJsonObject("thumbnail");
                            if (thObj.has("thumbnails")) {
                                JsonArray thArr = thObj.getAsJsonArray("thumbnails");
                                if (thArr.size() > 0) {
                                    thumb = thArr.get(thArr.size() - 1).getAsJsonObject().get("url").getAsString();
                                }
                            }
                        }
                        if (!title.isEmpty()) {
                            tracks.add(new MusicTrack(vid, title, artist, duration, thumb, ""));
                        }
                    }
                }
            }

            // 2. Fallback: secondaryResults Up Next recommendations
            if (tracks.isEmpty() && twoCol.has("secondaryResults")) {
                JsonObject secWrap = twoCol.getAsJsonObject("secondaryResults");
                if (secWrap.has("secondaryResults")) {
                    JsonObject sec = secWrap.getAsJsonObject("secondaryResults");
                    JsonArray results = sec.getAsJsonArray("results");
                    if (results != null) {
                        for (JsonElement el : results) {
                            if (!el.isJsonObject()) continue;
                            JsonObject obj = el.getAsJsonObject();
                            if (!obj.has("compactVideoRenderer")) continue;
                            JsonObject r = obj.getAsJsonObject("compactVideoRenderer");
                            String vid = r.has("videoId") ? r.get("videoId").getAsString() : null;
                            if (vid == null || vid.isEmpty() || seenIds.contains(vid)) continue;
                            seenIds.add(vid);

                            String title = extractText(r.get("title"));
                            String artist = extractText(r.get("longBylineText"));
                            if (artist.isEmpty()) artist = extractText(r.get("shortBylineText"));
                            if (artist.isEmpty()) artist = "YouTube Music";
                            String duration = extractText(r.get("lengthText"));
                            String thumb = "https://i.ytimg.com/vi/" + vid + "/hqdefault.jpg";
                            if (!title.isEmpty()) {
                                tracks.add(new MusicTrack(vid, title, artist, duration, thumb, ""));
                            }
                        }
                    }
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
        apiExecutor.execute(() -> {
            try {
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
                        SearchResult sr = f.get(18, TimeUnit.SECONDS);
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
            for (JsonObject v : videoNodes) {
                MusicTrack track = parseSingleVideoRenderer(v);
                if (track != null) {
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
        if (el == null) return;
        if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("videoRenderer") && obj.get("videoRenderer").isJsonObject()) {
                list.add(obj.getAsJsonObject("videoRenderer"));
            }
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                if (!"videoRenderer".equals(entry.getKey())) {
                    findVideoNodes(entry.getValue(), list);
                }
            }
        } else if (el.isJsonArray()) {
            for (JsonElement item : el.getAsJsonArray()) {
                findVideoNodes(item, list);
            }
        }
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

            return new MusicTrack(videoId, title, artist, duration, thumbUrl, views);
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
        // 1. Fetch official VISITOR_DATA & STS from YouTube homepage (same reliable method as yt-dlp)
        try {
            Request req = new Request.Builder()
                    .url("https://www.youtube.com/")
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .build();

            try (Response resp = httpClient.newCall(req).execute()) {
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
                        if (cachedVisitorData != null && !cachedVisitorData.isEmpty()) {
                            return cachedVisitorData;
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not acquire VISITOR_DATA from homepage: " + e.getMessage());
        }

        // 2. Fallback: visitor_id endpoint
        try {
            JsonObject clientObj = new JsonObject();
            clientObj.addProperty("clientName", "WEB");
            clientObj.addProperty("clientVersion", "2.20240101.01.00");
            clientObj.addProperty("hl", "en");
            clientObj.addProperty("gl", "US");

            JsonObject contextObj = new JsonObject();
            contextObj.add("client", clientObj);

            JsonObject bodyObj = new JsonObject();
            bodyObj.add("context", contextObj);

            Request req = new Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
                    .post(RequestBody.create(bodyObj.toString(), JSON_MEDIA_TYPE))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                    .header("Origin", "https://www.youtube.com")
                    .header("Referer", "https://www.youtube.com/")
                    .build();

            try (Response resp = httpClient.newCall(req).execute()) {
                if (resp.isSuccessful() && resp.body() != null) {
                    JsonObject resJson = JsonParser.parseString(resp.body().string()).getAsJsonObject();
                    if (resJson.has("responseContext")) {
                        JsonObject ctx = resJson.getAsJsonObject("responseContext");
                        if (ctx.has("visitorData")) {
                            cachedVisitorData = ctx.get("visitorData").getAsString();
                            Log.i(TAG, "Acquired visitorData from visitor_id endpoint: " + cachedVisitorData);
                            return cachedVisitorData;
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not acquire visitorData from visitor_id endpoint: " + e.getMessage());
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

    public String getFallbackStreamUrlSync(String videoId) {
        if (videoId == null || videoId.isEmpty()) return null;
        CachedStream cached = streamCache.get(videoId);
        if (cached != null && cached.isValid() && cached.fallbackStreamUrl != null) {
            return cached.fallbackStreamUrl;
        }
        return getStreamUrlSync(videoId, false);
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
                apiExecutor.execute(this::ensureVisitorData);
            }

            JsonObject playbackContext = new JsonObject();
            JsonObject contentPlaybackContext = new JsonObject();
            contentPlaybackContext.addProperty("html5Preference", "HTML5_PREF_WANTS");
            contentPlaybackContext.addProperty("signatureTimestamp", cachedSts > 0 ? cachedSts : 20775);
            playbackContext.add("contentPlaybackContext", contentPlaybackContext);

            String fastStream = null;
            String fallbackStream = null;
            String resolvedUa = UA_ANDROID_VR;

            // 1. Primary: ANDROID_VR client (fast, no homepage scrape required, clean direct audio streams)
            try {
                JsonObject vrClient = new JsonObject();
                vrClient.addProperty("clientName", "ANDROID_VR");
                vrClient.addProperty("clientVersion", "1.60.19");
                vrClient.addProperty("androidSdkVersion", 32);
                vrClient.addProperty("deviceMake", "Oculus");
                vrClient.addProperty("deviceModel", "Quest 3");
                vrClient.addProperty("osName", "Android");
                vrClient.addProperty("osVersion", "12L");
                vrClient.addProperty("hl", "en");
                vrClient.addProperty("gl", "US");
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
                        .header("X-YouTube-Client-Version", "1.60.19");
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
                        fastStream = vrStreams[0];
                        fallbackStream = vrStreams[1];
                        parseAndCacheVideoStreams(videoId, resStr, UA_ANDROID_VR);
                    } else {
                        Log.w(TAG, "ANDROID_VR player failed code=" + vrResp.code());
                    }
                }
            } catch (Exception vre) {
                Log.w(TAG, "ANDROID_VR error: " + vre.getMessage());
            }

            // 2. Fallback: VISIONOS client if ANDROID_VR returned null
            if (fastStream == null && fallbackStream == null) {
                if (visitorData == null || visitorData.isEmpty()) {
                    visitorData = ensureVisitorData();
                }
                resolvedUa = UA_VISIONOS;
                JsonObject clientObj = new JsonObject();
                clientObj.addProperty("clientName", "VISIONOS");
                clientObj.addProperty("clientVersion", "1.02");
                clientObj.addProperty("deviceMake", "Apple");
                clientObj.addProperty("deviceModel", "RealityDevice17,1");
                clientObj.addProperty("userAgent", UA_VISIONOS);
                clientObj.addProperty("osName", "visionOS");
                clientObj.addProperty("osVersion", "26.5.23O471");
                clientObj.addProperty("hl", "en");
                clientObj.addProperty("timeZone", "UTC");
                clientObj.addProperty("utcOffsetMinutes", 0);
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
                        fastStream = streams[0];
                        fallbackStream = streams[1];
                        parseAndCacheVideoStreams(videoId, visionJson, UA_VISIONOS);
                    } else {
                        Log.e(TAG, "VISIONOS Player request failed with code: " + playerResp.code());
                    }
                }
            }

            if (fastStream != null || fallbackStream != null) {
                Log.i(TAG, "Audio stream resolved successfully for " + videoId + " (fast=" + (fastStream != null) + ", fallback=" + (fallbackStream != null) + ")");
                if (fastStream != null) streamUserAgents.put(fastStream, resolvedUa);
                if (fallbackStream != null) streamUserAgents.put(fallbackStream, resolvedUa);
                streamCache.put(videoId, new CachedStream(fastStream != null ? fastStream : fallbackStream, fallbackStream != null ? fallbackStream : fastStream));
                return preferFastLowBandwidth ? (fastStream != null ? fastStream : fallbackStream) : (fallbackStream != null ? fallbackStream : fastStream);
            } else {
                Log.w(TAG, "Both ANDROID_VR and VISIONOS returned null streams for " + videoId);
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

            // 1. Muxed formats (video + audio) first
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

            // 2. Adaptive video/mp4 formats (higher resolutions: 1080p, 720p, 480p, etc.)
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
                    if (byHeight.containsKey(height)) continue; // keep muxed if same height exists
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
                    else if (itag == 140) aac128 = u;
                    else if (itag == 251) opus160 = u;
                    else if (mime.startsWith("audio/")) {
                        if (genericAudio == null) genericAudio = u;
                    }
                }

                // Fast low-bandwidth stream: Opus 70kbps or 50kbps (tiny 4KB header, minimal buffering, starts instantly with 70% less data!)
                if (opus70 != null) fastUrl = opus70;
                else if (opus50 != null) fastUrl = opus50;
                else if (aac128 != null) fastUrl = aac128;
                else if (opus160 != null) fastUrl = opus160;
                else fastUrl = genericAudio;

                // High-quality / universal fallback stream: AAC 128kbps or Opus 160kbps
                if (aac128 != null) fallbackUrl = aac128;
                else if (opus160 != null) fallbackUrl = opus160;
                else if (opus70 != null) fallbackUrl = opus70;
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
