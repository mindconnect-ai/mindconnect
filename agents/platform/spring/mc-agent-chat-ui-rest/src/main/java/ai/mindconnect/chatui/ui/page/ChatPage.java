package ai.mindconnect.chatui.ui.page;

import ai.mindconnect.chatui.ui.component.ChatFormComponent;
import ai.mindconnect.chatui.ui.component.MessageListComponent;
import ai.mindconnect.chatui.ui.component.TaskCardComponent;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.chatui.ui.component.ChatAgent;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiSection;

import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The chat conversation — the {@link MessageListComponent} and the
 * {@link ChatFormComponent} composer — and one {@code UiPatch} method per
 * event of a streaming turn.
 *
 * <p>Short-lived: built from the latest model per request, no caches.
 */
public final class ChatPage {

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
    private final ObjectMapper json;

    public ChatPage(ManagedSession session, ManagedAgent agent,
                    List<ManagedMessage> history, WorkingMemory memory, ObjectMapper json) {
        this(session, agent, history, memory, false, json);
    }

    public ChatPage(ManagedSession session, ManagedAgent agent,
                    List<ManagedMessage> history, WorkingMemory memory,
                    boolean streaming, ObjectMapper json) {
        this(session, agent, history, memory, streaming,
                MessageListComponent.SubAgentTreeProvider.NONE, json);
    }

    /**
     * @param streaming    whether the agent is mid-turn: the composer then shows Stop
     * @param subAgentTree {@link MessageListComponent.SubAgentTreeProvider#NONE}
     *                     for flat sub-agent cards
     * @param json         the mapper the components write with
     */
    public ChatPage(ManagedSession session, ManagedAgent agent,
                    List<ManagedMessage> history, WorkingMemory memory,
                    boolean streaming,
                    MessageListComponent.SubAgentTreeProvider subAgentTree, ObjectMapper json) {
        this.session = session;
        this.agent = agent;
        this.sessionId = session.id();
        this.json = json;
        this.messageListComponent = new MessageListComponent(sessionId, agent, history, memory, subAgentTree, json)
                .withSessionTitle(session.title().orElse(null))
                .withParentSession(session.parentId().orElse(null));
        this.chatForm = new ChatFormComponent(sessionId, ChatAgent.id(agent), streaming)
                .withModelLabel(ChatAgent.model(agent))
                .withAgentCounts(agent, List.of())
                .withWorkingDir(session.directories().working().map(String::valueOf).orElse(null));
    }

    public ChatPage withOwnSettings(boolean ownSettings) {
        messageListComponent.withOwnSettings(ownSettings);
        return this;
    }

    /** So the "+" menu's Tools badge counts what the Tools picker counts. */
    public ChatPage withOfferedTools(java.util.Collection<String> offeredTools) {
        this.chatForm.withAgentCounts(agent, offeredTools);
        return this;
    }

    public ChatPage withDirChoice(boolean allowed) {
        this.chatForm.withDirChoice(allowed);
        return this;
    }

    public ChatPage withHostLinks(ai.mindconnect.chatui.ui.ChatHostLinks links) {
        var overflow = overflowMenu(links == null
                ? ai.mindconnect.chatui.ui.ChatHostLinks.NONE : links);
        if (overflow != null) {
            this.messageListComponent.withOverflow(overflow);
        }
        return this;
    }

    /** The exits behind one "…" button; {@code null} when there is nothing to show. */
    private ai.mindconnect.ui.model.UiMenuButton overflowMenu(
            ai.mindconnect.chatui.ui.ChatHostLinks links) {
        var items = new java.util.ArrayList<ai.mindconnect.ui.model.UiMenuItem>();

        if (session.parentId().isPresent()) {
            items.add(ai.mindconnect.ui.model.UiMenuItem.link("parent", "Parent session",
                    "/chat/sessions/" + session.parentId().orElseThrow().value()).icon("arrow-up"));
        }
        // An inline session agent's id resolves to nothing: no agent to go back to.
        boolean registryAgent = session.agent().map(SessionAgent.Ref.class::isInstance).orElse(true);
        if (registryAgent && session.agentId().isPresent()) {
            String back = links.backHref(
                    session.agentId().get(), sessionId);
            if (back != null) {
                items.add(ai.mindconnect.ui.model.UiMenuItem.link("back", "Back to agent", back)
                        .icon("back"));
            }
        }
        for (var tool : links.sessionTools(sessionId)) {
            items.add(ai.mindconnect.ui.model.UiMenuItem.of(tool.id(), tool.label())
                    .icon(tool.icon())
                    .onClick(ai.mindconnect.ui.model.UiTrigger.api("GET", tool.url())));
        }
        if (items.isEmpty()) {
            return null;
        }
        var button = ai.mindconnect.ui.model.UiMenuButton.of("chat-overflow");
        button.icon("more");
        items.forEach(button::item);
        return button;
    }

