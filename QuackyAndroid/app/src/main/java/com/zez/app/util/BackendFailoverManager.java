package com.zez.app.util;

import android.content.Context;
import android.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * BackendFailoverManager
 * Automatically switches between available backend server URLs seamlessly
 * whenever any backend is down (502, 503, 504, timeout, network failure).
 */
public class BackendFailoverManager {
    private static final String TAG = "BackendFailoverManager";

    // Candidate backend endpoints provided by user
    public static final List<String> BACKEND_URLS = Collections.unmodifiableList(Arrays.asList(
            "https://zez-backend.sayanbasani1.workers.dev",
            "https://zez-chat-backend0-1.onrender.com",
            "https://zez-chat-backend.onrender.com",
            "https://zez-chat-backend-87vv.onrender.com"
    ));

    private static final AtomicInteger currentIndex = new AtomicInteger(0);
    private static volatile String activeBackendUrl = BACKEND_URLS.get(0);
    private static volatile boolean initialized = false;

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
        if (initialized) return;
        initialized = true;

        if (isEmulator()) {
            activeBackendUrl = "http://10.0.2.2:3000";
            return;
        }

        String saved = getSavedUrl(context);
        if (saved != null && !saved.trim().isEmpty()) {
            activeBackendUrl = cleanUrl(saved);
            for (int i = 0; i < BACKEND_URLS.size(); i++) {
                if (BACKEND_URLS.get(i).equalsIgnoreCase(activeBackendUrl)) {
                    currentIndex.set(i);
                    break;
                }
            }
        } else {
            activeBackendUrl = BACKEND_URLS.get(0);
            currentIndex.set(0);
        }
    }

    private static boolean isEmulator() {
        return android.os.Build.FINGERPRINT.contains("generic")
                || android.os.Build.FINGERPRINT.contains("emu64")
                || android.os.Build.FINGERPRINT.contains("sdk_gphone")
                || android.os.Build.HARDWARE.contains("goldfish")
                || android.os.Build.HARDWARE.contains("ranchu")
                || android.os.Build.MODEL.contains("google_sdk")
                || android.os.Build.MODEL.contains("Emulator")
                || android.os.Build.MODEL.contains("sdk_gphone")
                || android.os.Build.MODEL.contains("Android SDK")
                || android.os.Build.PRODUCT.contains("sdk_gphone");
    }

    private static String getSavedUrl(Context context) {
        if (context == null) return null;
        try {
            android.content.SharedPreferences prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE);
            return prefs.getString("api_url", null);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void saveUrl(Context context, String url) {
        if (context == null) return;
        try {
            android.content.SharedPreferences prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE);
            if (url != null) {
                prefs.edit().putString("api_url", url).apply();
            } else {
                prefs.edit().remove("api_url").apply();
            }
        } catch (Exception ignored) {}
    }

    public static String getActiveBackendUrl(Context context) {
        if (!initialized && context != null) {
            init(context);
        }
        return activeBackendUrl;
    }

    public static synchronized String switchToNextBackend(Context context, String failedUrl) {
        if (isEmulator()) {
            return "http://10.0.2.2:3000";
        }

        // Only switch if the failedUrl matches or active URL is the failed one
        if (failedUrl != null && !cleanUrl(failedUrl).equalsIgnoreCase(cleanUrl(activeBackendUrl))) {
            return activeBackendUrl;
        }

        int nextIdx = (currentIndex.get() + 1) % BACKEND_URLS.size();
        currentIndex.set(nextIdx);
        String nextUrl = BACKEND_URLS.get(nextIdx);
        activeBackendUrl = nextUrl;
        Log.w(TAG, "Backend failed (" + failedUrl + "). Seamlessly switched active backend to: " + nextUrl);

        saveUrl(context, nextUrl);
        notifyListeners(nextUrl);
        return nextUrl;
    }

    public static synchronized void setActiveBackendUrl(Context context, String url) {
        if (url == null || url.trim().isEmpty()) {
            activeBackendUrl = BACKEND_URLS.get(0);
            currentIndex.set(0);
            saveUrl(context, null);
        } else {
            activeBackendUrl = cleanUrl(url);
            for (int i = 0; i < BACKEND_URLS.size(); i++) {
                if (BACKEND_URLS.get(i).equalsIgnoreCase(activeBackendUrl)) {
                    currentIndex.set(i);
                    break;
                }
            }
            saveUrl(context, activeBackendUrl);
        }
        notifyListeners(activeBackendUrl);
    }

    public static String cleanUrl(String url) {
        if (url == null) return "";
        String clean = url.trim();
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        return clean;
    }

    public static boolean isCandidateBackend(String host) {
        if (host == null) return false;
        for (String u : BACKEND_URLS) {
            try {
                HttpUrl parsed = HttpUrl.parse(u);
                if (parsed != null && parsed.host().equalsIgnoreCase(host)) {
                    return true;
                }
            } catch (Exception ignored) {}
        }
        return false;
    }

    /**
     * OkHttp Interceptor that automatically retries the request against the next backend
     * if the current backend fails with network exception or HTTP 502/503/504.
     */
    public static Interceptor createFailoverInterceptor(Context context) {
        final Context appContext = context != null ? context.getApplicationContext() : null;
        return new Interceptor() {
            @Override
            public Response intercept(Chain chain) throws IOException {
                Request originalRequest = chain.request();
                HttpUrl originalUrl = originalRequest.url();
                String host = originalUrl.host();

                // If this is not one of our backend servers, just proceed normally
                if (!isCandidateBackend(host) && !host.equals("10.0.2.2")) {
                    return chain.proceed(originalRequest);
                }

                IOException lastException = null;
                Response response = null;

                // Try up to the number of candidates
                int maxAttempts = BACKEND_URLS.size();
                for (int attempt = 0; attempt < maxAttempts; attempt++) {
                    String currentActive = getActiveBackendUrl(appContext);
                    HttpUrl activeHttpUrl = HttpUrl.parse(currentActive);

                    Request requestToExecute = originalRequest;
                    if (activeHttpUrl != null && !activeHttpUrl.host().equalsIgnoreCase(originalRequest.url().host())) {
                        HttpUrl newUrl = originalRequest.url().newBuilder()
                                .scheme(activeHttpUrl.scheme())
                                .host(activeHttpUrl.host())
                                .port(activeHttpUrl.port())
                                .build();
                        requestToExecute = originalRequest.newBuilder().url(newUrl).build();
                    }

                    try {
                        response = chain.proceed(requestToExecute);
                        int code = response.code();
                        // 502 Bad Gateway, 503 Service Unavailable, 504 Gateway Timeout -> failover
                        if (code == 502 || code == 503 || code == 504) {
                            Log.w(TAG, "HTTP " + code + " on " + requestToExecute.url() + ", trying failover...");
                            response.close();
                            switchToNextBackend(appContext, currentActive);
                            continue;
                        }
                        // Any valid response (2xx, 3xx, 4xx, or normal 500 business logic)
                        return response;
                    } catch (IOException e) {
                        Log.w(TAG, "Network failure on " + requestToExecute.url() + " (" + e.getMessage() + "), trying failover...");
                        lastException = e;
                        switchToNextBackend(appContext, currentActive);
                    }
                }

                if (lastException != null) {
                    throw lastException;
                }
                if (response != null) {
                    return response;
                }
                throw new IOException("All backend servers failed to respond.");
            }
        };
    }
}
