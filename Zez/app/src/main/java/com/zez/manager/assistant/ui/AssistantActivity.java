package com.zez.manager.assistant.ui;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.zez.manager.R;
import com.zez.manager.assistant.accessibility.AccessibilityContextProvider;
import com.zez.manager.assistant.actions.ActionExecutionResult;
import com.zez.manager.assistant.actions.ActionType;
import com.zez.manager.assistant.actions.ConfirmationTier;
import com.zez.manager.assistant.actions.ValidatedAction;
import com.zez.manager.assistant.api.AssistantModule;
import com.zez.manager.assistant.history.AssistantConversation;
import com.zez.manager.assistant.reasoning.AssistantResponse;
import com.zez.manager.assistant.screen.AndroidScreenCaptureBridge;
import com.zez.manager.assistant.screen.ScreenCaptureCoordinator;
import com.zez.manager.assistant.screen.ScreenCaptureState;
import com.zez.manager.theme.ThemeManager;
import com.zez.manager.util.PreferencesHelper;

import java.text.DateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Isolated native Android chat, screen-understanding consent, and action-confirmation screen.
 */
public class AssistantActivity extends AppCompatActivity {
    private static final String STATE_CONVERSATION_ID = "state_assistant_conv_id";
    private static final String STATE_DRAFT_INPUT = "state_assistant_draft_input";

