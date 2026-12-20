package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.agent.chat.ui.route.ChatSettingsRoutes;
import ai.mindconnect.agent.chat.ui.route.DictationRoutes;
import ai.mindconnect.agent.chat.ui.route.RunningTurnRoutes;
import ai.mindconnect.agent.chat.ui.route.ChatStreamRoutes;
import ai.mindconnect.agent.chat.ui.route.TurnRoutes;
import ai.mindconnect.agent.chat.ui.route.ChatDirectoryRoutes;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent;
import ai.mindconnect.agent.ui.shared.DirectoryLabel;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.model.UiAction;

import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.SessionId;

/**
 * The chat composer at the bottom of a {@code ChatConversationComponent}: a textarea that stays
 * editable while a turn streams, with Send in the idle state. While a turn runs
 * Send (and Enter) says the message into the turn, which takes it up before the
 * model is asked again; "Send after this turn" (and Alt+Enter, in
 * {@code chat-ui.js}) sends it as the next turn instead, and Stop stands beside
 * them. Branch off is there in both states.
 */
public final class ChatFormComponent implements UiComponent {

    private final SessionId sessionId;
    private final AgentId agentId;
    private final boolean streaming;

    public ChatFormComponent(SessionId sessionId, AgentId agentId, boolean streaming) {
        this.sessionId = sessionId;
        this.agentId = agentId;
        this.streaming = streaming;
    }

    @Override
    public String id() {
        return formId(sessionId);
    }

    public static String formId(SessionId sessionId) {
        return "chat-form-" + sessionId.value();
    }

    @Override
    public ai.mindconnect.ui.model.UiNode render() {
        return streaming ? streamingForm() : idleForm();
    }

    private int documentCount;
    private int imageCount;

    public ChatFormComponent withAttachments(java.util.List<SessionAttachment> attachments) {
        this.imageCount = attachments == null ? 0
                : (int) attachments.stream().filter(SessionAttachment::isImage).count();
        this.documentCount = attachments == null ? 0 : attachments.size() - imageCount;
        return this;
    }

    private java.util.List<SessionAttachment> pendingImages = java.util.List.of();

    /** The images that go with the next message; the idle composer shows them as thumbnails. */
    public ChatFormComponent withPendingImages(java.util.List<SessionAttachment> images) {
        this.pendingImages = images;
        return this;
    }

    private int toolCount;
    private int subAgentCount;

    public ChatFormComponent withAgentCounts(ManagedAgent agent,
                                             java.util.Collection<String> offeredTools) {
        this.toolCount = ToolPickerComponent.onCount(agent, offeredTools);
        this.subAgentCount = agent == null ? 0 : ChatAgent.subAgents(agent).size();
        return this;
    }

    private ChatPlusMenuComponent.Counts counts() {
        return new ChatPlusMenuComponent.Counts(documentCount, imageCount, toolCount, subAgentCount);
    }

    private ai.mindconnect.ui.model.UiNode plusMenu() {
        return ChatPlusMenuComponent.menu(sessionId, counts());
    }

    private String modelLabel = "Model & tools";

    public ChatFormComponent withModelLabel(String llmConfigName) {
        if (llmConfigName != null && !llmConfigName.isBlank()) {
            this.modelLabel = llmConfigName;
        }
        return this;
    }

    private String workingDir;

    private boolean dirChoice = true;

    public ChatFormComponent withDirChoice(boolean allowed) {
        this.dirChoice = allowed;
        return this;
    }

    private String voicePath;

    public ChatFormComponent withVoice(String webSocketPath) {
        this.voicePath = webSocketPath == null || webSocketPath.isBlank() ? null : webSocketPath;
        return this;
    }

    public ChatFormComponent withWorkingDir(String workingDir) {
        this.workingDir = workingDir == null || workingDir.isBlank() ? null : workingDir;
        return this;
    }

    private UiAction dirAction() {
        String label = workingDir == null ? "Directory" : DirectoryLabel.label(workingDir, sessionId);
        return UiAction.secondary("dir", label).icon("folder")
                .onClick(ChatDirectoryRoutes.dialog(sessionId.value()))
                .<UiAction>withCssClass("chat-model-btn");
    }

    public UiPatch.Operation toStreaming(ObjectMapper json) {
        return mergeInto(streamingForm(), json);
    }

