package com.zez.manager.assistant.api;

import android.content.Context;
import android.util.Log;

import com.zez.manager.assistant.accessibility.AccessibilityContextProvider;
import com.zez.manager.assistant.accessibility.DefaultAccessibilityContextProvider;
import com.zez.manager.assistant.actions.ActionAuditLog;
import com.zez.manager.assistant.actions.ActionConfirmationManager;
import com.zez.manager.assistant.actions.ActionExecutor;
import com.zez.manager.assistant.actions.ActionValidator;
import com.zez.manager.assistant.actions.AndroidActionPlatformBridge;
import com.zez.manager.assistant.actions.ContactResolver;
import com.zez.manager.assistant.config.AssistantConfig;
import com.zez.manager.assistant.history.AssistantHistoryStore;
import com.zez.manager.assistant.history.SqliteAssistantHistoryBackend;
import com.zez.manager.assistant.orchestration.AssistantOrchestrator;
import com.zez.manager.assistant.reasoning.AssistantReasoningEngine;
import com.zez.manager.assistant.recovery.AndroidRecoveryStorageBridge;
import com.zez.manager.assistant.recovery.JsonFileTrashRepository;
import com.zez.manager.assistant.recovery.RecoveryManager;
import com.zez.manager.assistant.runtime.DeviceProfile;
import com.zez.manager.assistant.runtime.InferenceConfig;
import com.zez.manager.assistant.runtime.UnavailableLocalLlmRuntime;
import com.zez.manager.assistant.screen.AndroidScreenCaptureBridge;
import com.zez.manager.assistant.screen.ScreenCaptureCoordinator;
import com.zez.manager.assistant.storage.AssistantStoragePaths;

/**
 * Failure-tolerant, single-entry lifecycle bridge for the isolated ZEZ Assistant foundation.
 * Guarantees that any initialization failure is contained and never disrupts ZEZ startup.
 */
public final class AssistantModule {
    private static final String TAG = "ZezAssistantModule";

    private static volatile AssistantEntryPoint entryPoint = new NoOpAssistantEntryPoint("not_initialized");
    private static volatile AssistantHistoryStore historyStore;
    private static volatile AssistantOrchestrator orchestrator;
    private static volatile AndroidScreenCaptureBridge screenCaptureBridge;
    private static volatile ScreenCaptureCoordinator screenCaptureCoordinator;
    private static volatile AccessibilityContextProvider accessibilityContextProvider;
    private static volatile RecoveryManager recoveryManager;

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
            AndroidActionPlatformBridge platformBridge = new AndroidActionPlatformBridge(appContext);
            ActionValidator actionValidator = new ActionValidator(platformBridge, new ContactResolver(platformBridge));
            ActionConfirmationManager confirmationManager = new ActionConfirmationManager();
            ActionExecutor actionExecutor = new ActionExecutor(platformBridge, confirmationManager, new ActionAuditLog());
            orchestrator = new AssistantOrchestrator(
                    store,
                    reasoningEngine,
                    InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB),
                    actionValidator,
                    confirmationManager,
                    actionExecutor);
            screenCaptureBridge = new AndroidScreenCaptureBridge(appContext);
            screenCaptureCoordinator = new ScreenCaptureCoordinator(screenCaptureBridge);
            accessibilityContextProvider = new DefaultAccessibilityContextProvider(appContext);
            recoveryManager = new RecoveryManager(
                    new JsonFileTrashRepository(AssistantStoragePaths.getRecentlyDeletedMetadataFile(appContext)),
                    new AndroidRecoveryStorageBridge(appContext));
            historyStore = store;
            entryPoint = new DefaultAssistantEntryPoint(config);
            Log.i(TAG, "Assistant foundation initialized cleanly");
        } catch (Exception e) {
            historyStore = null;
            orchestrator = null;
            screenCaptureBridge = null;
            screenCaptureCoordinator = null;
            accessibilityContextProvider = null;
            recoveryManager = null;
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

    public static AndroidScreenCaptureBridge getScreenCaptureBridge() {
        return screenCaptureBridge;
    }

    public static ScreenCaptureCoordinator getScreenCaptureCoordinator() {
        return screenCaptureCoordinator;
    }

    public static AccessibilityContextProvider getAccessibilityContextProvider() {
        return accessibilityContextProvider;
    }

    public static RecoveryManager getRecoveryManager() {
        return recoveryManager;
    }

    static synchronized void resetForTesting() {
        historyStore = null;
        orchestrator = null;
        screenCaptureBridge = null;
        screenCaptureCoordinator = null;
        accessibilityContextProvider = null;
        recoveryManager = null;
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
