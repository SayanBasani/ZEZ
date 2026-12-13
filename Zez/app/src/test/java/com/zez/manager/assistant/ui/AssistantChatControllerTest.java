package com.zez.manager.assistant.ui;

import com.zez.manager.R;
import com.zez.manager.assistant.actions.ActionAuditLog;
import com.zez.manager.assistant.actions.ActionConfirmationManager;
import com.zez.manager.assistant.actions.ActionExecutionResult;
import com.zez.manager.assistant.actions.ActionExecutor;
import com.zez.manager.assistant.actions.ActionPlatformBridge;
import com.zez.manager.assistant.actions.ActionValidator;
import com.zez.manager.assistant.actions.ContactCandidate;
import com.zez.manager.assistant.actions.ContactResolver;
import com.zez.manager.assistant.api.AssistantNavigationRouter;
import com.zez.manager.assistant.api.NoOpAssistantEntryPoint;
import com.zez.manager.assistant.history.AssistantConversation;
import com.zez.manager.assistant.history.AssistantHistoryStore;
import com.zez.manager.assistant.history.AssistantMessage;
import com.zez.manager.assistant.history.HistoryStorageBackend;
import com.zez.manager.assistant.orchestration.AssistantOrchestrator;
import com.zez.manager.assistant.reasoning.AssistantReasoningEngine;
import com.zez.manager.assistant.reasoning.AssistantResponse;
import com.zez.manager.assistant.reasoning.ResponseStatus;
import com.zez.manager.assistant.runtime.CancellationToken;
import com.zez.manager.assistant.runtime.DeviceProfile;
import com.zez.manager.assistant.runtime.InferenceConfig;
import com.zez.manager.assistant.runtime.LlmInferenceListener;
import com.zez.manager.assistant.runtime.LocalLlmRuntime;
import com.zez.manager.assistant.runtime.ModelDescriptor;
import com.zez.manager.assistant.runtime.RuntimeInferenceResult;
import com.zez.manager.assistant.runtime.RuntimeStatus;
import com.zez.manager.assistant.runtime.UnavailableLocalLlmRuntime;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link AssistantChatController} and {@link AssistantNavigationRouter}.
 */
public class AssistantChatControllerTest {
    private AssistantHistoryStore historyStore;
    private FakePlatformBridge bridge;
    private ActionConfirmationManager confirmationManager;
    private ActionExecutor executor;

    @Before
    public void setUp() {
        historyStore = new AssistantHistoryStore(new InMemoryHistoryBackend());
        bridge = new FakePlatformBridge();
        ActionValidator validator = new ActionValidator(bridge, new ContactResolver(bridge));
        confirmationManager = new ActionConfirmationManager();
        executor = new ActionExecutor(bridge, confirmationManager, new ActionAuditLog());
    }

    @Test
    public void handlesEmptyStateUnavailableRuntimeAndRestorationAcrossRecreation() {
        AssistantOrchestrator orchestrator = new AssistantOrchestrator(
                historyStore,
                new AssistantReasoningEngine(new UnavailableLocalLlmRuntime()),
                InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB));
        AssistantChatController controller = new AssistantChatController(
                new NoOpAssistantEntryPoint("test"), historyStore, orchestrator);

        controller.restoreOrCreateConversation(null, 1000L);
        assertTrue(controller.getVisibleMessages().isEmpty());
        String convId = controller.getCurrentConversationId();
        assertNotNull(convId);

        AssistantResponse resp = controller.submitMessage("Hello", null, 2000L);
        assertEquals(ResponseStatus.RUNTIME_UNAVAILABLE, resp.status);
        assertEquals(2, controller.getVisibleMessages().size());
        assertTrue(controller.getVisibleMessages().get(1).isStatusNotice);

