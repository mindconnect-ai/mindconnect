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
 * The agent-session chat page. Composes three components into a
 * tabbed section:
 * <ul>
 *   <li>{@link MessageListComponent} — the scrollable conversation
 *       (Chat tab), where almost all incremental updates land.</li>
 *   <li>{@link ChatFormComponent} — the input form below the
 *       conversation (also Chat tab).</li>
 *   <li>{@link SessionInfoComponent} — the Info tab with read-only
 *       session metadata.</li>
 * </ul>
 *
 * <p>Each page instance binds one session's domain model (session,
 * agent, history, memory) and exposes:
 * <ul>
 *   <li>{@link #render()} — the full page, returned on GET /sessions/{id}.</li>
 *   <li>One {@code UiPatch} method per lifecycle event of a chat turn —
 *       these are the only surface the {@code SessionUiController} needs
 *       to talk to during streaming, so the controller stays focused
 *       on orchestration.</li>
 * </ul>
 *
 * <p>The page is a short-lived value object: build it from the latest
 * model at the start of each request, derive whatever patch / page is
 * needed, throw it away. No fields beyond the components and their
 * model; no caches.
 */
public final class ChatPage {

    /** Was ChatPage inherited from AdminPage before this module split. */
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
    /** Writes the history's tool cards and the composer's patches; Jackson's defaults, not the shared mapper. */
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
     * @param streaming    whether the agent is currently mid-turn. When true,
     *                     the chat form is rendered in Stop-button mode so a
     *                     navigate-back during a live turn doesn't show a
     *                     Send button the user can accidentally fire.
     * @param subAgentTree supplies the nested sub-agent card trees for
     *                     historic rendering (rebuilt from persisted child
     *                     sessions); {@link MessageListComponent.SubAgentTreeProvider#NONE}
     *                     for a flat fallback.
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

    /**
     * The tools the registry can hand out here, so the "+" menu's Tools badge
     * counts what the Tools picker counts — a binding without a row is not in it.
     */
    /** Whether the chat runs on settings of its own and no longer follows its agent — the header says so. */
    public ChatPage withOwnSettings(boolean ownSettings) {
        messageListComponent.withOwnSettings(ownSettings);
        return this;
    }

    public ChatPage withOfferedTools(java.util.Collection<String> offeredTools) {
        this.chatForm.withAgentCounts(agent, offeredTools);
        return this;
    }

    /** Whether the composer offers the choice of the chat's directories. */
    public ChatPage withDirChoice(boolean allowed) {
        this.chatForm.withDirChoice(allowed);
        return this;
    }

    /** Hands the host's links to the components that render them. */
    public ChatPage withHostLinks(ai.mindconnect.chatui.ui.ChatHostLinks links) {
        var overflow = overflowMenu(links == null
                ? ai.mindconnect.chatui.ui.ChatHostLinks.NONE : links);
        if (overflow != null) {
            this.messageListComponent.withOverflow(overflow);
        }
        return this;
    }

    /**
     * The exits, collected behind one "…" button: up to the parent session
     * for a sub-agent chat, back to the agent, and whatever dialogs the host
     * offers (working memory, traces, todos). Null when there is
     * nothing to show — a standalone chat publishes no host links and has no
     * parent, so it gets no button at all.
     */
    private ai.mindconnect.ui.model.UiMenuButton overflowMenu(
            ai.mindconnect.chatui.ui.ChatHostLinks links) {
        var items = new java.util.ArrayList<ai.mindconnect.ui.model.UiMenuItem>();

        if (session.parentId().isPresent()) {
            items.add(ai.mindconnect.ui.model.UiMenuItem.link("parent", "Parent session",
                    "/chat/sessions/" + session.parentId().orElseThrow().value()).icon("arrow-up"));
        }
        // Only a chat that references a registry agent has an agent to go
        // back to. An inline session agent's id resolves to nothing, so the
        // link would land on an agent page for an agent that does not exist.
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

    // ── Full render ────────────────────────────────────────────────────────

    /**
     * Server-known live streams to surface on this page, set by the
     * controller from the {@code ActiveStreams} registry. Stays null when
     * nothing is streaming — keeps the rendered JSON clean.
     */
    private java.util.List<UiPage.ActiveStream> activeStreams;

    /**
     * Lets the controller hand the chat-page the streams the SPA should
     * try to re-attach to (typically a single entry for this very
     * session's chat turn). Returns {@code this} for fluent chaining.
     */
    public ChatPage withActiveStreams(java.util.List<UiPage.ActiveStream> streams) {
        this.activeStreams = streams;
        return this;
    }

    /** The session's attached-files panel (built by SessionFileService). */



    /** The files hanging on the conversation, counted on the composer's "+" and in its menu. */
    public ChatPage withAttachments(java.util.List<ai.mindconnect.agent.management.domain.SessionAttachment> attachments) {
        this.chatForm.withAttachments(attachments);
        return this;
    }

    /** The model the chat runs on, on the composer's model button (see {@code ModelLabel}). */
    public ChatPage withModelLabel(String label) {
        chatForm.withModelLabel(label);
        return this;
    }

    /**
     * The open sub-agent approval cards of this (root) session — built by
     * the controller from the ToolApprovalRepository, rendered by the message
     * list after the history. Returns {@code this} for fluent chaining.
     */
    public ChatPage withBubbledApprovals(List<ai.mindconnect.ui.model.UiList.Item> cards) {
        this.messageListComponent.withBubbledApprovals(cards);
        return this;
    }

    /**
     * The attach drop-zone — lives in the dialog the chat form's "+" button
     * opens (see SessionUiController#attachDialog), not on the page itself.
     * Files land in the session's vector store via the ingestion workflow,
     * and vector_search activates for the session.
     */
    public static ai.mindconnect.ui.model.UiUpload attachZone(SessionId sessionId) {
        return attachZone(sessionId, false);
    }

    /**
     * @param imagesOnly narrows the file chooser to pictures and says so in
     *                   the drop text — what the "+" menu's "Add images"
     *                   asks for. The upload endpoint is the same either way:
     *                   the accept attribute is a courtesy to the file dialog,
     *                   not a rule, and the pipeline already tells an image
     *                   from a document by its media type.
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

    /**
     * Just the conversation — messages, attachments, composer. No Info tab: a
     * chat is a conversation, not a diagnostics view, and what used to be in
     * that tab (session id, status, LLM config) belongs to whoever debugs the
     * runtime. The admin UI keeps its own dialogs for it.
     *
     * <p>Separate from {@link #render()} so a host can put the conversation
     * inside its own shell instead of taking the whole page.
     */
    /** The chat this page shows. */
    public SessionId sessionId() {
        return sessionId;
    }

    public UiSection renderContent() {
        // No attachment strip above the input: the files live behind the "+",
        // which carries their count. A panel that is empty most of the time
        // should not take a row away from the conversation.
        var chatPanel = UiSection.of("chat-panel-" + session.id().value(), null)
                .section("messages", null,
                        ai.mindconnect.ui.model.UiScrollPane
                                .of(scrollPaneId(), messageListComponent.render())
                                .stickToLatest(true))
                .section("input",    null, chatForm.render());

        // Stable class so the stylesheet can size the conversation without
        // reaching for the session id.
        return UiSection.of("session-" + session.id().value(), null)
                .section("chat", null, chatPanel)
                .withCssClass("chat-conversation");
    }

    /**
     * The conversation's scroll pane. The typing bubble is appended here,
     * after the message list rather than into it — see {@link #streamStart}.
     */
    private String scrollPaneId() {
        return "chat-scroll-" + session.id().value();
    }

    /** The live streams this page would reattach to — for hosts that wrap it. */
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

    // ── Patch entry points ─────────────────────────────────────────────────

    /**
     * After a non-streaming {@code POST /chat}: refresh the conversation
     * (and its token-bar title) and reset the input form so the user can
     * type a follow-up.
     */
    public UiPatch chatTurnComplete() {
        return patch(messageListComponent.replaceAll(), chatForm.reset());
    }

    /**
     * Header-only refresh — used after a message deletion so the
     * token-bar in the title catches up without redoing the form.
     */
    public UiPatch headerOnly() {
        return patch(messageListComponent.replaceAll());
    }

    /** APPEND a live approval card pushed by a suspended (sub-)turn. */
    public UiPatch appendApprovalCard(ai.mindconnect.ui.model.UiList.Item card) {
        return patch(messageListComponent.appendApprovalCard(card));
    }

    /**
     * An approval no longer waits — answered here, in another client, or by nobody in time: its
     * card goes, and one that timed out leaves a note that says so.
     */
    public UiPatch approvalResolved(String callId, boolean timedOut) {
        UiPatch removed = MessageListComponent.removeApprovalCard(callId);
        return timedOut ? removed.patch(messageListComponent.appendApprovalTimedOutNotice(callId)) : removed;
    }

    /**
     * Streaming start for a RESUMED turn (approval answered): no user bubble
     * to append — the trigger was a card click, not typed text. Only the form
     * swaps to its streaming state (Send → Stop).
     */
    public UiPatch streamResume() {
        return patch(chatForm.toStreaming(json));
    }

    /**
     * Initial events of a streaming turn:
     * <ol>
     *   <li>Append the user's message immediately so they see it land.</li>
     *   <li>Swap the form to its streaming variant (Stop, Send disabled). The
     *       textarea stays open and keeps anything typed into it.</li>
     *   <li>Show the typing bubble where the reply will appear.</li>
     * </ol>
     * The typing bubble sits after the message list, in the scroll pane, not
     * in the list: task cards from tool calls during the thinking phase are
     * APPENDed to the list and so land <i>above</i> it, and the bubble stays
     * the last thing in the conversation until the reply takes its place. It
     * is removed on the first token ({@link #streamFirstToken}) or, when
     * none comes, at the end of the turn ({@link #streamDone},
     * {@link #streamError(String, String)}).
     */
    public UiPatch streamStart(String userBubble, String typingId) {
        return patch(
                messageListComponent.appendUserMessage(userBubble),
                chatForm.toStreaming(json),
                appendTyping(typingId));
    }

    /** A message of the user's that entered the running turn: the user's bubble, where the turn now is. */
    public UiPatch steered(String userBubble) {
        return patch(messageListComponent.appendUserMessage(userBubble));
    }

    /**
     * The typing bubble on its own — what a client that opens the page
     * mid-turn, before the first token, needs to see it too (the catch-up
     * frame; the rendered page never contains it).
     */
    public UiPatch streamTyping(String typingId) {
        return patch(appendTyping(typingId));
    }

    /**
     * First bot token arrived. The typing bubble gives way to the
     * streaming-reply placeholder, appended at the tail of the list — which
     * is where the bubble was. Subsequent tokens grow the placeholder via
     * {@link #streamToken(String, String)}.
     */
    public UiPatch streamFirstToken(String pendingId, String typingId) {
        return patch(
                removeTyping(typingId),
                messageListComponent.appendBotPending(pendingId, agent.definition().name()));
    }

    private UiPatch.Operation appendTyping(String typingId) {
        return UiPatch.Operation.append(scrollPaneId(), MessageListComponent.typingIndicator(typingId));
    }

    /** A no-op for a client that does not show the bubble (any more). */
    private static UiPatch.Operation removeTyping(String typingId) {
        return UiPatch.Operation.remove(typingId);
    }

    /** Every subsequent token: grow the bot-pending body to the cumulative text. */
    public UiPatch streamToken(String pendingId, String cumulativeText) {
        return patch(messageListComponent.replaceBotPending(pendingId, cumulativeText));
    }

    /** APPEND a freshly-started task card (tool / sub-agent) to the list. */
    public UiPatch streamTaskStart(TaskCardComponent card) {
        return patch(messageListComponent.appendTaskCard(card));
    }

    /**
     * APPEND a freshly-started task card into a sub-agent's nested child
     * list ({@code childListId}) rather than the top-level conversation —
     * this is what builds the sub-agent tree live.
     */
    public UiPatch streamTaskStartInto(String childListId, TaskCardComponent card) {
        return patch(messageListComponent.appendTaskCardInto(childListId, card));
    }

    /** Every reasoning delta: grow the thinking card's body to the cumulative text. */
    public UiPatch streamThinking(String nodeId, String cumulativeText) {
        return patch(messageListComponent.replaceThinkingBody(nodeId, cumulativeText));
    }

    /** REPLACE a task card in place — used for done / failed transitions. */
    public UiPatch streamTaskUpdate(TaskCardComponent card) {
        return patch(messageListComponent.replaceTaskCard(card).toArray(UiPatch.Operation[]::new));
    }

    /**
     * Completes a sub-agent card without disturbing its nested child tree:
     * REPLACE the in-body status line in place, then APPEND the final-answer
     * markdown into the card's body stack. A wholesale card REPLACE would
     * morph the nested child list back to empty and wipe the already-streamed
     * children, so the two targeted ops are used instead.
     */
    public UiPatch streamSubAgentDone(ai.mindconnect.ui.model.UiNode statusNode,
                                      String stackId, ai.mindconnect.ui.model.UiNode answerNode) {
        return patch(
                UiPatch.Operation.replace(statusNode.getId(), statusNode),
                UiPatch.Operation.append(stackId, answerNode));
    }

    /**
     * Turn completed successfully. Put the form back to its idle variant —
     * keeping what was typed during the turn — and refresh the whole
     * conversation so the streamed bot-pending placeholder + live task cards
     * get swapped for the persisted assistant message and its historic task
     * cards. The typing bubble lives outside the list, so it is removed by
     * name: a turn that ends without a single token still has it.
     */
    public UiPatch streamDone(String typingId) {
        return patch(chatForm.toIdle(json), messageListComponent.replaceAll(), removeTyping(typingId));
    }

    /**
     * Streaming failed. The typing bubble goes, an error
     * bubble says why, and the form is back to Send — keeping the draft. The
     * live partial state stays visible; the next page load rebuilds from
     * persisted history.
     */
    public UiPatch streamError(String message, String typingId) {
        return patch(removeTyping(typingId), messageListComponent.appendErrorNotice(message), chatForm.toIdle(json));
    }

    /**
     * The user stopped the turn. As {@link #streamError}, but the note says the turn was
     * cancelled and nothing about a failure: the user asked for it.
     */
    public UiPatch streamCancelled(String typingId) {
        return patch(removeTyping(typingId), messageListComponent.appendCancelledNotice(), chatForm.toIdle(json));
    }
}
