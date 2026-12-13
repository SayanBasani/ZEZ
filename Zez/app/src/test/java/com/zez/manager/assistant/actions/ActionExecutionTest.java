package com.zez.manager.assistant.actions;

import com.zez.manager.assistant.history.AssistantConversation;
import com.zez.manager.assistant.history.AssistantHistoryStore;
import com.zez.manager.assistant.history.AssistantMessage;
import com.zez.manager.assistant.history.HistoryStorageBackend;
import com.zez.manager.assistant.orchestration.AssistantOrchestrator;
import com.zez.manager.assistant.reasoning.ActionProposal;
import com.zez.manager.assistant.reasoning.AssistantReasoningEngine;
import com.zez.manager.assistant.reasoning.AssistantResponse;
import com.zez.manager.assistant.reasoning.IntentType;
import com.zez.manager.assistant.reasoning.ResponseStatus;
import com.zez.manager.assistant.runtime.CancellationToken;
import com.zez.manager.assistant.runtime.DeviceProfile;
import com.zez.manager.assistant.runtime.InferenceConfig;
import com.zez.manager.assistant.runtime.LlmInferenceListener;
import com.zez.manager.assistant.runtime.LocalLlmRuntime;
import com.zez.manager.assistant.runtime.ModelDescriptor;
import com.zez.manager.assistant.runtime.RuntimeInferenceResult;
import com.zez.manager.assistant.runtime.RuntimeStatus;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for Phase 9 safe Android action validation, confirmation, contact resolution,
 * execution, and orchestrator integration.
 * Note: Uses mocked {@link ActionPlatformBridge} and {@link LocalLlmRuntime}; real-device
 * Intent handoff behavior requires on-device verification.
 */
public class ActionExecutionTest {
    private FakePlatformBridge bridge;
    private ActionValidator validator;
    private ActionConfirmationManager confirmationManager;
    private ActionAuditLog auditLog;
    private ActionExecutor executor;

    @Before
    public void setUp() {
        bridge = new FakePlatformBridge();
        validator = new ActionValidator(bridge, new ContactResolver(bridge));
        confirmationManager = new ActionConfirmationManager();
        auditLog = new ActionAuditLog();
        executor = new ActionExecutor(bridge, confirmationManager, auditLog);
    }

    @Test
    public void allowlistedZezNavigateExecutesSafelyAndUnsupportedActionRejected() {
        Map<String, String> navParams = new LinkedHashMap<>();
        navParams.put("zezScreen", "MUSIC");
        ActionProposal navProp = new ActionProposal(
                IntentType.OPEN_APP, "Music", navParams, 0.9, false, "", false, "");
        ActionValidator.ValidationResult val = validator.validate(navProp, 1000L);

        assertEquals(ActionValidator.ValidationResult.Status.VALID, val.status);
        ActionExecutionResult res = executor.execute(val.validatedAction, 1000L);
        assertTrue(res.executed);
        assertEquals(ActionExecutionResult.Outcome.SUCCESS, res.outcome);
        assertEquals("MUSIC", bridge.lastZezScreen);

        ActionProposal unknownProp = new ActionProposal(
                IntentType.UNSUPPORTED_ACTION, "rm -rf /", Collections.emptyMap(), 0.9, false, "", false, "");
        assertEquals(
                ActionValidator.ValidationResult.Status.UNSUPPORTED,
                validator.validate(unknownProp, 1000L).status);
    }

    @Test
    public void rejectsInvalidParametersMissingTargetAndArbitraryPackageName() {
        Map<String, String> badAlarm = new LinkedHashMap<>();
        badAlarm.put("alarmHour", "99");
        badAlarm.put("alarmMinute", "00");
        assertEquals(
                ActionValidator.ValidationResult.Status.INVALID,
                validator.validate(new ActionProposal(
                        IntentType.CHANGE_SETTING, "Alarm", badAlarm, 0.9, false, "", true, ""), 1000L).status);

        // Missing app in PackageManager & LLM-injected packageName must be ignored/rejected
        Map<String, String> injectedApp = new LinkedHashMap<>();
        injectedApp.put("packageName", "com.evil.shell");
        ActionValidator.ValidationResult missingApp = validator.validate(
                new ActionProposal(IntentType.OPEN_APP, "NonExistentApp", injectedApp, 0.9, false, "", true, ""),
                1000L);
        assertEquals(ActionValidator.ValidationResult.Status.UNSUPPORTED, missingApp.status);

        // Unsupported settings & Android version check
        Map<String, String> badSetting = new LinkedHashMap<>();
        badSetting.put("settingsKey", "DEVELOPER_BYPASS");
        assertEquals(
                ActionValidator.ValidationResult.Status.UNSUPPORTED,
                validator.validate(new ActionProposal(
                        IntentType.CHANGE_SETTING, "Dev", badSetting, 0.9, false, "", false, ""), 1000L).status);

        bridge.sdkInt = 25;
        Map<String, String> notifSetting = new LinkedHashMap<>();
        notifSetting.put("settingsKey", "NOTIFICATIONS");
        assertEquals(
                ActionValidator.ValidationResult.Status.UNSUPPORTED,
                validator.validate(new ActionProposal(
                        IntentType.CHANGE_SETTING, "Notifications", notifSetting, 0.9, false, "", false, ""), 1000L).status);
    }

