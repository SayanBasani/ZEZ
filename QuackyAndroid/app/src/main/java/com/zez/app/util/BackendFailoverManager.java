package com.zez.app.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * BackendFailoverManager
 * Automatically switches between available backend server URLs seamlessly
 * whenever any backend is down (timeout, network error, 5xx, Cloudflare/Render outage).
 * Also stores user-selected & custom-added endpoints for the Diagnostic Server Dropdown UI.
 */
public class BackendFailoverManager {
    private static final String TAG = "BackendFailoverManager";
    private static final String PREF_NAME = "backend_failover_prefs";
    private static final String KEY_ACTIVE_URL = "active_backend_url";
    private static final String KEY_CUSTOM_URLS = "custom_backend_urls";

    public static final String LOCAL_EMULATOR_URL = "http://10.0.2.2:3000";

    // The 4 primary production backends
    public static final List<String> BACKEND_URLS = Collections.unmodifiableList(Arrays.asList(
            "https://zez-backend.sayanbasani1.workers.dev",
            "https://zez-chat-backend0-1.onrender.com",
            "https://zez-chat-backend.onrender.com",
            "https://zez-chat-backend-87vv.onrender.com"
    ));

    private static volatile String activeBackendUrl = BACKEND_URLS.get(0);
    private static volatile boolean initialized = false;
    private static volatile OkHttpClient sharedClient;
    private static final long UNHEALTHY_COOLDOWN_MS = 90_000L;
    private static final long PROBE_INTERVAL_MS = 60_000L;
    private static volatile long lastProbeTimestampMs = 0L;
    private static final ConcurrentHashMap<String, Long> unhealthyUntilMs = new ConcurrentHashMap<>();

    public static class EndpointOption {
        public final String label;
        public final String url;
        public final boolean isCustom;

        public EndpointOption(String label, String url, boolean isCustom) {
            this.label = label;
            this.url = url;
            this.isCustom = isCustom;
        }

        @Override
        public String toString() {
            return label + " (" + url.replace("https://", "").replace("http://", "") + ")";
        }
    }

    public interface BackendChangeListener {
        void onBackendChanged(String newUrl);
    }

    private static final List<BackendChangeListener> listeners = new ArrayList<>();

