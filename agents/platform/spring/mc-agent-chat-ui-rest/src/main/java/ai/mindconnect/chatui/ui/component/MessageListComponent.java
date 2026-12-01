package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPatch;

import java.util.Comparator;
import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.agent.SessionId;

import static ai.mindconnect.chatui.ui.SessionUiCommons.DT_FMT;

/**
 * The main conversation list of a chat page. Renders the message
 * history (interleaved with historic task cards rebuilt from
 * persisted TOOL_CALL/TOOL_RESULT messages) and exposes both the
 * navigation action buttons (Back / Memory / Traces / Todos)
 * and the token-usage suffix in its title.
 *
 * <p>The component is the heart of the chat page in patch terms:
 * almost every streaming event translates into a patch against either
 * the list's root id ({@code msg-list-{sid}}) — for full refreshes
 * after a turn — or against individual item ids inside the list
 * (bot-pending placeholder, task cards, thinking cards).
 *
 * <p>Patch shapes follow the renderer contract:
 * <ul>
 *   <li>APPEND with a single-item wrapper {@code UiList} — the
 *       renderer extracts the wrapper's {@code items} into the
 *       existing {@code <ul>} so the list header isn't duplicated.</li>
 *   <li>REPLACE with the rendered {@link UiList} of the entire
 *       component — used when the header (token bar) needs to refresh
 *       alongside body changes.</li>
 *   <li>REMOVE on a wrapper id — drops the surrounding {@code <li>}.</li>
 * </ul>
 */
public final class MessageListComponent implements UiComponent {

    /**
     * Supplies the pre-built sub-agent cards (with their nested child-task
     * trees) for a given parent {@code toolCallId}. Implemented by the
     * controller, which has the session repositories needed to walk the
     * call tree and load each sub-session's history. Returns an empty list
     * when the call spawned no sub-sessions (or sub-agent rendering is
     * disabled — the {@link #NONE} default).
     */
    @FunctionalInterface
    public interface SubAgentTreeProvider {
        /**
         * @param parentToolCallId the parent's tool-call id that spawned the sub-agent(s)
         * @param running          true when the parent has no persisted TOOL_RESULT for
         *                         this call yet — i.e. the sub-agent(s) are still in
         *                         flight (page loaded mid-turn). Drives the running
         *                         marker; the child session's own status is unreliable
         *                         (sessions are never transitioned out of ACTIVE on disk).
         * @param inputJson        the {@code run_agent(s)} call's pretty-printed input
         *                         arguments (the task message etc.), or null. Shown in
         *                         the card so a sub-agent reads like a normal tool call.
         * @param resultText       the persisted tool-result text (the sub-agent's
         *                         answer the parent received), or null while running.
         */
        List<TaskCardComponent> cardsFor(String parentToolCallId, boolean running,
                                         String inputJson, String resultText);

        /** No sub-agent tree available — historic sub-agent calls fall back to a flat card. */
        SubAgentTreeProvider NONE = (id, running, in, out) -> List.of();
    }

    private final SessionId sessionId;
    private final ManagedAgent agent;
    private final List<ManagedMessage> history;
    private final WorkingMemory memory;
    private final SubAgentTreeProvider subAgentTree;
    /** The mapper the tool cards of past turns pretty-print their arguments with. */
    private final ObjectMapper json;
    /** Set when this session was spawned by a parent (sub-agent session) — drives the header link. */
    private SessionId parentSessionId;
    /** This conversation's title, when it has one — the header's subject. */
    private String sessionTitle;
    /** Whether this chat runs on settings of its own, taken from its agent and changed since. */
    private boolean ownSettings;
    /** Bubbled sub-agent approval cards (from the ToolApprovalRepository), rendered after the history. */
    private List<UiList.Item> bubbledApprovalCards = List.of();
    /** The host's overflow menu (parent session, back to agent, memory/trace
     *  dialogs), shown as a "…" button in the header. Built by ChatPage from
     *  the host links; null when the host contributes nothing. */
    private ai.mindconnect.ui.model.UiMenuButton overflow;



