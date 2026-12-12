package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.component.MessageListComponent;
import ai.mindconnect.agent.chat.ui.component.TaskCardComponent;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiList;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Chat UI: reads the stored tool calls of a session for its page — the card trees of the sub-agents they
 * called, running until the sub-agent's turn has ended, and whether a call is under way or was cancelled.
 */
final class SubAgentCardFactory {

    private static final Logger log = LoggerFactory.getLogger(SubAgentCardFactory.class);

    private final SessionManagement sessionManagement;
    private final PluginRegistry registry;
    private final ObjectMapper objectMapper;

    SubAgentCardFactory(SessionManagement sessionManagement, PluginRegistry registry, ObjectMapper objectMapper) {
        this.sessionManagement = sessionManagement;
        this.registry = registry;
        this.objectMapper = objectMapper;
    }

    MessageListComponent.StoredCallReader reader(SessionId session, TurnId underWay) {
        return new MessageListComponent.StoredCallReader() {
            @Override
            public List<TaskCardComponent> cardsFor(String toolCallId, String inputJson, String resultText) {
                return cards(session, toolCallId, inputJson, resultText);
            }

            @Override
            public boolean underWay(TurnMessage message) {
                return underWay != null && underWay.equals(message.turnId());
            }

            @Override
            public boolean cancelled(TurnMessage message) {
                return Optional.ofNullable(message.turnId()).flatMap(registry.get(TurnService.class)::findTurn)
                        .filter(turn -> turn.status() == TurnStatus.CANCELLED).isPresent();
            }
        };
    }

    private List<TaskCardComponent> cards(SessionId parentSessionId, String toolCallId, String inputJson,
                                          String resultText) {
        if (toolCallId == null || toolCallId.isBlank()) return List.of();
        List<ManagedSession> children;
        try {
            children = sessionManagement.getChildSessions(parentSessionId).stream()
                    .filter(s -> toolCallId.equals(s.metadata().get(Session.PARENT_TOOL_CALL_ID)))
                    .sorted(Comparator.comparing(ManagedSession::createdAt))
                    .toList();
        } catch (Exception e) {
            log.warn("Failed to list sub-sessions of {} for toolCall {}: {}",
                    parentSessionId, toolCallId, e.getMessage());
            return List.of();
        }
        List<TaskCardComponent> cards = new ArrayList<>();
        for (var child : children) {
            try {
                cards.add(card(child, inputJson, resultText));
            } catch (Exception e) {
                log.warn("Failed to build sub-agent card for session {}: {}", child.id(), e.getMessage());
            }
        }
        return cards;
    }

    private TaskCardComponent card(ManagedSession child, String inputJson, String resultText) {
        var childAgent = sessionManagement.findAgent(child.id()).map(ManagedAgent::of).orElse(null);
        String agentName = childAgent != null ? childAgent.definition().name() : "sub-agent";
        var childHistory = sessionManagement.getMessages(child.id());
        Optional<Turn> turn = lastTurn(child.id(), childHistory);
        boolean running = turn.filter(last -> !last.status().isFinal()).isPresent();
        var childComp = new MessageListComponent(child.id(), childAgent, childHistory, null,
                reader(child.id(), running ? turn.get().id() : null), objectMapper);
        var childList = TaskCardComponent.subAgentChildList(child.id().value());
        for (TaskCardComponent t : childComp.allHistoricTaskCards()) {
            childList.item(((UiList) t.render()).getItems().get(0));
        }
        if (!running) {
            childComp.lastAssistantThinkingCard().ifPresent(card ->
                    childList.item(((UiList) card.render()).getItems().get(0)));
        }
        String childInput = firstUserText(childHistory);
        if (childInput == null || childInput.isBlank()) childInput = inputJson;
        String lastText = running ? null : childComp.lastAssistantText();
        boolean answered = lastText != null && !lastText.isBlank();
        boolean failed = turn.map(last -> last.status() == TurnStatus.FAILED
                || last.status() == TurnStatus.CANCELLED).orElse(!answered);
        String answer = answered ? lastText : resultText;
        String nodeId = "task-sub-" + child.id().value();
        return TaskCardComponent.historicSubAgent(
                new TaskCardComponent.SubAgentCall(nodeId, agentName, child.id().value(), childInput),
                childList,
                running ? null : new TaskCardComponent.ToolOutcome(answer, 0L, failed, null, false));
    }

    private Optional<Turn> lastTurn(SessionId session, List<ManagedMessage> history) {
        TurnService turnService = registry.get(TurnService.class);
        return turnService.findUnfinishedTurn(session).or(() -> history.stream()
                .max(Comparator.comparingLong(ManagedMessage::sequence))
                .map(last -> last.message().turnId())
                .flatMap(turnService::findTurn));
    }

    private static String firstUserText(List<ManagedMessage> history) {
        return history.stream()
                .filter(m -> m.message().type() == TurnMessage.Type.USER)
                .min(Comparator.comparingLong(ManagedMessage::sequence))
                .map(m -> m.message().text())
                .orElse(null);
    }
}