    public static synchronized void addListener(BackendChangeListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public static synchronized void removeListener(BackendChangeListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    private static void notifyListeners(String newUrl) {
        List<BackendChangeListener> copy;
        synchronized (BackendFailoverManager.class) {
            copy = new ArrayList<>(listeners);
        }
        for (BackendChangeListener l : copy) {
            try {
                l.onBackendChanged(newUrl);
            } catch (Exception ignored) {}
        }
    }

    public static synchronized void init(Context context) {
        if (initialized || context == null) return;
        initialized = true;

        Context appCtx = context.getApplicationContext();
        String saved = getSavedActiveUrl(appCtx);

        // Migrate from legacy zez_prefs if not yet stored here
        if (saved == null || saved.trim().isEmpty()) {
            try {
                SharedPreferences legacy = appCtx.getSharedPreferences("zez_prefs", Context.MODE_PRIVATE);
                saved = legacy.getString("api_url", null);
            } catch (Exception ignored) {}
        }

        if (saved != null && !saved.trim().isEmpty()) {
            String clean = cleanUrl(saved);
            if ("https://zez-backend.onrender.com".equalsIgnoreCase(clean)) {
                clean = BACKEND_URLS.get(0);
            }
            if ((clean.contains("10.0.2.2") || clean.contains("localhost")) && !PreferencesHelper.isEmulator()) {
                clean = BACKEND_URLS.get(0);
            }
            activeBackendUrl = clean;
            if (!isBuiltInUrl(clean) && !LOCAL_EMULATOR_URL.equalsIgnoreCase(clean)) {
                saveCustomUrl(appCtx, clean);
            }
        } else {
            activeBackendUrl = BACKEND_URLS.get(0);
        }
        probeAndSelectHealthyBackendAsync(appCtx, null);
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    private static String getSavedActiveUrl(Context context) {
        if (context == null) return null;
        try {
            return getPrefs(context).getString(KEY_ACTIVE_URL, null);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void persistActiveUrl(Context context, String url) {
        if (context == null) return;
        try {
            SharedPreferences.Editor ed = getPrefs(context).edit();
            if (url != null) ed.putString(KEY_ACTIVE_URL, url);
            else ed.remove(KEY_ACTIVE_URL);
            ed.apply();

            // Keep legacy prefs synced for seamless upgrade/downgrade compatibility
            SharedPreferences legacy = context.getApplicationContext().getSharedPreferences("zez_prefs", Context.MODE_PRIVATE);
            if (url != null) legacy.edit().putString("api_url", url).apply();
            else legacy.edit().remove("api_url").apply();
        } catch (Exception ignored) {}
    }

    public static List<String> getCustomUrls(Context context) {
        List<String> list = new ArrayList<>();
        if (context == null) return list;
        try {
            String raw = getPrefs(context).getString(KEY_CUSTOM_URLS, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String u = cleanUrl(arr.optString(i, ""));
                if (!u.isEmpty() && !isBuiltInUrl(u) && !LOCAL_EMULATOR_URL.equalsIgnoreCase(u) && !list.contains(u)) {
                    list.add(u);
                }
            }
        } catch (Exception ignored) {}
        return list;
    }

    private static void saveCustomUrl(Context context, String url) {
        if (context == null) return;
        String clean = cleanUrl(url);
        if (clean.isEmpty() || isBuiltInUrl(clean) || LOCAL_EMULATOR_URL.equalsIgnoreCase(clean)) return;
        List<String> existing = getCustomUrls(context);
        if (!existing.contains(clean)) {
            existing.add(clean);
            JSONArray arr = new JSONArray();
            for (String u : existing) arr.put(u);
            getPrefs(context).edit().putString(KEY_CUSTOM_URLS, arr.toString()).apply();
        }
    }

    public static boolean isBuiltInUrl(String url) {
        String clean = cleanUrl(url);
        for (String b : BACKEND_URLS) {
            if (b.equalsIgnoreCase(clean)) return true;
        }
        return false;
    }

    public static List<EndpointOption> getEndpointOptions(Context context) {
        List<EndpointOption> opts = new ArrayList<>();
        opts.add(new EndpointOption("Cloudflare Edge", BACKEND_URLS.get(0), false));
        opts.add(new EndpointOption("Render Node 0-1", BACKEND_URLS.get(1), false));
        opts.add(new EndpointOption("Render Primary", BACKEND_URLS.get(2), false));
        opts.add(new EndpointOption("Render Backup 87vv", BACKEND_URLS.get(3), false));
        for (String custom : getCustomUrls(context)) {
            opts.add(new EndpointOption("Custom", custom, true));
        }
        opts.add(new EndpointOption("Local Dev Emulator", LOCAL_EMULATOR_URL, false));
        return opts;
    }

    public static boolean addCustomUrl(Context context, String url) {
        if (context == null || url == null) return false;
        String clean = cleanUrl(url);
        if (clean.isEmpty()) return false;
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            clean = "https://" + clean;
        }
        if (HttpUrl.parse(clean) == null) return false;
        saveCustomUrl(context, clean);
        return true;
    }

    public static void markBackendUnhealthy(String url) {
        String clean = cleanUrl(url);
        if (!clean.isEmpty()) {
            unhealthyUntilMs.put(clean.toLowerCase(), System.currentTimeMillis() + UNHEALTHY_COOLDOWN_MS);
        }
    }

    public static void markBackendHealthy(String url) {
        String clean = cleanUrl(url);
        if (!clean.isEmpty()) {
            unhealthyUntilMs.remove(clean.toLowerCase());
        }
    }

    public static boolean isBackendInCooldown(String url) {
        String clean = cleanUrl(url);
        if (clean.isEmpty()) return false;
        Long until = unhealthyUntilMs.get(clean.toLowerCase());
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            unhealthyUntilMs.remove(clean.toLowerCase());
            return false;
        }
        return true;
    }

    /**
     * Proactively probes candidate backends in the background and promotes the first healthy one
     * if the currently active backend is down, rate-limited, or returning errors.
     */
    public static void probeAndSelectHealthyBackendAsync(Context context, final Runnable onComplete) {
        if (context == null) return;
        long now = System.currentTimeMillis();
        if (onComplete == null && (now - lastProbeTimestampMs) < PROBE_INTERVAL_MS) {
            return;
        }
        lastProbeTimestampMs = now;
        final Context appCtx = context.getApplicationContext();
        new Thread(() -> {
            OkHttpClient probeClient = new OkHttpClient.Builder()
                    .dns(getResilientDns())
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build();
            List<String> candidates = getCandidateUrls(appCtx);
            for (String candidate : candidates) {
                String clean = cleanUrl(candidate);
                if (clean.isEmpty()) continue;
                try {
                    Request req = new Request.Builder().url(clean + "/health").get().build();
                    try (Response resp = probeClient.newCall(req).execute()) {
                        if (resp.isSuccessful()) {
                            markBackendHealthy(clean);
                            promoteHealthyBackend(appCtx, clean);
                            break;
                        } else {
                            markBackendUnhealthy(clean);
                        }
                    }
                } catch (Exception e) {
                    markBackendUnhealthy(clean);
                }
            }
            if (onComplete != null) {
                try {
                    onComplete.run();
                } catch (Exception ignored) {}
            }
        }, "BackendHealthProbe").start();
    }

    public static List<String> getCandidateUrls(Context context) {
        if (!initialized && context != null) {
            init(context);
        }
        Set<String> all = new LinkedHashSet<>();
        String current = cleanUrl(activeBackendUrl);
        if (!current.isEmpty()) {
            all.add(current);
        }
        all.addAll(BACKEND_URLS);
        if (context != null) {
            all.addAll(getCustomUrls(context));
        }
        List<String> healthy = new ArrayList<>();
        List<String> cooledDown = new ArrayList<>();
        for (String url : all) {
            if (isBackendInCooldown(url)) cooledDown.add(url);
            else healthy.add(url);
        }
        healthy.addAll(cooledDown);
        return healthy;
    }

    public static List<String> getWebSocketCandidateUrls(Context context) {
        List<String> all = getCandidateUrls(context);
        List<String> wsReady = new ArrayList<>();
        for (String u : all) {
            if (!u.toLowerCase().contains(".workers.dev")) {
                wsReady.add(u);
            }
        }
        if (wsReady.isEmpty()) {
            wsReady.add(BACKEND_URLS.get(1));
            wsReady.add(BACKEND_URLS.get(2));
            wsReady.add(BACKEND_URLS.get(3));
        }
        return wsReady;
    }

    public static String getActiveBackendUrl(Context context) {
        if (!initialized && context != null) {
            init(context);
        }
        return activeBackendUrl;
    }

    public static synchronized void setActiveBackendUrl(Context context, String url) {
        if (url == null || url.trim().isEmpty()) {
            activeBackendUrl = BACKEND_URLS.get(0);
            persistActiveUrl(context, activeBackendUrl);
        } else {
            String clean = cleanUrl(url);
            if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
                clean = "https://" + clean;
            }
            activeBackendUrl = clean;
            if (context != null) {
                saveCustomUrl(context, clean);
            }
            persistActiveUrl(context, clean);
        }
        initialized = true;
        notifyListeners(activeBackendUrl);
    }

    public static synchronized void resetToDefault(Context context) {
        activeBackendUrl = BACKEND_URLS.get(0);
        initialized = true;
        persistActiveUrl(context, activeBackendUrl);
        notifyListeners(activeBackendUrl);
    }

    public static synchronized String switchToNextBackend(Context context, String failedUrl) {
        List<String> candidates = getCandidateUrls(context);
        if (candidates.size() <= 1) return activeBackendUrl;

        String cleanFailed = cleanUrl(failedUrl);
        if (cleanFailed != null && !cleanFailed.isEmpty() && !cleanFailed.equalsIgnoreCase(cleanUrl(activeBackendUrl))) {
            return activeBackendUrl;
        }

        int idx = 0;
        for (int i = 0; i < candidates.size(); i++) {
            if (candidates.get(i).equalsIgnoreCase(cleanUrl(activeBackendUrl))) {
                idx = i;
                break;
            }
        }
        String nextUrl = candidates.get((idx + 1) % candidates.size());
        if (!nextUrl.equalsIgnoreCase(activeBackendUrl)) {
            activeBackendUrl = nextUrl;
            Log.w(TAG, "Backend failed (" + failedUrl + "). Switched active backend to: " + nextUrl);
            persistActiveUrl(context, nextUrl);
            notifyListeners(nextUrl);
        }
        return activeBackendUrl;
    }

    private static synchronized void promoteHealthyBackend(Context context, String healthyUrl) {
        String clean = cleanUrl(healthyUrl);
        if (!clean.isEmpty() && !clean.equalsIgnoreCase(cleanUrl(activeBackendUrl))) {
            activeBackendUrl = clean;
            Log.i(TAG, "Promoted healthy failover backend to active: " + clean);
            persistActiveUrl(context, clean);
            notifyListeners(clean);
        }
    }

    public static String cleanUrl(String url) {
        if (url == null) return "";
        String clean = url.trim();
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        return clean;
    }

    public static boolean isCandidateHost(Context context, String host) {
        if (host == null) return false;
        if ("10.0.2.2".equalsIgnoreCase(host) || "localhost".equalsIgnoreCase(host)) return true;
        for (String u : getCandidateUrls(context)) {
            try {
                HttpUrl parsed = HttpUrl.parse(u);
                if (parsed != null && parsed.host().equalsIgnoreCase(host)) {
                    return true;
                }
            } catch (Exception ignored) {}
        }
        return false;
    }

    private static final ConcurrentHashMap<String, List<InetAddress>> dnsCache = new ConcurrentHashMap<>();
    private static volatile Dns resilientDns;

    public static Dns getResilientDns() {
        if (resilientDns == null) {
            synchronized (BackendFailoverManager.class) {
                if (resilientDns == null) {
                    resilientDns = hostname -> {
                        try {
                            List<InetAddress> sys = Dns.SYSTEM.lookup(hostname);
                            if (sys != null && !sys.isEmpty()) {
                                List<InetAddress> v4First = new ArrayList<>();
                                List<InetAddress> others = new ArrayList<>();
                                for (InetAddress a : sys) {
                                    if (a instanceof Inet4Address) v4First.add(a);
                                    else others.add(a);
                                }
                                v4First.addAll(others);
                                dnsCache.put(hostname, v4First);
                                return v4First;
                            }
                        } catch (UnknownHostException ignored) {}

                        List<InetAddress> cached = dnsCache.get(hostname);
                        if (cached != null && !cached.isEmpty()) return cached;

                        // DoH fallback via 8.8.8.8 (direct IP, no system DNS required)
                        try {
                            java.net.URL dohUrl = new java.net.URL("https://8.8.8.8/resolve?name=" + java.net.URLEncoder.encode(hostname, "UTF-8") + "&type=A");
                            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) dohUrl.openConnection();
                            conn.setConnectTimeout(4000);
                            conn.setReadTimeout(4000);
                            conn.setRequestProperty("Accept", "application/dns-json");
                            if (conn.getResponseCode() == 200) {
                                try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(conn.getInputStream()))) {
                                    StringBuilder sb = new StringBuilder();
                                    String line;
                                    while ((line = br.readLine()) != null) sb.append(line);
                                    org.json.JSONObject json = new org.json.JSONObject(sb.toString());
                                    org.json.JSONArray answers = json.optJSONArray("Answer");
                                    if (answers != null) {
                                        List<InetAddress> dohAddrs = new ArrayList<>();
                                        for (int i = 0; i < answers.length(); i++) {
                                            org.json.JSONObject ans = answers.optJSONObject(i);
                                            if (ans != null && ans.optInt("type") == 1) {
                                                String ip = ans.optString("data", "");
                                                if (!ip.isEmpty()) {
                                                    dohAddrs.add(InetAddress.getByAddress(hostname, InetAddress.getByName(ip).getAddress()));
                                                }
                                            }
                                        }
                                        if (!dohAddrs.isEmpty()) {
                                            dnsCache.put(hostname, dohAddrs);
                                            return dohAddrs;
                                        }
                                    }
                                }
                            }
                        } catch (Exception ignored) {}

                        // Static emergency fallback IPs for Cloudflare Workers and Render
                        String lower = hostname.toLowerCase();
                        try {
                            List<InetAddress> fallback = new ArrayList<>();
                            if (lower.endsWith(".workers.dev")) {
                                fallback.add(InetAddress.getByAddress(hostname, new byte[]{104, 21, 40, 20}));
                                fallback.add(InetAddress.getByAddress(hostname, new byte[]{(byte) 172, 67, (byte) 174, (byte) 146}));
                                return fallback;
                            } else if (lower.endsWith(".onrender.com")) {
                                fallback.add(InetAddress.getByAddress(hostname, new byte[]{(byte) 216, 24, 57, 16}));
                                fallback.add(InetAddress.getByAddress(hostname, new byte[]{(byte) 216, 24, 57, 18}));
                                return fallback;
                            }
                        } catch (Exception ignored) {}

                        throw new UnknownHostException("Unable to resolve host: " + hostname);
                    };
                }
            }
        }
        return resilientDns;
    }

    public static OkHttpClient getSharedHttpClient(Context context) {
        if (sharedClient == null) {
            synchronized (BackendFailoverManager.class) {
                if (sharedClient == null) {
                    sharedClient = new OkHttpClient.Builder()
                            .dns(getResilientDns())
                            .connectTimeout(15, TimeUnit.SECONDS)
                            .readTimeout(30, TimeUnit.SECONDS)
                            .writeTimeout(30, TimeUnit.SECONDS)
                            .addInterceptor(createFailoverInterceptor(context))
                            .build();
                }
            }
        }
        return sharedClient;
    }

    public static Interceptor createFailoverInterceptor(Context context) {
        return createFailoverInterceptor(context, null);
    }

    /**
     * OkHttp Interceptor that seamlessly retries any failed backend request across all candidate
     * backends in round-robin order starting from the currently active backend.
     */
    public static Interceptor createFailoverInterceptor(Context context, final String expectedAppChannel) {
        final Context appContext = context != null ? context.getApplicationContext() : null;
        return new Interceptor() {
            @Override
            public Response intercept(Chain chain) throws IOException {
                Request originalRequest = chain.request();
                HttpUrl originalUrl = originalRequest.url();
                String host = originalUrl.host();

                if (!isCandidateHost(appContext, host)) {
                    return chain.proceed(originalRequest);
                }

                List<String> candidates = getCandidateUrls(appContext);
                if (candidates.isEmpty()) {
                    return chain.proceed(originalRequest);
                }

                IOException lastException = null;
                Response lastResponse = null;

                for (int i = 0; i < candidates.size(); i++) {
                    String candidateUrl = candidates.get(i);
                    HttpUrl candidateHttpUrl = HttpUrl.parse(candidateUrl);
                    if (candidateHttpUrl == null) continue;

                    Request requestToExecute = originalRequest;
                    if (!candidateHttpUrl.host().equalsIgnoreCase(originalRequest.url().host())
                            || candidateHttpUrl.port() != originalRequest.url().port()
                            || !candidateHttpUrl.scheme().equalsIgnoreCase(originalRequest.url().scheme())) {
                        HttpUrl newUrl = originalRequest.url().newBuilder()
                                .scheme(candidateHttpUrl.scheme())
                                .host(candidateHttpUrl.host())
                                .port(candidateHttpUrl.port())
                                .build();
                        requestToExecute = originalRequest.newBuilder().url(newUrl).build();
                    }

                    boolean isLastAttempt = (i == candidates.size() - 1);
                    try {
                        Chain attemptChain = chain.connectTimeoutMillis() > 10000
                                ? chain.withConnectTimeout(10, TimeUnit.SECONDS)
                                : chain;
                        Response response = attemptChain.proceed(requestToExecute);
                        int code = response.code();

                        boolean serverUnhealthy = (code == 500 || code == 502 || code == 503 || code == 504 || code >= 520 || code == 429);
                        String ct = response.header("Content-Type", "");
                        boolean isJson = ct != null && ct.toLowerCase().contains("application/json");
                        String path = requestToExecute.url().encodedPath();
                        boolean isBinaryEndpoint = path.startsWith("/api/storage/file/") || path.startsWith("/api/app/download/") || path.startsWith("/downloads/") || path.startsWith("/api/music/");
                        boolean nonJsonErrorPage = !isBinaryEndpoint && !isJson && (code == 403 || code == 404);

                        boolean appChannelMismatch = false;
                        if (!serverUnhealthy && !nonJsonErrorPage && expectedAppChannel != null && code == 200 && path.startsWith("/api/app/latest")) {
                            try {
                                String peek = response.peekBody(4096).string();
                                if (!peek.contains("\"appId\"")) {
                                    appChannelMismatch = true;
                                }
                            } catch (Exception ignored) {}
                        }

                        if (!isLastAttempt && (serverUnhealthy || nonJsonErrorPage || appChannelMismatch)) {
                            Log.w(TAG, "Backend " + candidateUrl + " unhealthy (HTTP " + code + "), failing over...");
                            markBackendUnhealthy(candidateUrl);
                            response.close();
                            continue;
                        }

                        if (response.isSuccessful() && !appChannelMismatch) {
                            markBackendHealthy(candidateUrl);
                            promoteHealthyBackend(appContext, candidateUrl);
                        }
                        return response;
                    } catch (IOException e) {
                        Log.w(TAG, "Backend " + candidateUrl + " network failure (" + e.getMessage() + "), failing over...");
                        markBackendUnhealthy(candidateUrl);
                        lastException = e;
                    }
                }

                if (lastException != null) {
                    throw lastException;
                }
                if (lastResponse != null) {
                    return lastResponse;
                }
                throw new IOException("All backend servers failed to respond.");
            }
        };
    }
}
