package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiStack;

import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The chat conversation — the {@link MessageListComponent} and the
 * {@link ChatFormComponent} composer — and one {@code UiPatch} method per
 * event of a streaming turn.
 */
public final class ChatConversationComponent {

    private static UiPatch patch(UiPatch.Operation... ops) {
        var p = UiPatch.of();
        for (var op : ops) p.patch(op);
        return p;
    }

    private final ManagedSession session;
    private final ManagedAgent agent;
    private final SessionId sessionId;

    private final MessageListComponent messageListComponent;
    private final ChatFormComponent    chatForm;
    private final List<ManagedMessage> history;
    private final ObjectMapper json;

    public ChatConversationComponent(ManagedSession session, ManagedAgent agent,
                    List<ManagedMessage> history, WorkingMemory memory,
                    boolean streaming,
                    MessageListComponent.StoredCallReader callReader, ObjectMapper json) {
        this.session = session;
        this.agent = agent;
        this.sessionId = session.id();
        this.json = json;
        this.history = history;
        this.messageListComponent = new MessageListComponent(sessionId, agent, history, memory, callReader, json)
                .withSessionTitle(session.title().orElse(null))
                .withParentSession(session.parentId().orElse(null))
                .withChangedInSession(session.agent().map(SessionAgent::changedInSession).orElse(false));
        this.chatForm = new ChatFormComponent(sessionId, ChatAgent.id(agent), streaming)
                .withModelLabel(ChatAgent.model(agent))
                .withAgentCounts(agent, List.of())
                .withWorkingDir(session.directories().workingDirectory().map(String::valueOf).orElse(null));
    }

    public ChatConversationComponent withOfferedTools(java.util.Collection<String> offeredTools) {
        this.chatForm.withAgentCounts(agent, offeredTools);
        return this;
    }

    public ChatConversationComponent withDirChoice(boolean allowed) {
        this.chatForm.withDirChoice(allowed);
        return this;
    }

    public ChatConversationComponent withVoice(String webSocketPath) {
        this.chatForm.withVoice(webSocketPath);
        return this;
    }

    public ChatConversationComponent withChatHost(ChatHost chatHost) {
        ChatHost host = chatHost == null ? ChatHost.NONE : chatHost;
        this.messageListComponent.withOverflow(ChatOverflowMenu.of(session, host))
                .withHistoryToggle(!ChatShellComponent.historyInHost(host, session));
        return this;
    }

    private java.util.List<UiPage.ActiveStream> activeStreams;

    public ChatConversationComponent withActiveStreams(java.util.List<UiPage.ActiveStream> streams) {
        this.activeStreams = streams;
        return this;
    }

    public ChatConversationComponent withAttachments(java.util.List<ai.mindconnect.agent.management.domain.SessionAttachment> attachments) {
        this.chatForm.withAttachments(attachments)
                .withPendingImages(ChatImagePreviewComponent.pending(attachments, history));
        return this;
    }

    public ChatConversationComponent withModelLabel(String label) {
        chatForm.withModelLabel(label);
        return this;
    }

    public SessionId sessionId() {
        return sessionId;
    }

    public UiSection renderContent(UiList questions, UiList waitingMessages,
                                   ai.mindconnect.ui.model.UiNode connectionBadge) {
        var chatPanel = UiSection.of("chat-panel-" + session.id().value(), null);
        AgentChangedNotice.of(session).ifPresent(notice -> chatPanel.section("notice", null, notice));
        chatPanel.section("messages", null,
                        ai.mindconnect.ui.model.UiScrollPane
                                .of(scrollPaneId(), UiStack.of("chat-feed-" + session.id().value())
                                        .child(messageListComponent.render())
                                        .child(questions)
                                        .withCssClass("chat-feed"))
                                .stickToLatest(true));
        if (connectionBadge != null) chatPanel.section("connections", null, connectionBadge);
        chatPanel.section("waiting", null, waitingMessages);
        chatPanel.section("input", null, chatForm.render());

        return UiSection.of("session-" + session.id().value(), null)
                .section("chat", null, chatPanel)
                .withCssClass("chat-conversation");
    }

    private String scrollPaneId() {
        return "chat-scroll-" + session.id().value();
    }

    public java.util.List<UiPage.ActiveStream> activeStreams() {
        return activeStreams == null ? java.util.List.of() : activeStreams;
    }

    public UiPatch headerOnly() {
        return patch(messageListComponent.replaceAll());
    }

    public UiPatch streamStart(String typingId) {
        return patch(chatForm.toStreaming(json), appendTyping(typingId));
    }

    public UiPatch streamWaiting(String typingId) {
        return patch(removeTyping(typingId));
    }

    public UiPatch userSaid(String userBubble) {
        return patch(messageListComponent.appendSaid("You", userBubble, "user-message"));
    }

    public UiPatch steeredBySubAgent(String speaker, String bubble) {
        return patch(messageListComponent.appendSaid(speaker, bubble, MessageListComponent.SUB_AGENT_CSS));
    }

    public UiPatch streamTyping(String typingId) {
        return patch(appendTyping(typingId));
    }

    public UiPatch streamFirstToken(String pendingId, String typingId) {
        return patch(
                removeTyping(typingId),
                messageListComponent.appendBotPending(pendingId, agent.definition().name()));
    }

    private UiPatch.Operation appendTyping(String typingId) {
        return UiPatch.Operation.append(scrollPaneId(), MessageListComponent.typingIndicator(typingId));
    }

    private static UiPatch.Operation removeTyping(String typingId) {
        return UiPatch.Operation.remove(typingId);
    }

    public UiPatch streamToken(String pendingId, String cumulativeText) {
        return patch(messageListComponent.replaceBotPending(pendingId, cumulativeText));
    }

    public UiPatch streamTaskStart(TaskCardComponent card) {
        return patch(messageListComponent.appendTaskCard(card));
    }

    public UiPatch streamTaskStartInto(String childListId, TaskCardComponent card) {
        return patch(messageListComponent.appendTaskCardInto(childListId, card));
    }

    public UiPatch streamThinking(String nodeId, String cumulativeText) {
        return patch(messageListComponent.replaceThinkingBody(nodeId, cumulativeText));
    }

    public UiPatch streamTaskUpdate(TaskCardComponent card) {
        return patch(messageListComponent.replaceTaskCard(card).toArray(UiPatch.Operation[]::new));
    }

    public UiPatch streamSubAgentDone(ai.mindconnect.ui.model.UiNode statusNode,
                                      String stackId, ai.mindconnect.ui.model.UiNode answerNode) {
        return patch(
                UiPatch.Operation.replace(statusNode.getId(), statusNode),
                UiPatch.Operation.append(stackId, answerNode));
    }

    public UiPatch streamDone(String typingId) {
        return patch(chatForm.toIdle(json), messageListComponent.replaceAll(), removeTyping(typingId));
    }

    public UiPatch streamError(String message, String typingId) {
        return patch(removeTyping(typingId), messageListComponent.appendErrorNotice(message), chatForm.toIdle(json));
    }

    public UiPatch streamCancelled(String typingId, ai.mindconnect.ui.model.UiList.Item notice) {
        return patch(removeTyping(typingId), messageListComponent.appendCancelledNotice(notice), chatForm.toIdle(json));
    }
}
