package com.zez.manager.assistant.orchestration;

import com.zez.manager.assistant.history.AssistantConversation;
import com.zez.manager.assistant.history.AssistantHistoryStore;
import com.zez.manager.assistant.history.AssistantMessage;
import com.zez.manager.assistant.history.HistoryStorageBackend;
import com.zez.manager.assistant.reasoning.AssistantLanguage;
import com.zez.manager.assistant.reasoning.AssistantReasoningEngine;
import com.zez.manager.assistant.reasoning.AssistantResponse;
import com.zez.manager.assistant.reasoning.IntentType;
import com.zez.manager.assistant.reasoning.PromptBuilder;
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
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link AssistantOrchestrator}, {@link AssistantReasoningEngine},
 * {@link PromptBuilder}, and fake/mock {@link LocalLlmRuntime} lifecycles.
 * Note: Mocked runtime tests validate orchestration contracts, not real on-device LLM inference.
 */
public class AssistantOrchestratorTest {

    private AssistantHistoryStore historyStore;
    private AssistantConversation conversation;
    private ModelDescriptor validModel;

    @Before
    public void setUp() {
        historyStore = new AssistantHistoryStore(new InMemoryBackend());
        conversation = historyStore.createConversation("Test Chat", 1000L);
        validModel = new ModelDescriptor("qwen2.5-0.5b", "1.0", "/app/models/qwen.gguf", "gguf", true);
    }

    @Test
    public void returnsRuntimeUnavailableWhenNoNativeRuntimeInstalled() {
        AssistantReasoningEngine engine = new AssistantReasoningEngine(new UnavailableLocalLlmRuntime());
        AssistantOrchestrator orchestrator = new AssistantOrchestrator(
                historyStore,
                engine,
                InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB));

        AssistantResponse resp = orchestrator.processUserMessage(
                conversation.conversationId,
                "Hello ZEZ",
                null,
                2000L,
                new CancellationToken(),
                null);

