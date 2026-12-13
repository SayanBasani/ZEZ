package com.zez.manager.assistant.api;

import android.content.Context;
import android.util.Log;

import com.zez.manager.assistant.config.AssistantConfig;
import com.zez.manager.assistant.history.AssistantHistoryStore;
import com.zez.manager.assistant.history.SqliteAssistantHistoryBackend;
import com.zez.manager.assistant.orchestration.AssistantOrchestrator;
import com.zez.manager.assistant.reasoning.AssistantReasoningEngine;
import com.zez.manager.assistant.runtime.DeviceProfile;
import com.zez.manager.assistant.runtime.InferenceConfig;
import com.zez.manager.assistant.runtime.UnavailableLocalLlmRuntime;

/**
 * Failure-tolerant, single-entry lifecycle bridge for the isolated ZEZ Assistant foundation.
 * Guarantees that any initialization failure is contained and never disrupts ZEZ startup.
 */
public final class AssistantModule {
    private static final String TAG = "ZezAssistantModule";

    private static volatile AssistantEntryPoint entryPoint = new NoOpAssistantEntryPoint("not_initialized");
    private static volatile AssistantHistoryStore historyStore;
    private static volatile AssistantOrchestrator orchestrator;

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
            AssistantReasoningEngine reasoningEngine = new AssistantReasoningEngine(new UnavailableLocalLlmRuntime());
            orchestrator = new AssistantOrchestrator(
                    store,
                    reasoningEngine,
                    InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB));
            historyStore = store;
            entryPoint = new DefaultAssistantEntryPoint(config);
            Log.i(TAG, "Assistant foundation initialized cleanly");
        } catch (Exception e) {
            historyStore = null;
            orchestrator = null;
            entryPoint = new NoOpAssistantEntryPoint("init_failed");
            Log.w(TAG, "Assistant foundation init isolated failure: " + e.getClass().getSimpleName());
        }
    }

    public static AssistantEntryPoint getEntryPoint() {
        return entryPoint;
    }

    public static AssistantHistoryStore getHistoryStore() {
        return historyStore;
    }

    public static AssistantOrchestrator getOrchestrator() {
        return orchestrator;
    }

    static synchronized void resetForTesting() {
        historyStore = null;
        orchestrator = null;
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