    private AssistantChatController controller;
    private AssistantChatAdapter adapter;
    private ScreenCaptureCoordinator screenCoordinator;
    private AndroidScreenCaptureBridge screenBridge;
    private AccessibilityContextProvider accessibilityProvider;
    private ActivityResultLauncher<Intent> screenConsentLauncher;
    private final ExecutorService backgroundExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private RecyclerView rvMessages;
    private LinearLayout layoutEmpty;
    private TextView tvStatus;
    private TextView tvScreenStatus;
    private Button btnScreenStop;
    private LinearLayout cardConfirmation;
    private TextView tvConfirmCategory;
    private TextView tvConfirmDetails;
    private Button btnConfirmExecute;
    private Button btnConfirmCancel;
    private TextView tvFeedback;
    private EditText etInput;
    private Button btnSend;

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        float fontScale = PreferencesHelper.getFontScale(newBase);
        android.content.res.Configuration config =
                new android.content.res.Configuration(newBase.getResources().getConfiguration());
        config.fontScale = fontScale;
        super.attachBaseContext(newBase.createConfigurationContext(config));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_assistant);

        controller = new AssistantChatController(
                AssistantModule.getEntryPoint(),
                AssistantModule.getHistoryStore(),
                AssistantModule.getOrchestrator());
        screenCoordinator = AssistantModule.getScreenCaptureCoordinator();
        screenBridge = AssistantModule.getScreenCaptureBridge();
        accessibilityProvider = AssistantModule.getAccessibilityContextProvider();

        screenConsentLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (screenCoordinator != null) {
                        boolean granted = result.getResultCode() == Activity.RESULT_OK && result.getData() != null;
                        screenCoordinator.onConsentResult(
                                granted, result.getResultCode(), result.getData(), System.currentTimeMillis());
                        renderState();
                        mainHandler.postDelayed(this::renderState, 500);
                    }
                });

        bindViews();

        String savedConvId = savedInstanceState != null
                ? savedInstanceState.getString(STATE_CONVERSATION_ID)
                : null;
        controller.restoreOrCreateConversation(savedConvId, System.currentTimeMillis());

        if (savedInstanceState != null) {
            String draft = savedInstanceState.getString(STATE_DRAFT_INPUT, "");
            if (!draft.isEmpty()) {
                etInput.setText(draft);
                etInput.setSelection(draft.length());
            }
        }

        renderState();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (controller != null && controller.getCurrentConversationId() != null) {
            outState.putString(STATE_CONVERSATION_ID, controller.getCurrentConversationId());
        }
        if (etInput != null && etInput.getText() != null) {
            outState.putString(STATE_DRAFT_INPUT, etInput.getText().toString());
        }
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && screenCoordinator != null) {
            screenCoordinator.onLifecycleTerminated();
        }
        backgroundExecutor.shutdownNow();
        super.onDestroy();
    }

    private void bindViews() {
        rvMessages = findViewById(R.id.rv_assistant_messages);
        layoutEmpty = findViewById(R.id.layout_assistant_empty);
        tvStatus = findViewById(R.id.tv_assistant_status);
        tvScreenStatus = findViewById(R.id.tv_screen_status);
        btnScreenStop = findViewById(R.id.btn_assistant_screen_stop);
        cardConfirmation = findViewById(R.id.card_action_confirmation);
        tvConfirmCategory = findViewById(R.id.tv_confirm_category);
        tvConfirmDetails = findViewById(R.id.tv_confirm_details);
        btnConfirmExecute = findViewById(R.id.btn_confirm_execute);
        btnConfirmCancel = findViewById(R.id.btn_confirm_cancel);
        tvFeedback = findViewById(R.id.tv_assistant_feedback);
        etInput = findViewById(R.id.et_assistant_input);
        btnSend = findViewById(R.id.btn_assistant_send);

        adapter = new AssistantChatAdapter();
        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        rvMessages.setLayoutManager(lm);
        rvMessages.setAdapter(adapter);

        findViewById(R.id.btn_assistant_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_assistant_new_chat).setOnClickListener(v -> {
            controller.startNewConversation(System.currentTimeMillis());
            etInput.setText("");
            renderState();
        });
        findViewById(R.id.btn_assistant_history).setOnClickListener(v -> showHistoryDialog());
        findViewById(R.id.btn_assistant_screen).setOnClickListener(v -> showScreenConsentDialog());
        btnScreenStop.setOnClickListener(v -> {
            if (screenCoordinator != null) {
                screenCoordinator.stopCapture();
                renderState();
            }
        });

        if (isDebuggableBuild()) {
            findViewById(R.id.tv_assistant_title).setOnLongClickListener(v -> {
                triggerDebugSyntheticConfirmation();
                return true;
            });
        }

        btnSend.setOnClickListener(v -> {
            if (controller.isProcessing()) {
                controller.cancelActiveRequest();
                renderState();
            } else {
                submitCurrentInput();
            }
        });

        btnConfirmExecute.setOnClickListener(v -> {
            btnConfirmExecute.setEnabled(false);
            controller.confirmPendingAction(System.currentTimeMillis());
            renderState();
        });

        btnConfirmCancel.setOnClickListener(v -> {
            controller.cancelPendingAction();
            renderState();
        });
    }

    private void submitCurrentInput() {
        String text = etInput.getText() != null ? etInput.getText().toString() : "";
        if (!controller.canSubmit(text)) {
            return;
        }
        btnSend.setText("Cancel");
        tvStatus.setText("Processing locally...");
        backgroundExecutor.execute(() -> {
            AssistantResponse resp = controller.submitMessage(text, null, System.currentTimeMillis());
            mainHandler.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    if (resp != null && !resp.fromFallback) {
                        etInput.setText("");
                    }
                    renderState();
                }
            });
        });
    }

    private void showHistoryDialog() {
        List<AssistantConversation> list = controller.listConversations();
        if (list.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Conversation History")
                    .setMessage("No local conversations saved yet.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        String[] labels = new String[list.size()];
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        for (int i = 0; i < list.size(); i++) {
            AssistantConversation c = list.get(i);
            labels[i] = c.title + " (" + df.format(new Date(c.lastActivityAtMs)) + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle("Local Conversations (30-day retention)")
                .setItems(labels, (d, which) -> {
                    controller.loadConversation(list.get(which).conversationId);
                    renderState();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showScreenConsentDialog() {
        String accStatus = accessibilityProvider != null
                ? accessibilityProvider.getAccessibilityState().name()
                : "UNAVAILABLE";
        new AlertDialog.Builder(this)
                .setTitle("Consent-Based Screen Understanding")
                .setMessage("ZEZ will ask Android for one-time screen capture consent.\n\n"
                        + "• Captures one temporary in-memory frame only.\n"
                        + "• Passwords, sensitive fields, and FLAG_SECURE windows are excluded.\n"
                        + "• No screenshots are saved or uploaded.\n"
                        + "• Optional Accessibility status: " + accStatus + "\n"
                        + "• Note: Local AI interpretation is unavailable until a model is installed.")
                .setPositiveButton("Continue", (d, w) -> {
                    if (screenCoordinator != null && screenBridge != null && screenCoordinator.beginConsentRequest()) {
                        Intent consentIntent = screenBridge.createConsentIntent();
                        if (consentIntent != null) {
                            screenConsentLauncher.launch(consentIntent);
                        } else {
                            renderState();
                        }
                    } else {
                        renderState();
                    }
                })
                .setNeutralButton("Accessibility Settings", (d, w) -> {
                    if (accessibilityProvider != null) {
                        accessibilityProvider.openAccessibilitySettings();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private boolean isDebuggableBuild() {
        return (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    private void triggerDebugSyntheticConfirmation() {
        if (!isDebuggableBuild()) return;
        Map<String, String> params = new LinkedHashMap<>();
        params.put("zezScreen", "ALARMS");
        ValidatedAction synthetic = new ValidatedAction(
                ActionType.ZEZ_NAVIGATE,
                ConfirmationTier.SENSITIVE_EXPLICIT_CONFIRM,
                "Alarms (Debug Synthetic Test)",
                params,
                System.currentTimeMillis(),
                120_000L);
        controller.presentSyntheticPendingActionForDebug(synthetic);
        renderState();
    }

    private void renderState() {
        tvStatus.setText(controller.getRuntimeStatusBannerText());
        if (screenCoordinator != null) {
            ScreenCaptureState sState = screenCoordinator.getState();
            tvScreenStatus.setText(sState.name() + " · " + screenCoordinator.getStatusMessage());
            btnScreenStop.setVisibility(
                    sState == ScreenCaptureState.CAPTURE_IN_PROGRESS || sState == ScreenCaptureState.CAPTURE_COMPLETED
                            ? View.VISIBLE
                            : View.GONE);
        }
        btnSend.setText(controller.isProcessing() ? "Cancel" : "Send");

        List<AssistantChatController.ChatUiMessage> msgs = controller.getVisibleMessages();
        adapter.setMessages(msgs);
        boolean empty = msgs.isEmpty();
        layoutEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        rvMessages.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (!empty) {
            rvMessages.scrollToPosition(msgs.size() - 1);
        }

        ValidatedAction pending = controller.getPendingAction();
        if (pending != null) {
            cardConfirmation.setVisibility(View.VISIBLE);
            btnConfirmExecute.setEnabled(true);
            tvConfirmCategory.setText(pending.confirmationTier.name() + " · " + pending.actionType.name());
            tvConfirmDetails.setText(formatActionDetails(pending));
        } else {
            cardConfirmation.setVisibility(View.GONE);
        }

        ActionExecutionResult execResult = controller.getLastExecutionResult();
        if (execResult != null && pending == null) {
            tvFeedback.setVisibility(View.VISIBLE);
            tvFeedback.setText((execResult.executed ? "Success: " : "Notice: ") + execResult.message);
        } else {
            tvFeedback.setVisibility(View.GONE);
        }
    }

    private static String formatActionDetails(ValidatedAction action) {
        Map<String, String> p = action.validatedParameters;
        StringBuilder sb = new StringBuilder();
        sb.append("Target: ").append(action.resolvedTarget);
        if (action.actionType == ActionType.DIAL_CONTACT) {
            sb.append("\nNumber: ").append(p.get("phoneNumber"));
        } else if (action.actionType == ActionType.DRAFT_SMS || action.actionType == ActionType.DRAFT_WHATSAPP) {
            sb.append("\nNumber: ").append(p.get("phoneNumber"));
            sb.append("\nDraft: ").append(p.get("messageBody"));
        } else if (action.actionType == ActionType.CREATE_ALARM) {
            sb.append("\nLabel: ").append(p.get("alarmLabel"));
        } else if (action.actionType == ActionType.OPEN_APP) {
            sb.append("\nPackage: ").append(p.get("resolvedPackage"));
        }
        return sb.toString();
    }
}
