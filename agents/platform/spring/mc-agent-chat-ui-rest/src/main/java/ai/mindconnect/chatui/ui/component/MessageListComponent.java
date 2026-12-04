package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.chatui.service.SessionOwnership;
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

import static ai.mindconnect.chatui.ui.SessionViewTextFormatter.DT_FMT;

/**
 * The conversation list of a chat page: the message history interleaved with
 * the task cards rebuilt from persisted tool calls, plus the patches a
 * streaming turn applies to it.
 *
 * <p>APPENDs carry a single-item wrapper {@code UiList}, whose items the
 * renderer moves into the existing {@code <ul>} so the header is not
 * duplicated.
 */
public final class MessageListComponent implements UiComponent {

    /**
     * What only the runtime knows of a session's stored messages: the sub-agent cards, with their
     * nested trees, for a parent tool call, whether the turn that made a call is under way, and
     * whether a turn was cancelled.
     */
    @FunctionalInterface
    public interface StoredCallReader {
        /**
         * @param parentToolCallId the parent's tool-call id that spawned the sub-agent(s)
         * @param inputJson        the {@code run_agent(s)} call's pretty-printed arguments, or null
         * @param resultText       what the parent received as the call's result, or null while it has none
         * @return empty when the call spawned no sub-sessions
         */
        List<TaskCardComponent> cardsFor(String parentToolCallId, String inputJson, String resultText);

        /**
         * Whether the turn that wrote this message of tool calls is the session's turn under way: only
         * its calls without a result still run. None is, where nobody says so.
         */
        default boolean underWay(TurnMessage message) {
            return false;
        }

        /**
         * Whether the turn that wrote this message was cancelled: the list says so under what the
         * turn left. None was, where nobody says so.
         */
        default boolean cancelled(TurnMessage message) {
            return false;
        }

        /** Historic sub-agent calls fall back to a flat card. */
        StoredCallReader NONE = (id, in, out) -> List.of();
    }

    /** What the header's badge says of a chat that changed its copy of the agent. */
    public static final String CHANGED_IN_SESSION = "changed in this chat";

    private final SessionId sessionId;
    private final ManagedAgent agent;
    private final List<ManagedMessage> history;
    private final WorkingMemory memory;
    private final StoredCallReader callReader;
    private final ObjectMapper json;
    /** Set for a sub-agent session. */
    private SessionId parentSessionId;
    private String sessionTitle;
    /** Whether this chat changed its copy of the agent since it began. */
    private boolean changedInSession;
    /** Open approval cards, rendered after the history. */
    private List<UiList.Item> bubbledApprovalCards = List.of();
    /** {@code null} when the host contributes nothing. */
    private ai.mindconnect.ui.model.UiMenuButton overflow;

    public MessageListComponent(SessionId sessionId, ManagedAgent agent,
                                List<ManagedMessage> history, WorkingMemory memory,
                                StoredCallReader callReader, ObjectMapper json) {
        this.sessionId = sessionId;
        this.json = json;
        this.agent = agent;
        this.history = history;
        this.memory = memory;
        this.callReader = callReader != null ? callReader : StoredCallReader.NONE;
    }

    /** {@code null} or blank for an untitled chat: the agent's name leads instead. */
    public MessageListComponent withSessionTitle(String sessionTitle) {
        this.sessionTitle = sessionTitle;
        return this;
    }

    /** The badge then says so: the agent's name alone would claim the agent's own settings. */
    public MessageListComponent withChangedInSession(boolean changedInSession) {
        this.changedInSession = changedInSession;
        return this;
    }

    /** {@code null} for a top-level session. */
    public MessageListComponent withParentSession(SessionId parentSessionId) {
        this.parentSessionId = parentSessionId;
        return this;
    }

