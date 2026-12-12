package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.ui.shared.ToolPickerComponent;
import ai.mindconnect.agent.ui.shared.DirectoryLabel;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;
import ai.mindconnect.agent.chat.ui.rest.RunningTurnUiController;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.agent.chat.ui.rest.StreamController;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.SessionId;

/**
 * The chat composer at the bottom of a {@code ChatPage}: a textarea that stays
 * editable while a turn streams, with Send in the idle state. While a turn runs
 * Send (and Enter) says the message into the turn, which takes it up before the
 * model is asked again; "Send after this turn" (and Alt+Enter, in
 * {@code chat-ui.js}) sends it as the next turn instead, and Stop stands beside
 * them. Branch off is there in both states.
 *
 * <p>The switch between the states is a MERGE ({@link #toStreaming},
 * {@link #toIdle}) that never touches the fields, so what the user has typed
 * survives it whether or not the textarea has focus: a REPLACE only keeps the
 * value of the focused control.
 */
public final class ChatFormComponent implements UiComponent {

    private final SessionId sessionId;
    private final AgentId agentId;
    /** A page rendered during a live turn must show Stop, not a Send that would interfere. */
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

    /** For a control outside the form that has to name the form it submits. */
    public static String formId(SessionId sessionId) {
        return "chat-form-" + sessionId.value();
    }

    @Override
    public ai.mindconnect.ui.model.UiNode render() {
        return streaming ? streamingForm() : idleForm();
    }

    private int documentCount;
    private int imageCount;

    /** The file count goes on the "+", so it is visible while typing. */
    public ChatFormComponent withAttachments(java.util.List<SessionAttachment> attachments) {
        this.imageCount = attachments == null ? 0
                : (int) attachments.stream().filter(SessionAttachment::isImage).count();
        this.documentCount = attachments == null ? 0 : attachments.size() - imageCount;
        return this;
    }

    private int toolCount;
    private int subAgentCount;

    /**
     * Puts the tool and sub-agent counts on the "+" menu's entries; the tool
     * count is the Tools picker's "on" count, not every binding the agent carries.
     *
     * @param agent        the chat's effective agent
     * @param offeredTools every tool name the registry can hand out here
     */
    public ChatFormComponent withAgentCounts(ManagedAgent agent,
                                             java.util.Collection<String> offeredTools) {
        this.toolCount = ToolPickerComponent.onCount(agent, offeredTools);
        this.subAgentCount = agent == null ? 0 : ChatAgent.subAgents(agent).size();
        return this;
    }

    private ChatPlusMenuComponent.Counts counts() {
        return new ChatPlusMenuComponent.Counts(documentCount, imageCount, toolCount, subAgentCount);
    }

    /**
     * The "+" menu rides in the form's content rather than in the action
     * footer, because the footer renders {@code UiAction}s and a menu is a
     * node; the stylesheet parks it in the card's bottom-left corner.
     */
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

    /** {@code null} for the server's default. */
    private String workingDir;

    private boolean dirChoice = true;

    /**
     * On a shared server ({@code mindconnect.working-dirs.choice: false})
     * every chat works in its own directory, so there is no folder button.
     */
    public ChatFormComponent withDirChoice(boolean allowed) {
        this.dirChoice = allowed;
        return this;
    }

    /** Where a voice conversation is opened; {@code null} on a server without one, which shows no button. */
    private String voicePath;

    /**
     * Offers a voice conversation in this chat: a server with a voice module
     * serves its WebSocket for the browser at {@code webSocketPath}.
     *
     * @param webSocketPath {@code null} or blank for none
     */
    public ChatFormComponent withVoice(String webSocketPath) {
        this.voicePath = webSocketPath == null || webSocketPath.isBlank() ? null : webSocketPath;
        return this;
    }

    public ChatFormComponent withWorkingDir(String workingDir) {
        this.workingDir = workingDir == null || workingDir.isBlank() ? null : workingDir;
        return this;
    }

    /** Sits beside the model: where the chat works is as much its setting as what it runs on. */
    private UiAction dirAction() {
        String label = workingDir == null ? "Directory" : DirectoryLabel.label(workingDir, sessionId);
        return UiAction.secondary("dir", label).icon("folder")
                .onClick(trigger(on(ChatUiController.class).dirDialog(sessionId, null)))
                .<UiAction>withCssClass("chat-model-btn");
    }

    public UiPatch.Operation toStreaming(ObjectMapper json) {
        return mergeInto(streamingForm(), json);
    }