        // Simulate Activity recreation restoring the same conversationId
        AssistantChatController recreated = new AssistantChatController(
                new NoOpAssistantEntryPoint("test"), historyStore, orchestrator);
        recreated.restoreOrCreateConversation(convId, 3000L);
        assertEquals(convId, recreated.getCurrentConversationId());
        assertEquals(1, recreated.getVisibleMessages().size()); // User message persisted in store
    }

    @Test
    public void switchesConversationsAndPreventsEmptySubmission() {
        AssistantOrchestrator orchestrator = new AssistantOrchestrator(
                historyStore,
                new AssistantReasoningEngine(new UnavailableLocalLlmRuntime()),
                InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB));
        AssistantChatController controller = new AssistantChatController(
                new NoOpAssistantEntryPoint("test"), historyStore, orchestrator);

        String conv1 = controller.startNewConversation(1000L);
        controller.submitMessage("First chat message", null, 1100L);
        String conv2 = controller.startNewConversation(2000L);
        assertTrue(controller.getVisibleMessages().isEmpty());
        assertFalse(controller.canSubmit("   "));
        assertNull(controller.submitMessage("   ", null, 2100L));

        controller.loadConversation(conv1);
        assertEquals(conv1, controller.getCurrentConversationId());
        assertEquals("First chat message", controller.getVisibleMessages().get(0).text);
        assertFalse(conv1.equals(conv2));
    }

    @Test
    public void pendingActionConfirmExecutesAndCancelPreventsExecution() {
        bridge.contacts.add(new ContactCandidate("Mom", "+15551234"));
        FakeRuntime runtime = new FakeRuntime();
        runtime.nextRawOutput = "{\"status\":\"PROPOSED_ACTION\",\"language\":\"en\","
                + "\"replyText\":\"Draft SMS to Mom?\","
                + "\"proposal\":{\"intentType\":\"DRAFT_MESSAGE\",\"targetLabel\":\"Mom\","
                + "\"parameters\":{\"channel\":\"sms\",\"messageBody\":\"Reached home\"},"
                + "\"confidence\":0.9,\"requiresUserConfirmation\":true}}";

        AssistantOrchestrator orchestrator = new AssistantOrchestrator(
                historyStore,
                new AssistantReasoningEngine(runtime),
                InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB),
                new ActionValidator(bridge, new ContactResolver(bridge)),
                confirmationManager,
                executor);
        orchestrator.setActiveModel(new ModelDescriptor("qwen", "1", "/m.gguf", "gguf", true));

        AssistantChatController controller = new AssistantChatController(
                new NoOpAssistantEntryPoint("test"), historyStore, orchestrator);
        controller.restoreOrCreateConversation(null, 1000L);
        controller.submitMessage("Text Mom Reached home", null, 2000L);

        assertNotNull(controller.getPendingAction());
        assertEquals("Reached home", controller.getPendingAction().validatedParameters.get("messageBody"));

        ActionExecutionResult ok = controller.confirmPendingAction(2500L);
        assertTrue(ok.executed);
        assertEquals("Reached home", bridge.lastSmsBody);
        assertNull(controller.getPendingAction());

        // Duplicate confirm after execution fails safely
        ActionExecutionResult dup = controller.confirmPendingAction(2600L);
        assertFalse(dup.executed);

        // Cancel flow
        controller.submitMessage("Text Mom again", null, 3000L);
        assertNotNull(controller.getPendingAction());
        assertTrue(controller.cancelPendingAction());
        assertNull(controller.getPendingAction());
        assertEquals(ActionExecutionResult.Outcome.CANCELLED, controller.getLastExecutionResult().outcome);
    }

    @Test
    public void navigationRouterAllowlistsOnlyMainTabs() {
        assertTrue(AssistantNavigationRouter.isMainTab(R.id.nav_music));
        assertTrue(AssistantNavigationRouter.isMainTab(R.id.nav_alarms));
        assertTrue(AssistantNavigationRouter.isMainTab(R.id.nav_gallery));
        assertTrue(AssistantNavigationRouter.isMainTab(R.id.nav_settings));
        assertFalse(AssistantNavigationRouter.isMainTab(R.id.nav_assistant));
        assertFalse(AssistantNavigationRouter.isMainTab(999999));
    }

    @Test
    public void syntheticDebugPendingActionUsesRealConfirmationManager() {
        AssistantOrchestrator orchestrator = new AssistantOrchestrator(
                historyStore,
                new AssistantReasoningEngine(new UnavailableLocalLlmRuntime()),
                InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB),
                new ActionValidator(bridge, new ContactResolver(bridge)),
                confirmationManager,
                executor);
        AssistantChatController controller = new AssistantChatController(
                new NoOpAssistantEntryPoint("test"), historyStore, orchestrator);

        Map<String, String> params = new LinkedHashMap<>();
        params.put("zezScreen", "ALARMS");
        com.zez.manager.assistant.actions.ValidatedAction synthetic =
                new com.zez.manager.assistant.actions.ValidatedAction(
                        com.zez.manager.assistant.actions.ActionType.ZEZ_NAVIGATE,
                        com.zez.manager.assistant.actions.ConfirmationTier.SENSITIVE_EXPLICIT_CONFIRM,
                        "Alarms (Debug Synthetic Test)",
                        params,
                        1000L,
                        120_000L);

        controller.presentSyntheticPendingActionForDebug(synthetic);
        assertNotNull(controller.getPendingAction());
        ActionExecutionResult ok = controller.confirmPendingAction(1500L);
        assertTrue(ok.executed);
        assertNull(controller.getPendingAction());

        // Duplicate confirm fails
        assertFalse(controller.confirmPendingAction(1600L).executed);
    }

    private static final class FakePlatformBridge implements ActionPlatformBridge {
        final List<ContactCandidate> contacts = new ArrayList<>();
        String lastSmsBody;

        @Override public boolean hasPermission(String permission) { return true; }
        @Override public int getAndroidSdkInt() { return 34; }
        @Override public String resolveLaunchablePackageByAppName(String appName) { return null; }
        @Override public List<ContactCandidate> searchContactsByName(String nameQuery) { return contacts; }
        @Override public boolean isPackageInstalled(String packageName) { return true; }
        @Override public boolean launchApp(String packageName) { return true; }
        @Override public boolean navigateZezScreen(String screenKey) { return true; }
        @Override public boolean openDialer(String phoneNumber) { return true; }
        @Override public boolean openSmsDraft(String phoneNumber, String messageBody) { lastSmsBody = messageBody; return true; }
        @Override public boolean openWhatsAppDraft(String phoneNumber, String messageBody) { return true; }
        @Override public boolean openAndroidSettings(String settingsKey) { return true; }
        @Override public boolean createZezAlarm(int hour, int minute, String label) { return true; }
    }

    private static final class FakeRuntime implements LocalLlmRuntime {
        String nextRawOutput;
        RuntimeStatus status = RuntimeStatus.UNLOADED;

        @Override public boolean isEngineReady() { return status == RuntimeStatus.READY; }
        @Override public String getEngineId() { return "fake"; }
        @Override public RuntimeStatus getStatus() { return status; }
        @Override public boolean isModelAvailable(ModelDescriptor model) { return true; }
        @Override public boolean loadModel(ModelDescriptor model, InferenceConfig config) { status = RuntimeStatus.READY; return true; }
        @Override public RuntimeInferenceResult generate(String s, List<AssistantMessage> c, String u, InferenceConfig cfg, CancellationToken ct, LlmInferenceListener l) {
            return RuntimeInferenceResult.ok(nextRawOutput);
        }
        @Override public void unloadModel() { status = RuntimeStatus.UNLOADED; }
        @Override public void onMemoryPressure(int trimLevel) { unloadModel(); }
    }

    private static final class InMemoryHistoryBackend implements HistoryStorageBackend {
        private final Map<String, AssistantConversation> convs = new LinkedHashMap<>();
        private final Map<String, List<AssistantMessage>> msgs = new LinkedHashMap<>();

        @Override public boolean insertConversation(AssistantConversation c) { convs.put(c.conversationId, c); msgs.put(c.conversationId, new ArrayList<>()); return true; }
        @Override public AssistantConversation getConversation(String id) { return convs.get(id); }
        @Override public List<AssistantConversation> listConversations() { return new ArrayList<>(convs.values()); }
        @Override public boolean updateConversationLastActivity(String id, long ts) { return true; }
        @Override public boolean deleteConversation(String id) { return true; }
        @Override public long nextSequenceNumber(String id) { return msgs.get(id).size() + 1L; }
        @Override public boolean insertMessage(AssistantMessage m) { msgs.get(m.conversationId).add(m); return true; }
        @Override public List<AssistantMessage> getMessages(String id) { return new ArrayList<>(msgs.get(id)); }
        @Override public boolean deleteMessage(String id) { return false; }
        @Override public int pruneBefore(long cutoffMs) { return 0; }
    }
}