    /** The streams the client should re-attach to; {@code null} when nothing streams, which keeps the JSON clean. */
    private java.util.List<UiPage.ActiveStream> activeStreams;

    public ChatPage withActiveStreams(java.util.List<UiPage.ActiveStream> streams) {
        this.activeStreams = streams;
        return this;
    }

    public ChatPage withAttachments(java.util.List<ai.mindconnect.agent.management.domain.SessionAttachment> attachments) {
        this.chatForm.withAttachments(attachments);
        return this;
    }

    public ChatPage withModelLabel(String label) {
        chatForm.withModelLabel(label);
        return this;
    }

    public ChatPage withBubbledApprovals(List<ai.mindconnect.ui.model.UiList.Item> cards) {
        this.messageListComponent.withBubbledApprovals(cards);
        return this;
    }

    /** The attach drop-zone of the "+" dialog ({@code ChatUiController#attachDialog}). */
    public static ai.mindconnect.ui.model.UiUpload attachZone(SessionId sessionId) {
        return attachZone(sessionId, false);
    }

    /**
     * @param imagesOnly narrows the file chooser to pictures; a courtesy to the
     *                   file dialog, not a rule, since the pipeline tells an image
     *                   from a document by its media type
     */
    public static ai.mindconnect.ui.model.UiUpload attachZone(
            SessionId sessionId, boolean imagesOnly) {
        var zone = ai.mindconnect.ui.model.UiUpload
                .of("chat-attach", null)
                .multiple()
                .dropText(imagesOnly
                        ? "Drop images here — they travel with your next message"
                        : "Attach files (searchable by the agent)")
                .buttonLabel(imagesOnly ? "Choose images…" : "Attach…")
                .uploadTo("/chat/api/sessions/" + sessionId.value() + "/chat-files");
        return imagesOnly ? zone.accept("image/*") : zone;
    }

    public SessionId sessionId() {
        return sessionId;
    }

    /** Just the conversation, so a host can put it in its own shell. */
    public UiSection renderContent() {
        var chatPanel = UiSection.of("chat-panel-" + session.id().value(), null)
                .section("messages", null,
                        ai.mindconnect.ui.model.UiScrollPane
                                .of(scrollPaneId(), messageListComponent.render())
                                .stickToLatest(true))
                .section("input",    null, chatForm.render());

        return UiSection.of("session-" + session.id().value(), null)
                .section("chat", null, chatPanel)
                .withCssClass("chat-conversation");
    }

    /** The typing bubble is appended here, after the message list ({@link #streamStart}). */
    private String scrollPaneId() {
        return "chat-scroll-" + session.id().value();
    }

    public java.util.List<UiPage.ActiveStream> activeStreams() {
        return activeStreams == null ? java.util.List.of() : activeStreams;
    }

    public UiPage render() {
        var page = UiPage.of("/chat/sessions/" + session.id().value(), renderContent());
        if (activeStreams != null && !activeStreams.isEmpty()) {
            page.setActiveStreams(activeStreams);
        }
        return page;
    }

    /** After a turn that was submitted and waited for: also empties the composer. */
    public UiPatch chatTurnComplete() {
        return patch(messageListComponent.replaceAll(), chatForm.reset());
    }

    /** After a message deletion, so the token bar catches up without redoing the form. */
    public UiPatch headerOnly() {
        return patch(messageListComponent.replaceAll());
    }