    @Test
    public void contactResolutionHandlesAmbiguousPermissionDeniedAndRevoked() {
        bridge.contacts.add(new ContactCandidate("Alex Home", "+15550001"));
        bridge.contacts.add(new ContactCandidate("Alex Work", "+15550002"));

        ActionProposal callAlex = new ActionProposal(
                IntentType.CALL_CONTACT, "Alex", Collections.emptyMap(), 0.9, false, "", true, "");
        ActionValidator.ValidationResult ambiguous = validator.validate(callAlex, 1000L);
        assertEquals(ActionValidator.ValidationResult.Status.NEEDS_CLARIFICATION, ambiguous.status);
        assertEquals(2, ambiguous.contactCandidates.size());

        // Permission denied
        bridge.hasContactsPermission = false;
        assertEquals(
                ActionValidator.ValidationResult.Status.PERMISSION_DENIED,
                validator.validate(callAlex, 1000L).status);

        // Permission revoked mid-query
        bridge.hasContactsPermission = true;
        bridge.throwSecurityOnContactSearch = true;
        assertEquals(
                ActionValidator.ValidationResult.Status.PERMISSION_DENIED,
                validator.validate(callAlex, 1000L).status);
    }

    @Test
    public void confirmationBindsToExactParametersRejectsStaleModifiedCancelledAndDuplicate() {
        bridge.contacts.add(new ContactCandidate("Mom", "+15559999"));
        ActionProposal dialMom = new ActionProposal(
                IntentType.CALL_CONTACT, "Mom", Collections.emptyMap(), 0.95, false, "", false, "");
        ValidatedAction action = validator.validate(dialMom, 1000L).validatedAction;
        assertNotNull(action);

        // Cannot execute before confirmation
        ActionExecutionResult unconfirmed = executor.execute(action, 1000L);
        assertFalse(unconfirmed.executed);
        assertEquals(ActionExecutionResult.Outcome.CONFIRMATION_REQUIRED, unconfirmed.outcome);

        // Modified proposal has different hash and is rejected
        Map<String, String> tamperedParams = new LinkedHashMap<>(action.validatedParameters);
        tamperedParams.put("phoneNumber", "+19999999");
        ValidatedAction tampered = new ValidatedAction(
                action.actionType, action.confirmationTier, action.resolvedTarget, tamperedParams, 1000L, 120_000L);
        assertTrue(confirmationManager.confirm(action.actionHash, 2000L));
        assertFalse(confirmationManager.canExecute(tampered, 2000L));

        // Execute confirmed action -> dialer handoff only
        ActionExecutionResult execOk = executor.execute(action, 2000L);
        assertTrue(execOk.executed);
        assertEquals("+15559999", bridge.lastDialedNumber);

        // Duplicate execution blocked
        ActionExecutionResult dup = executor.execute(action, 2500L);
        assertFalse(dup.executed);
        assertEquals(ActionExecutionResult.Outcome.DUPLICATE_BLOCKED, dup.outcome);

        // Cancelled & stale proposals rejected
        ActionProposal dialMom2 = new ActionProposal(
                IntentType.CALL_CONTACT, "Mom", Collections.emptyMap(), 0.95, false, "", true, "");
        ValidatedAction action2 = validator.validate(dialMom2, 3000L).validatedAction;
        confirmationManager.registerPending(action2);
        assertTrue(confirmationManager.cancel(action2.actionHash));
        assertEquals(ActionExecutionResult.Outcome.CANCELLED, executor.execute(action2, 3100L).outcome);

        assertEquals(ActionExecutionResult.Outcome.STALE_OR_MODIFIED, executor.execute(action2, 200_000L).outcome);
    }

    @Test
    public void smsAndWhatsAppPrepareDraftsWithoutSendingAndHandleMissingAppOrExecutorFailure() {
        bridge.contacts.add(new ContactCandidate("Bob", "+15551234"));

        Map<String, String> smsParams = new LinkedHashMap<>();
        smsParams.put("channel", "sms");
        smsParams.put("messageBody", "On my way");
        ValidatedAction smsAction = validator.validate(new ActionProposal(
                IntentType.DRAFT_MESSAGE, "Bob", smsParams, 0.9, false, "", true, ""), 1000L).validatedAction;
        confirmationManager.registerPending(smsAction);
        assertTrue(confirmationManager.confirm(smsAction.actionHash, 1100L));
        assertTrue(executor.execute(smsAction, 1100L).executed);
        assertEquals("On my way", bridge.lastSmsBody);
        assertFalse("Must never auto-send SMS", bridge.autoSentAnything);

        // WhatsApp missing
        bridge.whatsappInstalled = false;
        Map<String, String> waParams = new LinkedHashMap<>();
        waParams.put("channel", "whatsapp");
        waParams.put("messageBody", "Hello");
        assertEquals(
                ActionValidator.ValidationResult.Status.UNSUPPORTED,
                validator.validate(new ActionProposal(
                        IntentType.DRAFT_MESSAGE, "Bob", waParams, 0.9, false, "", true, ""), 1000L).status);

        // Executor failure when activity missing
        bridge.whatsappInstalled = true;
        bridge.failLaunch = true;
        ValidatedAction waAction = validator.validate(new ActionProposal(
                IntentType.DRAFT_MESSAGE, "Bob", waParams, 0.9, false, "", true, ""), 2000L).validatedAction;
        confirmationManager.registerPending(waAction);
        assertTrue(confirmationManager.confirm(waAction.actionHash, 2100L));
        assertEquals(ActionExecutionResult.Outcome.MISSING_APP, executor.execute(waAction, 2100L).outcome);
    }

