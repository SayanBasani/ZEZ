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
    private static final String KEY_ACTIVE_WS_URL = "active_ws_url";
    private static final String KEY_CUSTOM_URLS = "custom_backend_urls";
    private static final String KEY_DYNAMIC_ROUTES = "dynamic_backend_routes";
    private static final String KEY_DYNAMIC_ROUTE_LABELS = "dynamic_backend_route_labels";
    private static final String KEY_DYNAMIC_WS_ROUTES = "dynamic_ws_routes";

    public static final String LOCAL_EMULATOR_URL = "http://10.0.2.2:3000";

    // All 4 configured production backends kept so quota-resetting hosts recover automatically
    public static final List<String> BACKEND_URLS = Collections.unmodifiableList(Arrays.asList(
            "https://zez-backend.sayanbasani1.workers.dev",
            "https://zez-chat-backend.onrender.com",
            "https://zez-chat-backend0-1.onrender.com",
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
        String[] builtInLabels = {"Cloudflare Edge", "Render Primary", "Render Node 0-1", "Render Backup 87vv"};
        List<String> dynamicUrls = context != null ? getDynamicRoutes(context, false) : Collections.emptyList();
        if (!dynamicUrls.isEmpty()) {
            org.json.JSONObject labelMap = getDynamicRouteLabelsMap(context);
            for (String u : dynamicUrls) {
                String lbl = labelMap.optString(u, "");
                if (lbl.isEmpty()) lbl = "Managed Route";
                opts.add(new EndpointOption(lbl, u, false));
            }
            for (int i = 0; i < BACKEND_URLS.size(); i++) {
                String fallbackUrl = BACKEND_URLS.get(i);
                if (!containsIgnoreCase(dynamicUrls, fallbackUrl)) {
                    String fbLabel = (i < builtInLabels.length ? builtInLabels[i] : "Backend") + " (Fallback)";
                    opts.add(new EndpointOption(fbLabel, fallbackUrl, false));
                }
            }
        } else {
            for (int i = 0; i < BACKEND_URLS.size(); i++) {
                String label = i < builtInLabels.length ? builtInLabels[i] : ("Backend " + (i + 1));
                opts.add(new EndpointOption(label, BACKEND_URLS.get(i), false));
            }
        }
        for (String custom : getCustomUrls(context)) {
            opts.add(new EndpointOption("Custom", custom, true));
        }
        opts.add(new EndpointOption("Local Dev Emulator", LOCAL_EMULATOR_URL, false));
        return opts;
    }

    private static org.json.JSONObject getDynamicRouteLabelsMap(Context context) {
        if (context == null) return new org.json.JSONObject();
        try {
            return new org.json.JSONObject(getPrefs(context).getString(KEY_DYNAMIC_ROUTE_LABELS, "{}"));
        } catch (Exception ignored) {
            return new org.json.JSONObject();
        }
    }

    private static boolean containsIgnoreCase(List<String> list, String target) {
        if (list == null || target == null) return false;
        for (String item : list) {
            if (target.equalsIgnoreCase(item)) return true;
        }
        return false;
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
                    Request routesReq = new Request.Builder().url(clean + "/api/app/routes").get().build();
                    try (Response rResp = probeClient.newCall(routesReq).execute()) {
                        if (rResp.isSuccessful() && rResp.body() != null) {
                            com.google.gson.JsonObject rJson = com.google.gson.JsonParser.parseString(rResp.body().string()).getAsJsonObject();
                            markBackendHealthy(clean);
                            applyServerRoutingJson(appCtx, rJson);
                            break;
                        } else if (rResp.code() == 404) {
                            Request hReq = new Request.Builder().url(clean + "/health").get().build();
                            try (Response hResp = probeClient.newCall(hReq).execute()) {
                                if (hResp.isSuccessful()) {
                                    markBackendHealthy(clean);
                                    promoteHealthyBackend(appCtx, clean);
                                    break;
                                } else {
                                    markBackendUnhealthy(clean);
                                }
                            }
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

    public static List<String> getDynamicRoutes(Context context, boolean wsOnly) {
        List<String> list = new ArrayList<>();
        if (context == null) return list;
        try {
            String raw = getPrefs(context).getString(wsOnly ? KEY_DYNAMIC_WS_ROUTES : KEY_DYNAMIC_ROUTES, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String u = cleanUrl(arr.optString(i, ""));
                if (!u.isEmpty() && !list.contains(u)) {
                    list.add(u);
                }
            }
        } catch (Exception ignored) {}
        return list;
    }

    public static String getActiveWsUrl(Context context) {
        if (context == null) return BACKEND_URLS.get(1);
        try {
            String saved = cleanUrl(getPrefs(context).getString(KEY_ACTIVE_WS_URL, ""));
            if (!saved.isEmpty() && !saved.toLowerCase().contains(".workers.dev")) {
                return saved;
            }
        } catch (Exception ignored) {}
        List<String> ws = getWebSocketCandidateUrls(context);
        return ws.isEmpty() ? BACKEND_URLS.get(1) : ws.get(0);
    }

    public static boolean isLocalDevUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase();
        return lower.contains("10.0.2.2") || lower.contains("localhost") || lower.contains("127.0.0.1");
    }

    public static void applyServerRoutingJson(Context context, com.google.gson.JsonObject routingObj) {
        if (context == null || routingObj == null) return;
        try {
            String nextHttp = routingObj.has("activeBackendUrl") && !routingObj.get("activeBackendUrl").isJsonNull()
                    ? cleanUrl(routingObj.get("activeBackendUrl").getAsString()) : "";
            String nextWs = routingObj.has("activeWsUrl") && !routingObj.get("activeWsUrl").isJsonNull()
                    ? cleanUrl(routingObj.get("activeWsUrl").getAsString()) : "";
            List<String> allRoutes = new ArrayList<>();
            List<String> wsRoutes = new ArrayList<>();
            org.json.JSONObject labelMap = new org.json.JSONObject();
            if (routingObj.has("routes") && routingObj.get("routes").isJsonArray()) {
                com.google.gson.JsonArray arr = routingObj.getAsJsonArray("routes");
                for (int i = 0; i < arr.size(); i++) {
                    if (!arr.get(i).isJsonObject()) continue;
                    com.google.gson.JsonObject r = arr.get(i).getAsJsonObject();
                    String u = r.has("url") && !r.get("url").isJsonNull() ? cleanUrl(r.get("url").getAsString()) : "";
                    String lbl = r.has("label") && !r.get("label").isJsonNull() ? r.get("label").getAsString().trim() : "";
                    boolean active = !r.has("isActive") || r.get("isActive").isJsonNull() || r.get("isActive").getAsBoolean();
                    boolean supportsWs = !r.has("supportsWs") || r.get("supportsWs").isJsonNull() || r.get("supportsWs").getAsBoolean();
                    if (!u.isEmpty() && active) {
                        if (!allRoutes.contains(u)) allRoutes.add(u);
                        if (supportsWs && !wsRoutes.contains(u)) wsRoutes.add(u);
                        if (!lbl.isEmpty()) labelMap.put(u, lbl);
                    }
                }
            }
            getPrefs(context).edit().putString(KEY_DYNAMIC_ROUTE_LABELS, labelMap.toString()).apply();
            applyServerRoutingSnapshot(context, nextHttp, nextWs, allRoutes, wsRoutes);
        } catch (Exception e) {
            Log.w(TAG, "applyServerRoutingJson error: " + e.getMessage());
        }
    }

    public static synchronized void applyServerRoutingSnapshot(
            Context context,
            String serverActiveBackend,
            String serverActiveWs,
            List<String> routes,
            List<String> wsRoutes
    ) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        SharedPreferences.Editor ed = getPrefs(appCtx).edit();
        if (routes != null && !routes.isEmpty()) {
            JSONArray arr = new JSONArray();
            for (String r : routes) {
                String clean = cleanUrl(r);
                if (!clean.isEmpty()) arr.put(clean);
            }
            ed.putString(KEY_DYNAMIC_ROUTES, arr.toString());
        }
        if (wsRoutes != null && !wsRoutes.isEmpty()) {
            JSONArray arr = new JSONArray();
            for (String r : wsRoutes) {
                String clean = cleanUrl(r);
                if (!clean.isEmpty()) arr.put(clean);
            }
            ed.putString(KEY_DYNAMIC_WS_ROUTES, arr.toString());
        }
        String cleanWs = cleanUrl(serverActiveWs);
        boolean wsChanged = false;
        if (!cleanWs.isEmpty()) {
            String prevWs = cleanUrl(getPrefs(appCtx).getString(KEY_ACTIVE_WS_URL, ""));
            if (!cleanWs.equalsIgnoreCase(prevWs)) {
                ed.putString(KEY_ACTIVE_WS_URL, cleanWs);
                wsChanged = true;
            }
        }
        ed.apply();

        // Never override explicit local emulator/dev backend
        if (isLocalDevUrl(activeBackendUrl)) {
            return;
        }

        String cleanHttp = cleanUrl(serverActiveBackend);
        boolean httpChanged = !cleanHttp.isEmpty()
                && !cleanHttp.equalsIgnoreCase(cleanUrl(activeBackendUrl))
                && !isBackendInCooldown(cleanHttp);
        if (httpChanged) {
            activeBackendUrl = cleanHttp;
            persistActiveUrl(appCtx, cleanHttp);
            Log.i(TAG, "Converged active backend from DB flag: " + cleanHttp);
        }
        if (httpChanged || wsChanged) {
            notifyListeners(activeBackendUrl);
        }
    }

    public static List<String> getCandidateUrls(Context context) {
        if (!initialized && context != null) {
            init(context);
        }
        List<String> dynamicRoutes = context != null ? getDynamicRoutes(context, false) : Collections.emptyList();
        List<String> customRoutes = context != null ? getCustomUrls(context) : Collections.emptyList();
        return orderCandidateUrls(activeBackendUrl, dynamicRoutes, customRoutes, BACKEND_URLS);
    }

    /**
     * Orders candidate URLs so active/dynamic/custom routes (healthy then cooled-down) are attempted first,
     * keeping hardcoded BACKEND_URLS strictly as an emergency offline fallback when dynamic routes are populated.
     */
    public static List<String> orderCandidateUrls(
            String currentActiveUrl,
            List<String> dynamicRoutes,
            List<String> customRoutes,
            List<String> emergencyFallbacks
    ) {
        boolean hasDynamicRegistry = dynamicRoutes != null && !dynamicRoutes.isEmpty();
        Set<String> primaryPool = new LinkedHashSet<>();
        String current = cleanUrl(currentActiveUrl);
        if (!current.isEmpty() && (!hasDynamicRegistry || isLocalDevUrl(current)
                || containsIgnoreCase(dynamicRoutes, current)
                || containsIgnoreCase(customRoutes, current))) {
            primaryPool.add(current);
        }
        if (hasDynamicRegistry) {
            for (String d : dynamicRoutes) {
                String clean = cleanUrl(d);
                if (!clean.isEmpty()) primaryPool.add(clean);
            }
        } else if (emergencyFallbacks != null) {
            for (String b : emergencyFallbacks) {
                String clean = cleanUrl(b);
                if (!clean.isEmpty()) primaryPool.add(clean);
            }
        }
        if (customRoutes != null) {
            for (String c : customRoutes) {
                String clean = cleanUrl(c);
                if (!clean.isEmpty()) primaryPool.add(clean);
            }
        }

        List<String> healthy = new ArrayList<>();
        List<String> cooledDown = new ArrayList<>();
        for (String url : primaryPool) {
            if (isBackendInCooldown(url)) cooledDown.add(url);
            else healthy.add(url);
        }
        healthy.addAll(cooledDown);

        if (hasDynamicRegistry && emergencyFallbacks != null) {
            for (String fb : emergencyFallbacks) {
                String clean = cleanUrl(fb);
                if (!clean.isEmpty() && !containsIgnoreCase(healthy, clean)) {
                    healthy.add(clean);
                }
            }
        }
        return healthy;
    }

    public static List<String> getWebSocketCandidateUrls(Context context) {
        Set<String> wsSet = new LinkedHashSet<>();
        if (context != null) {
            try {
                String preferredWs = cleanUrl(getPrefs(context).getString(KEY_ACTIVE_WS_URL, ""));
                if (!preferredWs.isEmpty() && !preferredWs.toLowerCase().contains(".workers.dev")) {
                    wsSet.add(preferredWs);
                }
            } catch (Exception ignored) {}
            wsSet.addAll(getDynamicRoutes(context, true));
        }
        for (String u : getCandidateUrls(context)) {
            if (!u.toLowerCase().contains(".workers.dev")) {
                wsSet.add(u);
            }
        }
        if (wsSet.isEmpty() && BACKEND_URLS.size() > 1) {
            wsSet.add(BACKEND_URLS.get(1));
        }
        return new ArrayList<>(wsSet);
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
                        boolean allowMissingEndpoint404 = (code == 404) && ("/api/chat/pulse".equals(path) || "/api/app/routes".equals(path));
                        boolean nonJsonErrorPage = !allowMissingEndpoint404 && !isBinaryEndpoint && !isJson && (code == 403 || code == 404);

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