    public MessageListComponent(SessionId sessionId, ManagedAgent agent,
                                List<ManagedMessage> history, WorkingMemory memory, ObjectMapper json) {
        this(sessionId, agent, history, memory, SubAgentTreeProvider.NONE, json);
    }

    public MessageListComponent(SessionId sessionId, ManagedAgent agent,
                                List<ManagedMessage> history, WorkingMemory memory,
                                SubAgentTreeProvider subAgentTree, ObjectMapper json) {
        this.sessionId = sessionId;
        this.json = json;
        this.agent = agent;
        this.history = history;
        this.memory = memory;
        this.subAgentTree = subAgentTree != null ? subAgentTree : SubAgentTreeProvider.NONE;
    }

    /**
     * Sets the conversation's title, which then leads the header with the
     * agent beside it as a badge. Pass {@code null} or blank for a chat that
     * has not been titled yet — the agent's name leads instead, which says
     * more about an empty conversation than "New chat" does. Returns
     * {@code this} for fluent chaining.
     */
    public MessageListComponent withSessionTitle(String sessionTitle) {
        this.sessionTitle = sessionTitle;
        return this;
    }

    /**
     * Marks that this chat runs on settings of its own rather than the
     * agent's. The badge says so: the header still names the agent the
     * settings were taken from, but the name would be misleading on its own —
     * what is changed on that agent no longer reaches this chat. Returns
     * {@code this} for fluent chaining.
     */
    public MessageListComponent withOwnSettings(boolean ownSettings) {
        this.ownSettings = ownSettings;
        return this;
    }

    /**
     * Sets the parent session id so the header shows an "↑ Parent Session"
     * link. Pass {@code null} (the default) for top-level, user-initiated
     * sessions. Returns {@code this} for fluent chaining.
     */
    public MessageListComponent withParentSession(SessionId parentSessionId) {
        this.parentSessionId = parentSessionId;
        return this;
    }

    /**
     * Cards for the OPEN sub-agent approval questions of this (root) session
     * — the controller builds them from the {@code ToolApprovalRepository}, the
     * single truth for bubbled requests (nothing about them lives in this
     * conversation's history). Returns {@code this} for fluent chaining.
     */
    public MessageListComponent withBubbledApprovals(List<UiList.Item> cards) {
        this.bubbledApprovalCards = cards != null ? cards : List.of();
        return this;
    }

    /**
     * The "…" menu on the right of the header. It lives on this component —
     * not on the page around it — because the header is re-rendered by every
     * {@code replaceAll()} during a turn, and a menu attached anywhere else
     * would vanish the first time the agent answered.
     */
    public MessageListComponent withOverflow(ai.mindconnect.ui.model.UiMenuButton menu) {
        this.overflow = menu;
        return this;
    }

    @Override
    public String id() {
        return ai.mindconnect.chatui.service.SessionOwnership.channelOf(sessionId);
    }

