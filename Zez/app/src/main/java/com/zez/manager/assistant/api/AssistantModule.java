package com.zez.manager.assistant.api;

import android.content.Context;
import android.util.Log;

import com.zez.manager.assistant.config.AssistantConfig;
import com.zez.manager.assistant.history.AssistantHistoryStore;
import com.zez.manager.assistant.history.SqliteAssistantHistoryBackend;

/**
 * Failure-tolerant, single-entry lifecycle bridge for the isolated ZEZ Assistant foundation.
 * Guarantees that any initialization failure is contained and never disrupts ZEZ startup.
 */
public final class AssistantModule {
    private static final String TAG = "ZezAssistantModule";

    private static volatile AssistantEntryPoint entryPoint = new NoOpAssistantEntryPoint("not_initialized");
    private static volatile AssistantHistoryStore historyStore;

    private AssistantModule() {}

    public static synchronized void init(Context context) {
        if (context == null) {
            entryPoint = new NoOpAssistantEntryPoint("null_context");
            return;
        }
        try {
            Context appContext = context.getApplicationContext();
            AssistantConfig config = AssistantConfig.defaults();
            SqliteAssistantHistoryBackend dbBackend = SqliteAssistantHistoryBackend.getInstance(appContext);
            AssistantHistoryStore store = new AssistantHistoryStore(dbBackend, config.getRetentionPeriodMs());
            store.pruneExpired(System.currentTimeMillis());
            historyStore = store;
            entryPoint = new DefaultAssistantEntryPoint(config);
            Log.i(TAG, "Assistant foundation initialized cleanly");
        } catch (Throwable t) {
            historyStore = null;
            entryPoint = new NoOpAssistantEntryPoint("init_failed");
            Log.w(TAG, "Assistant foundation init isolated failure: " + t.getClass().getSimpleName());
        }
    }

    public static AssistantEntryPoint getEntryPoint() {
        return entryPoint;
    }

    public static AssistantHistoryStore getHistoryStore() {
        return historyStore;
    }

    static synchronized void resetForTesting() {
        historyStore = null;
        entryPoint = new NoOpAssistantEntryPoint("reset");
    }

    private static final class DefaultAssistantEntryPoint implements AssistantEntryPoint {
        private final AssistantConfig config;

        DefaultAssistantEntryPoint(AssistantConfig config) {
            this.config = config;
        }

        @Override
        public boolean isAvailable() {
            return config.isAssistantEnabled();
        }

        @Override
        public String getStatusSummary() {
            return "Assistant foundation ready (offline-first, no model installed)";
        }

        @Override
        public AssistantConfig getConfig() {
            return config;
        }
    }
}