    /**
     * The open approval questions of the session tree, built from what the turn service lists.
     * The history draws no question, open or answered: an answered one leaves its call's card
     * and result, as it did while the page was open.
     */
    public MessageListComponent withBubbledApprovals(List<UiList.Item> cards) {
        this.bubbledApprovalCards = cards != null ? cards : List.of();
        return this;
    }

    /**
     * Lives on this component because the header is re-rendered by every
     * {@code replaceAll()} during a turn; a menu attached anywhere else would
     * vanish the first time the agent answered.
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
        // The title leads and the agent follows as a badge: with the history a
        // closed drawer, the header is the only place that says which chat you
        // are in. An untitled chat falls back to the agent's name.
        String agentName = agent == null ? "Chat" : agent.definition().name();
        boolean titled = sessionTitle != null && !sessionTitle.isBlank();
        var list = UiList.of(id(), titled ? sessionTitle : agentName);
        list.icon(agent == null ? "chat" : ChatAgent.icon(agent));
        list.withCssClass("chat-container");
        // chat-ui.js owns the click: the drawer is client state. An icon
        // action carries no cssClass, so the id is what the stylesheet holds on to.
        list.action(ai.mindconnect.ui.model.UiAction.icon("chat-history", "Chats")
                .icon("panel-left-open"));
        var tools = ai.mindconnect.ui.model.UiStack.of(id() + "-tools")
                .direction(ai.mindconnect.ui.model.UiStack.Direction.HORIZONTAL)
                .<ai.mindconnect.ui.model.UiStack>withCssClass("chat-header-tools");
        // Untitled, the header already names the agent; the badge then only
        // says "changed in this chat", where the header would otherwise claim the agent's settings.
        String badge = titled
                ? (changedInSession ? agentName + " · " + CHANGED_IN_SESSION : agentName)
                : (changedInSession ? CHANGED_IN_SESSION : null);
        if (badge != null) {
            tools.child(ai.mindconnect.ui.model.UiText.of(id() + "-agent", badge)
                    .<ai.mindconnect.ui.model.UiText>withCssClass("chat-agent-badge"));
        }
        tools.child(new TokenUsageComponent(id(), memory).render());
        if (overflow != null) tools.child(overflow);
        list.headerExtra(tools);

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

        // The tool cards of a turn go before its answer: user, tools, answer.
        long prevAgentSeq = -1;
        TurnMessage previous = null;
        for (ManagedMessage m : chatMessages) {
            boolean isUser = m.message().type() == TurnMessage.Type.USER;
            // Before a user message too: a turn that was cancelled or failed has
            // tool calls but no answer, and its cards belong above the next question.
            List<TaskCardComponent> tasks = toolCallHistory().buildHistoricTaskCards(sorted, prevAgentSeq, m.sequence());
            for (TaskCardComponent t : tasks) {
                list.item(((UiList) t.render()).getItems().get(0));
            }
            // Under all a cancelled turn left, above the turn after it.
            if (previous != null && !java.util.Objects.equals(previous.turnId(), m.message().turnId())
                    && callReader.cancelled(previous)) {
                list.item(ToolCallHistory.cancelledNotice(previous.turnId()));
            }
            previous = m.message();
            if (!isUser) {
                // The thought sits above the answer, after the tools, as it did while streaming.
                Thoughts.of(m).ifPresent(thought ->
                        list.item(((UiList) Thoughts.card(m, thought).render()).getItems().get(0)));
            }
            list.item(messageItem(m, isUser));
            prevAgentSeq = m.sequence();
        }
        // The in-flight turn's cards have no answer yet; without them a
        // mid-turn rebuild would make the running cards vanish.
        for (TaskCardComponent t : toolCallHistory().buildHistoricTaskCards(sorted, prevAgentSeq, Integer.MAX_VALUE)) {
            list.item(((UiList) t.render()).getItems().get(0));
        }
        if (callReader.cancelled(previous)) {
            list.item(ToolCallHistory.cancelledNotice(previous.turnId()));
        }
        bubbledApprovalCards.forEach(list::item);
        return list;
    }

    /**
     * A failed turn must say so in the chat, not just stop the spinner. Not
     * persisted: the failure lives on the task record.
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
     * That a turn was cancelled, said under what is drawn of it while its calls are not all closed
     * in the store: the item {@link #render()} ends the turn with ({@link ToolCallHistory#cancelledNotice}).
     */
    public UiPatch.Operation appendCancelledNotice(UiList.Item notice) {
        var wrapper = UiList.of(notice.getId() + "-wrapper", null);
        wrapper.item(notice);
        return UiPatch.Operation.append(id(), wrapper);
    }