    @Override
    public UiList render() {
        // The conversation's own header, and the only one on the page. It used
        // to be empty because the chat rendered a second app-shell header
        // above it that named the agent — two title bars where every other
        // screen has one, which is what made the chat look like it came from
        // somewhere else. That header is gone; this one names the conversation.
        //
        // The title leads and the agent follows as a badge: in a conversation
        // the agent is the constant and the title is what tells this one apart
        // from the others — and with the history a closed drawer, the header is
        // the only place that can say which chat you are in. An untitled chat
        // falls back to the agent's name; "New chat" would say nothing at all.
        String agentName = agent == null ? "Chat" : agent.definition().name();
        boolean titled = sessionTitle != null && !sessionTitle.isBlank();
        var list = UiList.of(id(), titled ? sessionTitle : agentName);
        // The icon leads the title, the way every other screen's does — the
        // agent's own where it has one, so the conversation is recognisable
        // as this agent's and not just as "a chat".
        list.icon(agent == null ? "chat" : ChatAgent.icon(agent));
        list.withCssClass("chat-container");
        // The history is a drawer now, opened from here. chat-ui.js owns the
        // click: the drawer is client state, and the server has no opinion
        // about whether a sidebar happens to be open.
        // No cssClass: an icon action does not carry one through to the
        // button. The id is what the stylesheet and chat-ui.js hold on to.
        // Lucide's panel-left pair: a sidebar with an arrow opening out of
        // it — the injected close button shows its mirror-image twin. Plain
        // arrows read as forward/back navigation, which this is not.
        list.action(ai.mindconnect.ui.model.UiAction.icon("chat-history", "Chats")
                .icon("panel-left-open"));
        // Agent badge, token bar and overflow share the headerExtra slot,
        // side by side. The badge only appears when the title has taken over
        // the header — otherwise it would repeat the name standing next to it.
        var tools = ai.mindconnect.ui.model.UiStack.of(id() + "-tools")
                .direction(ai.mindconnect.ui.model.UiStack.Direction.HORIZONTAL)
                .<ai.mindconnect.ui.model.UiStack>withCssClass("chat-header-tools");
        // Titled: the badge names the agent, because the header names the
        // conversation. Untitled: the header already names the agent, so the
        // badge is only worth drawing when there is something else to say —
        // and settings of its own are exactly that, on the chat where the
        // header would otherwise claim the agent's.
        String badge = titled
                ? (ownSettings ? agentName + " · own settings" : agentName)
                : (ownSettings ? "own settings" : null);
        if (badge != null) {
            tools.child(ai.mindconnect.ui.model.UiText.of(id() + "-agent", badge)
                    .<ai.mindconnect.ui.model.UiText>withCssClass("chat-agent-badge"));
        }
        tools.child(new TokenUsageComponent(id(), memory).render());
        if (overflow != null) tools.child(overflow);
        list.headerExtra(tools);

        // Sort by sequenceNum to be safe — persisted ordering should already
        // be correct but the component does not trust upstream.
        List<ManagedMessage> sorted = history.stream()
                .sorted(Comparator.comparingLong(ManagedMessage::sequence))
                .toList();

        List<ManagedMessage> chatMessages = sorted.stream()
                .filter(m -> m.message().type() == TurnMessage.Type.USER
                        || m.message().type() == TurnMessage.Type.ASSISTANT)
                .toList();

        if (chatMessages.isEmpty()) {
            addWelcomeOrEmpty(list);
            return list;
        }

        // Group tool/task messages between consecutive agent CHAT messages.
        // For each agent CHAT, render all TOOL_CALL/TOOL_RESULT messages
        // that came after the previous CHAT and before this one as their
        // own collapsible task card BEFORE the agent message — so the flow
        // reads top-to-bottom (user → tools → answer), Claude-style.
        long prevAgentSeq = -1;
        for (ManagedMessage m : chatMessages) {
            boolean isUser = m.message().type() == TurnMessage.Type.USER;
            // Before a user message too: a turn that was cancelled or failed has
            // tool calls but no answer, and its cards belong above the next question.
            List<TaskCardComponent> tasks = toolCallHistory().buildHistoricTaskCards(sorted, prevAgentSeq, m.sequence());
            for (TaskCardComponent t : tasks) {
                // Reuse the wrapper render to get the same <li> shape.
                list.item(((UiList) t.render()).getItems().get(0));
            }
            if (!isUser) {
                // The thought that led to this answer sits right above it,
                // after the tools — where it was while the turn streamed.
                Thoughts.of(m).ifPresent(thought ->
                        list.item(((UiList) Thoughts.card(m, thought).render()).getItems().get(0)));
            }
            list.item(messageItem(m, isUser));
            prevAgentSeq = m.sequence();
        }
        // The IN-FLIGHT turn's activity: task messages after the last CHAT
        // have no agent answer to group under yet — render them anyway, or a
        // mid-turn rebuild (approval answered, page reloaded) would make the
        // running tool and sub-agent cards vanish until the turn ends.
        for (TaskCardComponent t : toolCallHistory().buildHistoricTaskCards(sorted, prevAgentSeq, Integer.MAX_VALUE)) {
            list.item(((UiList) t.render()).getItems().get(0));
        }
        // Open approval questions live ONLY in the ToolApprovalRepository now
        // (the gate parks the tool task and registers the card there) — the
        // controller hands them in, rendered after the history.
        bubbledApprovalCards.forEach(list::item);
        return list;
    }