    public UiPatch.Operation toIdle(ObjectMapper json) {
        return mergeInto(idleForm(), json);
    }

    private UiPatch.Operation mergeInto(UiForm target, ObjectMapper json) {
        var attributes = new java.util.LinkedHashMap<String, Object>();
        attributes.put("cssClass", target.getCssClass());
        attributes.put("content", trees(target.getContent(), json));
        attributes.put("actions", trees(target.getActions(), json));
        return UiPatch.Operation.merge(id(), attributes);
    }

    private static java.util.List<com.fasterxml.jackson.databind.JsonNode> trees(
            java.util.List<? extends ai.mindconnect.ui.model.UiNode> nodes, ObjectMapper json) {
        if (nodes == null) return java.util.List.of();
        return nodes.stream()
                .map(n -> (com.fasterxml.jackson.databind.JsonNode)
                        json.valueToTree(n))
                .toList();
    }

    public static UiField messageField(String value) {
        return UiField.textarea("message", "Message", value)
                .asEditable().asRequired()
                .placeholder("Ask anything \u2026")
                .submitOnEnter();
    }

    private UiForm idleForm() {
        UiForm form = UiForm.of(id(), null)
                .field(messageField(null))
                .content(plusMenu())
                .action(recordAction());
        if (voicePath != null) {
            form = form.action(voiceAction());
        }
        var countBadge = ChatPlusMenuComponent.fileCount(sessionId, counts());
        if (countBadge != null) {
            form = form.content(countBadge);
        }
        if (!pendingImages.isEmpty()) {
            form = form.content(ChatImagePreviewComponent.strip(sessionId, pendingImages));
        }
        if (dirChoice) {
            form = form.action(dirAction());
        }
        form = form
                .action(forkAsChildAction())
                .action(UiAction.secondary("model", modelLabel).icon("ai")
                        .onClick(ChatSettingsRoutes.settingsDialog(sessionId.value()))
                        .<UiAction>withCssClass("chat-model-btn"))
                .action(UiAction.icon("send", "Send").icon("send")
                        .style(UiAction.Style.PRIMARY)
                        .onClick(TurnRoutes.submit(id(), sessionId.value())));
        return form.<UiForm>withCssClass("chat-form");
    }

    private UiAction forkAsChildAction() {
        return UiAction.icon("branch-off", "Branch off").icon("git-branch")
                .onClick(ChatSessionRoutes.forkAsChild(sessionId.value()));
    }

    private UiAction recordAction() {
        var trigger = ai.mindconnect.ui.model.UiTrigger.invoke("mc-record-audio", id());
        trigger.setUrl(DictationRoutes.TRANSCRIBE.url(sessionId.value()));
        return UiAction.icon("record", "Dictate").icon("mic")
                .onClick(trigger)
                .<UiAction>withCssClass("chat-record-btn");
    }

    private UiAction voiceAction() {
        var trigger = ai.mindconnect.ui.model.UiTrigger.invoke("mc-voice-conversation", id());
        trigger.setUrl(voicePath + "?sessionId=" + sessionId.value());
        return UiAction.icon("voice", "Voice conversation").icon("audio-lines")
                .onClick(trigger)
                .<UiAction>withCssClass("chat-voice-btn");
    }

    private UiForm streamingForm() {
        String channelId = SessionOwnership.channelOf(sessionId);
        UiForm form = UiForm.of(id(), null)
                .field(messageField(null));
        if (voicePath != null) {
            form = form.action(voiceAction());
        }
        return form
                .action(forkAsChildAction())
                .action(UiAction.icon("stop", "Stop").icon("stop")
                        .style(UiAction.Style.DANGER)
                        .onClick(ChatStreamRoutes.cancel(channelId)))
                .action(UiAction.icon("queue", "Send after this turn (Alt+Enter)").icon("list-end")
                        .onClick(RunningTurnRoutes.queue(id(), sessionId.value())))
                .action(UiAction.icon("send", "Send into this turn").icon("send")
                        .style(UiAction.Style.PRIMARY)
                        .onClick(RunningTurnRoutes.steer(id(), sessionId.value())))
                .<UiForm>withCssClass("chat-form chat-form--streaming");
    }
}
