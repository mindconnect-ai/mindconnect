package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.component.InterruptionCardComponent;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.ui.shared.SessionTextFormat;
import ai.mindconnect.ui.model.UiList;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Chat UI: the cards of the questions a call in the chat's session tree asks — an approval with what the
 * tool runs with, any other question with what it asks.
 */
final class InterruptionCardFactory {

    private final ObjectMapper objectMapper;
    private final SessionManagement sessionManagement;

    InterruptionCardFactory(ObjectMapper objectMapper, SessionManagement sessionManagement) {
        this.objectMapper = objectMapper;
        this.sessionManagement = sessionManagement;
    }

    List<UiList.Item> cards(SessionId chat, List<Interruption> open) {
        return open.stream().map(question -> card(chat, question)).toList();
    }

    UiList.Item card(SessionId chat, Interruption question) {
        Map<String, Object> shown = question.toolApproval().isPresent() ? question.runsWith() : question.details();
        String json;
        try {
            json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(shown);
        } catch (Exception e) {
            json = String.valueOf(shown);
        }
        return InterruptionCardComponent.card(chat, question, json,
                SessionTextFormat.DT_FMT.format(Optional.ofNullable(question.requestedAt()).orElseGet(Instant::now)),
                askingSessionName(chat, question.sessionId()));
    }

    private String askingSessionName(SessionId chat, SessionId askingSessionId) {
        if (askingSessionId == null || askingSessionId.equals(chat)) {
            return null;
        }
        return sessionManagement.findSession(askingSessionId)
                .flatMap(ManagedSession::subAgentSessionName)
                .orElse(askingSessionId.value());
    }
}
