package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPatch;

import java.util.Comparator;
import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.agent.SessionId;

import static ai.mindconnect.agent.ui.shared.SessionTextFormat.DT_FMT;

/**
 * The conversation list of a chat page: the message history interleaved with
 * the task cards rebuilt from persisted tool calls, plus the patches a
 * streaming turn applies to it.
 */
public final class MessageListComponent implements UiComponent {

    @FunctionalInterface
    public interface StoredCallReader {
        List<TaskCardComponent> cardsFor(String parentToolCallId, String inputJson, String resultText);

        default boolean underWay(TurnMessage message) {
            return false;
        }

        default boolean cancelled(TurnMessage message) {
            return false;
        }

        StoredCallReader NONE = (id, in, out) -> List.of();
    }

    public static final String CHANGED_IN_SESSION = "changed in this chat";

    private final SessionId sessionId;
    private final ManagedAgent agent;
    private final List<ManagedMessage> history;
    private final WorkingMemory memory;
    private final StoredCallReader callReader;
    private final ObjectMapper json;
    private SessionId parentSessionId;
    private String sessionTitle;
    private boolean changedInSession;
    private ai.mindconnect.ui.model.UiMenuButton overflow;
    private boolean historyToggle = true;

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

    public MessageListComponent withSessionTitle(String sessionTitle) {
        this.sessionTitle = sessionTitle;
        return this;
    }

    public MessageListComponent withChangedInSession(boolean changedInSession) {
        this.changedInSession = changedInSession;
        return this;
    }

    public MessageListComponent withParentSession(SessionId parentSessionId) {
        this.parentSessionId = parentSessionId;
        return this;
    }

    public MessageListComponent withOverflow(ai.mindconnect.ui.model.UiMenuButton menu) {
        this.overflow = menu;
        return this;
    }

    public MessageListComponent withHistoryToggle(boolean historyToggle) {
        this.historyToggle = historyToggle;
        return this;
    }

    @Override
    public String id() {
        return SessionOwnership.channelOf(sessionId);
    }

    @Override
    public UiList render() {
        String agentName = agent == null ? "Chat" : agent.definition().name();
        boolean titled = sessionTitle != null && !sessionTitle.isBlank();
        var list = UiList.of(id(), titled ? sessionTitle : agentName);
        list.icon(agent == null ? "chat" : ChatAgent.icon(agent));
        list.withCssClass("chat-container");
        if (historyToggle) {
            list.action(ai.mindconnect.ui.model.UiAction.icon("chat-history", "Chats")
                    .icon("panel-left-open"));
        }
        var tools = ai.mindconnect.ui.model.UiStack.of(id() + "-tools")
                .direction(ai.mindconnect.ui.model.UiStack.Direction.HORIZONTAL)
                .<ai.mindconnect.ui.model.UiStack>withCssClass("chat-header-tools");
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
                        || m.message().type() == TurnMessage.Type.ASSISTANT
                        || m.message().type() == TurnMessage.Type.TOOL_CALL && !m.message().text().isBlank())
                .toList();

        if (chatMessages.isEmpty()) {
            addWelcomeOrEmpty(list);
            return list;
        }