    /**
     * APPEND a visible failure notice — a turn that FAILED (context overflow,
     * backend error) must say so in the chat, not just stop the spinner. Not
     * persisted: the failure lives on the task record; this is the live face
     * of it.
     */
    public UiPatch.Operation appendErrorNotice(String message) {
        String id = "turn-error-" + System.nanoTime();
        var wrapper = UiList.of(id + "-wrapper", null);
        wrapper.item(UiList.Item.of(id, "Error")
                .content(UiMarkdown.of(id + "-md",
                                "⚠️ **The turn failed:** " + MarkdownText.safe(message))
                        .withCssClass("bot-message error-message")));
        return UiPatch.Operation.append(id(), wrapper);
    }

    /**
     * APPEND the note that the user stopped the turn. A cancel is the user's own choice, not a
     * failure, so it reads as a plain note, never as an error. Not persisted, as the error notice.
     */
    public UiPatch.Operation appendCancelledNotice() {
        String id = "turn-cancelled-" + System.nanoTime();
        var wrapper = UiList.of(id + "-wrapper", null);
        wrapper.item(UiList.Item.of(id, "Cancelled")
                .content(UiMarkdown.of(id + "-md", "The turn was cancelled.")
                        .withCssClass("bot-message")));
        return UiPatch.Operation.append(id(), wrapper);
    }

    /** APPEND the live approval card — the stream-side twin of the historic render. */
    public UiPatch.Operation appendApprovalCard(UiList.Item card) {
        var wrapper = UiList.of("approval-wrapper-" + card.getId(), null);
        wrapper.item(card);
        return UiPatch.Operation.append(id(), wrapper);
    }

    /**
     * APPEND the note that an approval timed out: nobody answered within the time limit, so the
     * call was rejected. Its card is gone by then, and without the note the chat would not say why
     * the agent went on without the tool. Not persisted, as the error notice.
     */
    public UiPatch.Operation appendApprovalTimedOutNotice(String callId) {
        String id = "approval-timed-out-" + callId;
        var wrapper = UiList.of(id + "-wrapper", null);
        wrapper.item(UiList.Item.of(id, "Approval timed out")
                .content(UiMarkdown.of(id + "-md",
                                "Nobody answered the approval in time, so the tool call was rejected.")
                        .withCssClass("bot-message")));
        return UiPatch.Operation.append(id(), wrapper);
    }