        assertEquals(ResponseStatus.RUNTIME_UNAVAILABLE, resp.status);
        assertTrue(resp.fromFallback);
        assertEquals(1, historyStore.getMessages(conversation.conversationId).size());
    }

    @Test
    public void handlesModelLoadFailureAndInferenceFailureSafely() {
        FakeRuntime loadFailRuntime = new FakeRuntime();
        loadFailRuntime.loadSucceeds = false;
        AssistantOrchestrator orch1 = new AssistantOrchestrator(
                historyStore,
                new AssistantReasoningEngine(loadFailRuntime),
                InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB));
        orch1.setActiveModel(validModel);

        AssistantResponse loadFailResp = orch1.processUserMessage(
                conversation.conversationId, "Hi", null, 2000L, null, null);
        assertEquals(ResponseStatus.RECOVERABLE_ERROR, loadFailResp.status);

        FakeRuntime inferFailRuntime = new FakeRuntime();
        inferFailRuntime.throwOnGenerate = true;
        AssistantOrchestrator orch2 = new AssistantOrchestrator(
                historyStore,
                new AssistantReasoningEngine(inferFailRuntime),
                InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB));
        orch2.setActiveModel(validModel);

        AssistantResponse inferFailResp = orch2.processUserMessage(
                conversation.conversationId, "Hi again", null, 3000L, null, null);
        assertEquals(ResponseStatus.RECOVERABLE_ERROR, inferFailResp.status);
    }

    @Test
    public void handlesCancellationAndDoesNotPersistAssistantReply() {
        FakeRuntime runtime = new FakeRuntime();
        AssistantOrchestrator orchestrator = new AssistantOrchestrator(
                historyStore,
                new AssistantReasoningEngine(runtime),
                InferenceConfig.forDeviceProfile(DeviceProfile.ENTRY_6GB));
        orchestrator.setActiveModel(validModel);

        CancellationToken token = new CancellationToken();
        token.cancel();

        AssistantResponse resp = orchestrator.processUserMessage(
                conversation.conversationId, "Cancel me", null, 2000L, token, null);

        assertEquals(ResponseStatus.CANCELLED, resp.status);
        assertEquals(0, runtime.generateCalls);
        assertEquals(0, historyStore.getMessages(conversation.conversationId).size());
    }

    @Test
    public void preservesChronologicalOrderTruncatesContextAndPreventsDuplicateUserMessages() {
        historyStore.addMessage(conversation.conversationId, AssistantMessage.ROLE_USER, "First old message", "en", 100L);
        historyStore.addMessage(conversation.conversationId, AssistantMessage.ROLE_ASSISTANT, "First reply", "en", 110L);
        historyStore.addMessage(conversation.conversationId, AssistantMessage.ROLE_USER, "Second recent message", "en", 200L);

        List<AssistantMessage> full = historyStore.getMessages(conversation.conversationId);
        List<AssistantMessage> truncated = PromptBuilder.selectContextWindowWithCharBudget(full, 45);
        assertEquals(1, truncated.size());
        assertEquals("Second recent message", truncated.get(0).content);
        assertEquals("Stored history must not be deleted", 3, historyStore.getMessages(conversation.conversationId).size());

        FakeRuntime runtime = new FakeRuntime();
        runtime.nextRawOutput = "{\"status\":\"CONVERSATION\",\"language\":\"en\",\"replyText\":\"Done\"}";
        AssistantOrchestrator orchestrator = new AssistantOrchestrator(
                historyStore,
                new AssistantReasoningEngine(runtime),
                InferenceConfig.forDeviceProfile(DeviceProfile.ENTRY_6GB));
        orchestrator.setActiveModel(validModel);

        // Retry with exact same trailing user text ("Second recent message")
        orchestrator.processUserMessage(conversation.conversationId, "Second recent message", null, 300L, null, null);
        List<AssistantMessage> after = historyStore.getMessages(conversation.conversationId);
        assertEquals(4, after.size()); // Only assistant reply added; duplicate user message prevented
        assertEquals(AssistantMessage.ROLE_ASSISTANT, after.get(3).role);
    }

    @Test
    public void supportsMultilingualAmbiguousIntentAndFourGbAutoUnloadAndMemoryPressure() {
        FakeRuntime runtime = new FakeRuntime();
        runtime.nextRawOutput = "{\"status\":\"CLARIFICATION\",\"language\":\"bn\",\"replyText\":\"আপনি কাকে কল করতে চান?\","
                + "\"proposal\":{\"intentType\":\"CALL_CONTACT\",\"targetLabel\":\"\","
                + "\"confidence\":0.4,\"clarificationNeeded\":true,\"clarificationPrompt\":\"আপনি কাকে কল করতে চান?\"}}";

        AssistantOrchestrator orchestrator = new AssistantOrchestrator(
                historyStore,
                new AssistantReasoningEngine(runtime),
                InferenceConfig.forDeviceProfile(DeviceProfile.LOW_4GB));
        orchestrator.setActiveModel(validModel);

        AssistantResponse resp = orchestrator.processUserMessage(
                conversation.conversationId,
                "কল করো",
                null,
                2000L,
                null,
                null);

        assertEquals(ResponseStatus.CLARIFICATION, resp.status);
        assertEquals(AssistantLanguage.BENGALI, resp.language);
        assertNotNull(resp.proposal);
        assertEquals(IntentType.CALL_CONTACT, resp.proposal.intentType);
        assertTrue(resp.proposal.clarificationNeeded);
        assertFalse(resp.proposal.executed);
        assertEquals("4 GB profile must unload after turn", 1, runtime.unloadCalls);

        orchestrator.onMemoryPressure(15);
        assertEquals(15, runtime.lastTrimLevel);
    }

    private static final class FakeRuntime implements LocalLlmRuntime {
        RuntimeStatus status = RuntimeStatus.UNLOADED;
        boolean loadSucceeds = true;
        boolean throwOnGenerate = false;
        String nextRawOutput = "{\"status\":\"CONVERSATION\",\"language\":\"en\",\"replyText\":\"OK\"}";
        int generateCalls = 0;
        int unloadCalls = 0;
        int lastTrimLevel = -1;

        @Override
        public boolean isEngineReady() {
            return status == RuntimeStatus.READY;
        }

        @Override
        public String getEngineId() {
            return "fake-test-runtime";
        }

        @Override
        public RuntimeStatus getStatus() {
            return status;
        }

        @Override
        public boolean isModelAvailable(ModelDescriptor model) {
            return model != null && !model.filePath.isEmpty();
        }

        @Override
        public boolean loadModel(ModelDescriptor model, InferenceConfig config) {
            if (!loadSucceeds) {
                status = RuntimeStatus.ERROR;
                return false;
            }
            status = RuntimeStatus.READY;
            return true;
        }

        @Override
        public RuntimeInferenceResult generate(
                String systemPrompt,
                List<AssistantMessage> contextMessages,
                String userPrompt,
                InferenceConfig config,
                CancellationToken cancellationToken,
                LlmInferenceListener streamListener) {
            if (cancellationToken != null && cancellationToken.isCancelled()) {
                return RuntimeInferenceResult.cancelled();
            }
            generateCalls++;
            if (throwOnGenerate) {
                throw new IllegalStateException("Simulated native failure");
            }
            if (streamListener != null) {
                streamListener.onToken(nextRawOutput);
            }
            return RuntimeInferenceResult.ok(nextRawOutput);
        }

        @Override
        public void unloadModel() {
            unloadCalls++;
            status = RuntimeStatus.UNLOADED;
        }

        @Override
        public void onMemoryPressure(int trimLevel) {
            lastTrimLevel = trimLevel;
            unloadModel();
        }
    }

    private static final class InMemoryBackend implements HistoryStorageBackend {
        private final Map<String, AssistantConversation> conversations = new LinkedHashMap<>();
        private final Map<String, List<AssistantMessage>> messages = new LinkedHashMap<>();

        @Override
        public boolean insertConversation(AssistantConversation conversation) {
            conversations.put(conversation.conversationId, conversation);
            messages.put(conversation.conversationId, new ArrayList<>());
            return true;
        }

        @Override
        public AssistantConversation getConversation(String conversationId) {
            return conversations.get(conversationId);
        }

        @Override
        public List<AssistantConversation> listConversations() {
            return new ArrayList<>(conversations.values());
        }

        @Override
        public boolean updateConversationLastActivity(String conversationId, long lastActivityAtMs) {
            AssistantConversation old = conversations.get(conversationId);
            if (old == null) return false;
            conversations.put(conversationId, new AssistantConversation(
                    old.conversationId, old.title, old.createdAtMs, lastActivityAtMs));
            return true;
        }

        @Override
        public boolean deleteConversation(String conversationId) {
            messages.remove(conversationId);
            return conversations.remove(conversationId) != null;
        }

        @Override
        public long nextSequenceNumber(String conversationId) {
            List<AssistantMessage> list = messages.get(conversationId);
            return list == null ? 1L : list.size() + 1L;
        }

        @Override
        public boolean insertMessage(AssistantMessage message) {
            List<AssistantMessage> list = messages.get(message.conversationId);
            if (list == null) return false;
            list.add(message);
            return true;
        }

        @Override
        public List<AssistantMessage> getMessages(String conversationId) {
            List<AssistantMessage> list = messages.get(conversationId);
            return list != null ? new ArrayList<>(list) : new ArrayList<>();
        }

        @Override
        public boolean deleteMessage(String messageId) {
            return false;
        }

        @Override
        public int pruneBefore(long cutoffMs) {
            return 0;
        }
    }
}