        long prevAgentSeq = -1;
        TurnMessage previous = null;
        for (ManagedMessage m : chatMessages) {
            boolean isUser = m.message().type() == TurnMessage.Type.USER;
            List<TaskCardComponent> tasks = toolCallHistory().buildHistoricTaskCards(sorted, prevAgentSeq, m.sequence());
            for (TaskCardComponent t : tasks) {
                list.item(((UiList) t.render()).getItems().get(0));
            }
            if (previous != null && !java.util.Objects.equals(previous.turnId(), m.message().turnId())
                    && callReader.cancelled(previous)) {
                list.item(ToolCallHistory.cancelledNotice(previous.turnId()));
            }
            previous = m.message();
            if (!isUser) {
                StoredThinking.of(m).ifPresent(thought ->
                        list.item(((UiList) StoredThinking.card(m, thought).render()).getItems().get(0)));
            }
            list.item(messageItem(m, isUser));
            prevAgentSeq = m.message().type() == TurnMessage.Type.TOOL_CALL ? m.sequence() - 1 : m.sequence();
        }
        for (TaskCardComponent t : toolCallHistory().buildHistoricTaskCards(sorted, prevAgentSeq, Integer.MAX_VALUE)) {
            list.item(((UiList) t.render()).getItems().get(0));
        }
        if (callReader.cancelled(previous)) {
            list.item(ToolCallHistory.cancelledNotice(previous.turnId()));
        }
        return list;
    }

    public UiPatch.Operation appendErrorNotice(String message) {
        String id = "turn-error-" + System.nanoTime();
        var wrapper = UiList.of(id + "-wrapper", null);
        wrapper.item(UiList.Item.of(id, "Error")
                .content(UiMarkdown.of(id + "-md",
                                "⚠️ **The turn failed:** " + MarkdownText.safe(message))
                        .withCssClass("bot-message error-message")));
        return UiPatch.Operation.append(id(), wrapper);
    }

    public UiPatch.Operation appendCancelledNotice(UiList.Item notice) {
        var wrapper = UiList.of(notice.getId() + "-wrapper", null);
        wrapper.item(notice);
        return UiPatch.Operation.append(id(), wrapper);
    }

    public UiPatch.Operation replaceAll() {
        return UiPatch.Operation.replace(id(), render());
    }

    public static final String SUB_AGENT_CSS = "bot-message sub-agent-message";

    public UiPatch.Operation appendSaid(String speaker, String body, String css) {
        String tempId = "user-msg-" + System.currentTimeMillis();
        String time = DT_FMT.format(java.time.Instant.now());
        var wrapper = UiList.of("user-item-" + tempId, null);
        wrapper.item(UiList.Item.of(tempId, speaker + "  [" + time + "]")
                .content(UiMarkdown.of(tempId + "-md", body)
                        .<UiMarkdown>withCssClass(css)));
        return UiPatch.Operation.append(id(), wrapper);
    }

    public UiPatch.Operation appendBotPending(String pendingId, String agentName) {
        String time = DT_FMT.format(java.time.Instant.now());
        var wrapper = UiList.of("bot-pending-wrapper", null);
        wrapper.item(UiList.Item.of(pendingId, agentName + "  [" + time + "]")
                .content(UiMarkdown.of(pendingBodyId(pendingId), "…")
                        .<UiMarkdown>withCssClass("bot-message")));
        return UiPatch.Operation.append(id(), wrapper);
    }

    private static String pendingBodyId(String pendingId) {
        return "msg-" + pendingId;
    }

    public UiPatch.Operation replaceBotPending(String pendingId, String cumulativeText) {
        return UiPatch.Operation.replace(pendingBodyId(pendingId),
                UiMarkdown.of(pendingBodyId(pendingId), MarkdownText.safe(cumulativeText))
                        .<UiMarkdown>withCssClass("bot-message"));
    }

    public static ai.mindconnect.ui.model.UiNode typingIndicator(String typingId) {
        var uiSpinner = new ai.mindconnect.ui.model.UiSpinner();
        uiSpinner.setTitle("The assistant is typing");
        return ai.mindconnect.ui.model.UiStack.of(typingId)
                .child(uiSpinner.withCssClass("chat-typing"))
                .withCssClass("chat-typing-row");
    }

    public UiPatch.Operation replaceThinkingBody(String nodeId, String cumulativeText) {
        return UiPatch.Operation.replace(TaskCardComponent.bodyId(nodeId),
                TaskCardComponent.thinkingBody(nodeId, cumulativeText));
    }

    public UiPatch.Operation appendTaskCard(TaskCardComponent card) {
        return UiPatch.Operation.append(id(), card.render());
    }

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

    public List<TaskCardComponent> allHistoricTaskCards() {
        List<ManagedMessage> sorted = history.stream()
                .sorted(Comparator.comparingLong(ManagedMessage::sequence))
                .toList();
        return toolCallHistory().buildHistoricTaskCards(sorted, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    public String lastAssistantText() {
        return lastAssistantMessage().map(m -> m.message().text()).orElse(null);
    }

    public java.util.Optional<TaskCardComponent> lastAssistantThinkingCard() {
        return lastAssistantMessage().flatMap(m -> StoredThinking.of(m).map(thought -> StoredThinking.card(m, thought)));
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