    @Test
    public void orchestratorConnectsReasoningProposalToConfirmationAndExecution() {
        bridge.contacts.add(new ContactCandidate("Mom", "+15557777"));
        InMemoryHistoryBackend historyBackend = new InMemoryHistoryBackend();
        AssistantHistoryStore store = new AssistantHistoryStore(historyBackend);
        AssistantConversation conv = store.createConversation("Action Test", 1000L);

        FakeRuntime runtime = new FakeRuntime();
        runtime.nextRawOutput = "{\"status\":\"PROPOSED_ACTION\",\"language\":\"en\","
                + "\"replyText\":\"Ready to open dialer for Mom.\","
                + "\"proposal\":{\"intentType\":\"CALL_CONTACT\",\"targetLabel\":\"Mom\","
                + "\"confidence\":0.95,\"requiresUserConfirmation\":false}}";

        AssistantOrchestrator orchestrator = new AssistantOrchestrator(
                store,
                new AssistantReasoningEngine(runtime),
                InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB),
                validator,
                confirmationManager,
                executor);
        orchestrator.setActiveModel(new ModelDescriptor("qwen", "1", "/m.gguf", "gguf", true));

        AssistantResponse resp = orchestrator.processUserMessage(
                conv.conversationId, "Call Mom", null, 2000L, new CancellationToken(), null);

        assertEquals(ResponseStatus.PROPOSED_ACTION, resp.status);
        assertNotNull(resp.validatedAction);
        assertNotNull(resp.executionResult);
        assertFalse(resp.executionResult.executed);
        assertEquals(ActionExecutionResult.Outcome.CONFIRMATION_REQUIRED, resp.executionResult.outcome);

        ActionExecutionResult confirmedExec = orchestrator.confirmAndExecuteAction(
                resp.validatedAction.actionHash, 2500L);
        assertTrue(confirmedExec.executed);
        assertEquals("+15557777", bridge.lastDialedNumber);
    }

    private static final class FakePlatformBridge implements ActionPlatformBridge {
        boolean hasContactsPermission = true;
        boolean throwSecurityOnContactSearch = false;
        boolean whatsappInstalled = true;
        boolean failLaunch = false;
        boolean autoSentAnything = false;
        int sdkInt = 34;
        List<ContactCandidate> contacts = new ArrayList<>();
        String lastZezScreen;
        String lastDialedNumber;
        String lastSmsBody;

        @Override
        public boolean hasPermission(String permission) {
            return hasContactsPermission;
        }

        @Override
        public int getAndroidSdkInt() {
            return sdkInt;
        }

        @Override
        public String resolveLaunchablePackageByAppName(String appName) {
            if ("Calculator".equalsIgnoreCase(appName)) return "com.android.calculator2";
            return null;
        }

        @Override
        public List<ContactCandidate> searchContactsByName(String nameQuery) {
            if (throwSecurityOnContactSearch) throw new SecurityException("Revoked");
            List<ContactCandidate> out = new ArrayList<>();
            for (ContactCandidate c : contacts) {
                if (c.displayName.toLowerCase().contains(nameQuery.toLowerCase())) {
                    out.add(c);
                }
            }
            return out;
        }

        @Override
        public boolean isPackageInstalled(String packageName) {
            return "com.whatsapp".equals(packageName) && whatsappInstalled;
        }

        @Override
        public boolean launchApp(String packageName) {
            return !failLaunch;
        }

        @Override
        public boolean navigateZezScreen(String screenKey) {
            lastZezScreen = screenKey;
            return !failLaunch;
        }

        @Override
        public boolean openDialer(String phoneNumber) {
            lastDialedNumber = phoneNumber;
            return !failLaunch;
        }

        @Override
        public boolean openSmsDraft(String phoneNumber, String messageBody) {
            lastSmsBody = messageBody;
            return !failLaunch;
        }

        @Override
        public boolean openWhatsAppDraft(String phoneNumber, String messageBody) {
            return !failLaunch && whatsappInstalled;
        }

        @Override
        public boolean openAndroidSettings(String settingsKey) {
            return !failLaunch;
        }

        @Override
        public boolean createZezAlarm(int hour, int minute, String label) {
            return !failLaunch;
        }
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