    public UiPatch appendApprovalCard(ai.mindconnect.ui.model.UiList.Item card) {
        return patch(messageListComponent.appendApprovalCard(card));
    }

    /** Answered anywhere or timed out: the card goes, and a timeout leaves a note. */
    public UiPatch approvalResolved(String callId, boolean timedOut) {
        UiPatch removed = MessageListComponent.removeApprovalCard(callId);
        return timedOut ? removed.patch(messageListComponent.appendApprovalTimedOutNotice(callId)) : removed;
    }

    /** A resumed turn has no user bubble: the trigger was a card click, not typed text. */
    public UiPatch streamResume() {
        return patch(chatForm.toStreaming(json));
    }

    /**
     * The user's bubble, the composer's streaming state and the typing bubble.
     * The typing bubble sits after the list, so task cards appended during the
     * thinking phase land above it; it goes on the first token or at the end
     * of the turn.
     */
    public UiPatch streamStart(String userBubble, String typingId) {
        return patch(
                messageListComponent.appendUserMessage(userBubble),
                chatForm.toStreaming(json),
                appendTyping(typingId));
    }

    /** A user message that entered the running turn. */
    public UiPatch steered(String userBubble) {
        return patch(messageListComponent.appendUserMessage(userBubble));
    }

    /** For the catch-up of a client joining before the first token: the rendered page never contains it. */
    public UiPatch streamTyping(String typingId) {
        return patch(appendTyping(typingId));
    }

    /** The typing bubble gives way to the streaming-reply placeholder. */
    public UiPatch streamFirstToken(String pendingId, String typingId) {
        return patch(
                removeTyping(typingId),
                messageListComponent.appendBotPending(pendingId, agent.definition().name()));
    }

    private UiPatch.Operation appendTyping(String typingId) {
        return UiPatch.Operation.append(scrollPaneId(), MessageListComponent.typingIndicator(typingId));
    }

    /** A no-op for a client that does not show the bubble. */
    private static UiPatch.Operation removeTyping(String typingId) {
        return UiPatch.Operation.remove(typingId);
    }

    public UiPatch streamToken(String pendingId, String cumulativeText) {
        return patch(messageListComponent.replaceBotPending(pendingId, cumulativeText));
    }

    public UiPatch streamTaskStart(TaskCardComponent card) {
        return patch(messageListComponent.appendTaskCard(card));
    }

    /** Builds the sub-agent tree live. */
    public UiPatch streamTaskStartInto(String childListId, TaskCardComponent card) {
        return patch(messageListComponent.appendTaskCardInto(childListId, card));
    }

    public UiPatch streamThinking(String nodeId, String cumulativeText) {
        return patch(messageListComponent.replaceThinkingBody(nodeId, cumulativeText));
    }

    public UiPatch streamTaskUpdate(TaskCardComponent card) {
        return patch(messageListComponent.replaceTaskCard(card).toArray(UiPatch.Operation[]::new));
    }

    /**
     * Two targeted ops instead of a card REPLACE, which would morph the nested
     * child list back to empty and wipe the streamed children.
     */
    public UiPatch streamSubAgentDone(ai.mindconnect.ui.model.UiNode statusNode,
                                      String stackId, ai.mindconnect.ui.model.UiNode answerNode) {
        return patch(
                UiPatch.Operation.replace(statusNode.getId(), statusNode),
                UiPatch.Operation.append(stackId, answerNode));
    }

    /**
     * The typing bubble lives outside the list, so it is removed by name: a
     * turn that ends without a single token still has it.
     */
    public UiPatch streamDone(String typingId) {
        return patch(chatForm.toIdle(json), messageListComponent.replaceAll(), removeTyping(typingId));
    }

    /** The live partial state stays visible; the next page load rebuilds from history. */
    public UiPatch streamError(String message, String typingId) {
        return patch(removeTyping(typingId), messageListComponent.appendErrorNotice(message), chatForm.toIdle(json));
    }

    /** As {@link #streamError}, but the note says nothing about a failure: the user asked for it. */
    public UiPatch streamCancelled(String typingId) {
        return patch(removeTyping(typingId), messageListComponent.appendCancelledNotice(), chatForm.toIdle(json));
    }
}