    /**
     * Static, as the card is: it is drawn in a chat with or without a turn of the chat under way.
     * A question has one card, named by the call that asks: the card a page has of it already —
     * rendered with the list, or appended before — goes as this one comes, so a question drawn
     * once when it is told and again from the list of open ones stands on the page once.
     */
    public static UiPatch appendApprovalCard(SessionId chat, UiList.Item card) {
        String wrapperId = "approval-wrapper-" + card.getId();
        var wrapper = UiList.of(wrapperId, null);
        wrapper.item(card);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(wrapperId))
                .patch(UiPatch.Operation.remove(card.getId()))
                .patch(UiPatch.Operation.append(SessionOwnership.channelOf(chat), wrapper));
    }

    /**
     * The card is gone by then; without the note the chat would not say why
     * the agent went on without the tool. Not persisted.
     */
    public static UiPatch.Operation appendApprovalTimedOutNotice(SessionId chat, String callId) {
        String id = "approval-timed-out-" + callId;
        var wrapper = UiList.of(id + "-wrapper", null);
        wrapper.item(UiList.Item.of(id, "Approval timed out")
                .content(UiMarkdown.of(id + "-md",
                                "Nobody answered the approval in time, so the tool call was rejected.")
                        .withCssClass("bot-message")));
        return UiPatch.Operation.append(SessionOwnership.channelOf(chat), wrapper);
    }

    /**
     * In both shapes the card can have: the wrapper the live stream appended,
     * or the bare item of a rendered list.
     */
    public static UiPatch removeApprovalCard(String callId) {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove("approval-wrapper-approval-" + callId))
                .patch(UiPatch.Operation.remove("approval-" + callId));
    }

    /** Rebuilds the list from persisted history once a turn ends, swapping the live cards for the stored ones. */
    public UiPatch.Operation replaceAll() {
        return UiPatch.Operation.replace(id(), render());
    }

    /** The look of what a sub-agent said into this chat: not the user's bubble. */
    public static final String SUB_AGENT_CSS = "bot-message sub-agent-message";

    /**
     * A message said while the page is open: the user's, or a sub-agent's into the running turn. The
     * temporary id only matters until the {@link #replaceAll()} at the end of the turn.
     *
     * @param body the bubble's markdown, see {@link MessageComponent#userBubble}
     */
    public UiPatch.Operation appendSaid(String speaker, String body, String css) {
        String tempId = "user-msg-" + System.currentTimeMillis();
        String time = DT_FMT.format(java.time.Instant.now());
        var wrapper = UiList.of("user-item-" + tempId, null);
        wrapper.item(UiList.Item.of(tempId, speaker + "  [" + time + "]")
                .content(UiMarkdown.of(tempId + "-md", body)
                        .<UiMarkdown>withCssClass(css)));
        return UiPatch.Operation.append(id(), wrapper);
    }

    /** The streaming target; token deltas REPLACE its body ({@link #replaceBotPending}). */
    public UiPatch.Operation appendBotPending(String pendingId, String agentName) {
        String time = DT_FMT.format(java.time.Instant.now());
        var wrapper = UiList.of("bot-pending-wrapper", null);
        wrapper.item(UiList.Item.of(pendingId, agentName + "  [" + time + "]")
                .content(UiMarkdown.of(pendingBodyId(pendingId), "…")
                        .<UiMarkdown>withCssClass("bot-message")));
        return UiPatch.Operation.append(id(), wrapper);
    }

    /**
     * Distinct from the item's id: a REPLACE resolves the outermost match, so
     * a shared id would swap the whole {@code <li>}. Same convention as the
     * persisted messages.
     */
    private static String pendingBodyId(String pendingId) {
        return "msg-" + pendingId;
    }

    public UiPatch.Operation replaceBotPending(String pendingId, String cumulativeText) {
        return UiPatch.Operation.replace(pendingBodyId(pendingId),
                UiMarkdown.of(pendingBodyId(pendingId), MarkdownText.safe(cumulativeText))
                        .<UiMarkdown>withCssClass("bot-message"));
    }

    /**
     * The typing bubble that stands in for the reply until the first token. A
     * {@link ai.mindconnect.ui.model.UiSpinner} underneath, for
     * {@code role="status"} and its accessible name; the row carries the id,
     * so a REMOVE takes the whole row.
     *
     * <p>Not a list item: placed after the list, it stays at the bottom however
     * many cards a tool call appends above it.
     */
    public static ai.mindconnect.ui.model.UiNode typingIndicator(String typingId) {
        var uiSpinner = new ai.mindconnect.ui.model.UiSpinner();
        uiSpinner.setTitle("The assistant is typing");
        return ai.mindconnect.ui.model.UiStack.of(typingId)
                .child(uiSpinner.withCssClass("chat-typing"))
                .withCssClass("chat-typing-row");
    }

    /** Targets the body alone, so the reader's open/closed choice survives every delta. */
    public UiPatch.Operation replaceThinkingBody(String nodeId, String cumulativeText) {
        return UiPatch.Operation.replace(TaskCardComponent.bodyId(nodeId),
                TaskCardComponent.thinkingBody(nodeId, cumulativeText));
    }

    public UiPatch.Operation appendTaskCard(TaskCardComponent card) {
        return UiPatch.Operation.append(id(), card.render());
    }

    /** @param childListId the sub-agent card's nested list ({@link TaskCardComponent#childListId(String)}) */
    public UiPatch.Operation appendTaskCardInto(String childListId, TaskCardComponent card) {
        return UiPatch.Operation.append(childListId, card.render());
    }

    public List<UiPatch.Operation> replaceTaskCard(TaskCardComponent card) {
        return card.updateInPlace();
    }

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

    /**
     * Every card across the whole history, for a sub-session's nested tree:
     * a sub-session has no user turns to interleave with.
     */
    public List<TaskCardComponent> allHistoricTaskCards() {
        List<ManagedMessage> sorted = history.stream()
                .sorted(Comparator.comparingLong(ManagedMessage::sequence))
                .toList();
        return toolCallHistory().buildHistoricTaskCards(sorted, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    /** {@code null} when there is none. */
    public String lastAssistantText() {
        return lastAssistantMessage().map(m -> m.message().text()).orElse(null);
    }

    /**
     * For a sub-agent's nested tree, which is built from task cards and never
     * runs {@link #render()}.
     */
    public java.util.Optional<TaskCardComponent> lastAssistantThinkingCard() {
        return lastAssistantMessage().flatMap(m -> Thoughts.of(m).map(thought -> Thoughts.card(m, thought)));
    }

    private java.util.Optional<ManagedMessage> lastAssistantMessage() {
        return history.stream()
                .filter(m -> m.message().type() == TurnMessage.Type.ASSISTANT)
                .max(Comparator.comparingLong(ManagedMessage::sequence));
    }

    private UiList.Item messageItem(ManagedMessage m, boolean isUser) {
        return new MessageComponent(sessionId, agent, m, isUser, DT_FMT).item();
    }

    private ToolCallHistory toolCallHistory() {
        return new ToolCallHistory(sessionId, callReader, json);
    }
}