    /**
     * REMOVE an answered approval card, in both shapes it can have: the
     * wrapper the live stream appended, or the bare item of a rendered list.
     * An id that is not on the page is skipped.
     */
    public static UiPatch removeApprovalCard(String callId) {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove("approval-wrapper-approval-" + callId))
                .patch(UiPatch.Operation.remove("approval-" + callId));
    }

    // ── Patch operations ───────────────────────────────────────────────────

    /**
     * REPLACE on the list root. Used after a turn finishes (streaming or
     * non-streaming): rebuilds the full list from persisted history so the
     * live bot-pending placeholder and live task cards get swapped for
     * the final assistant message and its historic task cards. The token
     * bar in the title refreshes at the same time.
     */
    public UiPatch.Operation replaceAll() {
        return UiPatch.Operation.replace(id(), render());
    }

    /**
     * APPEND a synthetic user-message item. The id is temporary (epoch
     * milliseconds) and only matters until the next {@link #replaceAll()}
     * — which is fine because the streaming chat always replaces the
     * whole list at the end of the turn.
     *
     * @param body the bubble's markdown, attachments and pictures included —
     *             see {@link MessageComponent#userBubble}
     */
    public UiPatch.Operation appendUserMessage(String body) {
        String tempId = "user-msg-" + System.currentTimeMillis();
        String time = DT_FMT.format(java.time.Instant.now());
        var wrapper = UiList.of("user-item-" + tempId, null);
        wrapper.item(UiList.Item.of(tempId, "You  [" + time + "]")
                .content(UiMarkdown.of(tempId + "-md", body)
                        .<UiMarkdown>withCssClass("user-message")));
        return UiPatch.Operation.append(id(), wrapper);
    }

    /**
     * APPEND the bot-pending placeholder used as the streaming target.
     * Subsequent token deltas REPLACE the placeholder's body (via
     * {@link #replaceBotPending(String, String)}).
     */
    public UiPatch.Operation appendBotPending(String pendingId, String agentName) {
        String time = DT_FMT.format(java.time.Instant.now());
        var wrapper = UiList.of("bot-pending-wrapper", null);
        wrapper.item(UiList.Item.of(pendingId, agentName + "  [" + time + "]")
                .content(UiMarkdown.of(pendingBodyId(pendingId), "…")
                        .<UiMarkdown>withCssClass("bot-message")));
        return UiPatch.Operation.append(id(), wrapper);
    }

    /**
     * The id of the pending reply's BODY, distinct from the list item that
     * holds it. They used to share one id, and a REPLACE resolves the
     * outermost match — so the first token replaced the whole {@code <li>}
     * with a bare markdown div. The reply then sat directly in the
     * {@code <ul>}, losing the list item's width and spacing until the turn
     * ended and the page was rebuilt from history. Same convention the
     * persisted messages use: item id, and {@code msg-} + it for the body.
     */
    private static String pendingBodyId(String pendingId) {
        return "msg-" + pendingId;
    }

    /**
     * REPLACE the bot-pending markdown body with the current cumulative
     * text. The pendingId is the same id used by
     * {@link #appendBotPending(String, String)}.
     */
    public UiPatch.Operation replaceBotPending(String pendingId, String cumulativeText) {
        return UiPatch.Operation.replace(pendingBodyId(pendingId),
                UiMarkdown.of(pendingBodyId(pendingId), MarkdownText.safe(cumulativeText))
                        .<UiMarkdown>withCssClass("bot-message"));
    }

    /**
     * The typing bubble: an assistant-side bubble holding nothing but three
     * dots that pulse one after another, the way a messenger shows that the
     * other side is typing. It stands in for the reply between the user's
     * message and the first token, and goes when the reply starts.
     *
     * <p>It is a {@link ai.mindconnect.ui.model.UiSpinner} underneath —
     * which is what it is, a busy indicator, and what gives it
     * {@code role="status"} and its accessible name — dressed as the dots by
     * the chat stylesheet ({@code .chat-typing}), which also keeps them still
     * for a reader who asked for reduced motion. The row around it carries
     * the id, so a REMOVE takes the whole row.
     *
     * <p>It is not a list item. The page puts it after the list, in the
     * scroll pane, so it stays at the bottom of the conversation — where the
     * reply will appear — however many cards a tool call appends above it
     * while the model is working (see {@code ChatPage#streamStart}).
     */
    public static ai.mindconnect.ui.model.UiNode typingIndicator(String typingId) {
        var uiSpinner = new ai.mindconnect.ui.model.UiSpinner();
        uiSpinner.setTitle("The assistant is typing");
        return ai.mindconnect.ui.model.UiStack.of(typingId)
                .child(uiSpinner.withCssClass("chat-typing"))
                .withCssClass("chat-typing-row");
    }

    /**
     * REPLACE a thinking card's body with the reasoning so far. Targets the
     * body alone, not the card, so the reader's open/closed choice survives
     * every delta — same shape as {@link #replaceBotPending(String, String)}.
     */
    public UiPatch.Operation replaceThinkingBody(String nodeId, String cumulativeText) {
        return UiPatch.Operation.replace(TaskCardComponent.bodyId(nodeId),
                TaskCardComponent.thinkingBody(nodeId, cumulativeText));
    }

    /** APPEND a task card to the list (running / done / failed variants). */
    public UiPatch.Operation appendTaskCard(TaskCardComponent card) {
        return UiPatch.Operation.append(id(), card.render());
    }

    /**
     * APPEND a task card into a nested sub-agent child list rather than the
     * top-level message list. {@code childListId} is the id of the
     * sub-agent card's nested {@code <ul>}-bearing list
     * ({@link TaskCardComponent#childListId(String)}); the renderer's
     * append-into-list path drops the card's {@code <li>} straight into
     * that list's {@code <ul>}, so the card nests under its sub-agent.
     */
    public UiPatch.Operation appendTaskCardInto(String childListId, TaskCardComponent card) {
        return UiPatch.Operation.append(childListId, card.render());
    }

    /**
     * Update a task card in place: its summary and its body, each on its own
     * id — see {@link TaskCardComponent#updateInPlace()} for why not the
     * {@code <li>} as a whole.
     */
    public List<UiPatch.Operation> replaceTaskCard(TaskCardComponent card) {
        return card.updateInPlace();
    }

    // ── Internal: welcome / empty ──────────────────────────────────────────


    private void addWelcomeOrEmpty(UiList list) {
        String welcome = agent.welcomeMessage().orElse(null);
        if (welcome != null && !welcome.isBlank()) {
            list.item(UiList.Item.of("welcome", agent.definition().name())
                    .content(UiMarkdown.of("welcome-md", welcome)));
        } else {
            list.item(UiList.Item.of("empty", "No messages yet")
                    .description("Type a message below to start the conversation."));
        }
    }


    // ── Internal: historic task cards ──────────────────────────────────────

    /**
     * Builds every tool / sub-agent card across this component's full
     * history, in order. Used to render a <em>sub-session's</em> activity
     * as the nested body of its parent's sub-agent card — there's no
     * user-turn interleaving to respect inside a sub-session, so the whole
     * range is taken at once. Sub-agent calls recurse through this
     * component's {@link SubAgentTreeProvider}.
     */
    public List<TaskCardComponent> allHistoricTaskCards() {
        List<ManagedMessage> sorted = history.stream()
                .sorted(Comparator.comparingLong(ManagedMessage::sequence))
                .toList();
        return toolCallHistory().buildHistoricTaskCards(sorted, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    /** The final assistant CHAT text in this component's history, or {@code null}. */
    public String lastAssistantText() {
        return lastAssistantMessage().map(m -> m.message().text()).orElse(null);
    }

    /**
     * The card for the thought behind the final assistant answer, when it
     * carried one — what a sub-agent's nested tree shows ahead of its answer,
     * since that tree is built from task cards and never runs {@link #render()}.
     */
    public java.util.Optional<TaskCardComponent> lastAssistantThinkingCard() {
        return lastAssistantMessage().flatMap(m -> Thoughts.of(m).map(thought -> Thoughts.card(m, thought)));
    }

    private java.util.Optional<ManagedMessage> lastAssistantMessage() {
        return history.stream()
                .filter(m -> m.message().type() == TurnMessage.Type.ASSISTANT)
                .max(Comparator.comparingLong(ManagedMessage::sequence));
    }

    // ── Internal: the pieces this list is assembled from ───────────────────

    /** One message, rendered by its own component. */
    private UiList.Item messageItem(ManagedMessage m, boolean isUser) {
        return new MessageComponent(sessionId, agent, m, isUser, DT_FMT).item();
    }

    /** Rebuilds the tool cards of a past turn. */
    private ToolCallHistory toolCallHistory() {
        return new ToolCallHistory(sessionId, subAgentTree, json);
    }
}