    /** A message typed during the turn is still in the textarea afterwards. */
    public UiPatch.Operation toIdle(ObjectMapper json) {
        return mergeInto(idleForm(), json);
    }

    /**
     * A MERGE that turns the rendered form into {@code target}, fields
     * excepted. Every differing part is named, empty lists included: a merge
     * only writes what it carries.
     *
     * <p>The nodes go in as JSON trees: a node that is only an {@code Object}
     * to Jackson is written without its {@code type}, and the client has no
     * renderer for it.
     */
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

    /**
     * Shared so anything that refills the textarea (dictation) patches the
     * same field rather than a lookalike.
     *
     * @param value what the field starts with; {@code null} for empty
     */
    public static UiField messageField(String value) {
        return UiField.textarea("message", "Message", value)
                .asEditable().asRequired()
                // The label stays for the accessible name; the placeholder is what the composer shows.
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
        if (dirChoice) {
            form = form.action(dirAction());
        }
        form = form
                .action(branchOffAction())
                .action(UiAction.secondary("model", modelLabel).icon("ai")
                        .onClick(trigger(on(ChatUiController.class).settingsDialog(sessionId.value(), null)))
                        .<UiAction>withCssClass("chat-model-btn"))
                .action(UiAction.icon("send", "Send").icon("send")
                        .style(UiAction.Style.PRIMARY)
                        // A plain dispatch: the output comes back on the session stream every client reads.
                        .onClick(trigger(on(ChatUiController.class).chatStream(sessionId.value(), null, null), id())));
        return form.<UiForm>withCssClass("chat-form");
    }

    /** In both states: a chat branches off whether or not a turn runs in it. */
    private UiAction branchOffAction() {
        return UiAction.icon("branch-off", "Branch off").icon("git-branch")
                .onClick(trigger(on(RunningTurnUiController.class).branchOff(sessionId.value(), null)));
    }

    /**
     * The microphone; its trigger runs in {@code audio-recorder.js}. The form
     * id travels as the payload so the recording carries whatever was already
     * typed.
     */
    private UiAction recordAction() {
        var trigger = ai.mindconnect.ui.model.UiTrigger.invoke("mc-record-audio", id());
        trigger.setUrl("/chat/api/sessions/" + sessionId.value() + "/voice/transcribe");
        return UiAction.icon("record", "Dictate").icon("mic")
                .onClick(trigger)
                .<UiAction>withCssClass("chat-record-btn");
    }

    /**
     * A spoken back-and-forth with the agent in this chat; its trigger runs in
     * {@code voice-conversation.js}, which keeps the conversation open across
     * turns. The URL is the WebSocket and names the session the conversation
     * talks in; the form id travels as the payload so the script finds the
     * composer it reports in.
     */
    private UiAction voiceAction() {
        var trigger = ai.mindconnect.ui.model.UiTrigger.invoke("mc-voice-conversation", id());
        trigger.setUrl(voicePath + "?sessionId=" + sessionId.value());
        return UiAction.icon("voice", "Voice conversation").icon("audio-lines")
                .onClick(trigger)
                .<UiAction>withCssClass("chat-voice-btn");
    }

    /**
     * Send is the primary action, so it is what Enter fires: a submitted form fires its primary
     * action, and without one it would pick the first action it has, Branch off. A turn that ended
     * meanwhile takes nothing: the steer endpoint then sends the message as the next turn.
     *
     * <p>The "+", the microphone, the directory and the model are left out:
     * nothing about the chat changes while a turn runs. A voice conversation
     * stays: it goes on across turns, and this is where it is ended.
     */
    private UiForm streamingForm() {
        String channelId = SessionOwnership.channelOf(sessionId);
        UiForm form = UiForm.of(id(), null)
                .field(messageField(null));
        if (voicePath != null) {
            form = form.action(voiceAction());
        }
        return form
                .action(branchOffAction())
                .action(UiAction.icon("stop", "Stop").icon("stop")
                        .style(UiAction.Style.DANGER)
                        .onClick(trigger(on(StreamController.class).cancel(channelId, null))))
                .action(UiAction.icon("queue", "Send after this turn (Alt+Enter)").icon("list-end")
                        .onClick(trigger(on(RunningTurnUiController.class).queue(sessionId.value(), null, null), id())))
                .action(UiAction.icon("send", "Send into this turn").icon("send")
                        .style(UiAction.Style.PRIMARY)
                        .onClick(trigger(on(RunningTurnUiController.class).steer(sessionId.value(), null, null), id())))
                .<UiForm>withCssClass("chat-form chat-form--streaming");
    }
}
