package ai.mindconnect.agent.session.domain;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.schema.TypeSchema;

/**
 * What a user asks in a session that is already known — a {@link TurnRequest} without the session,
 * for whoever holds a {@code SessionHandle}.
 *
 * @param metadata what is known of the input beyond its parts; it is kept on the user's message
 */
public record SessionTurnRequest(List<ContentPart> input, Map<String, Object> metadata) {

    public SessionTurnRequest {
        input = List.copyOf(input);
        metadata = Map.copyOf(metadata);
    }

    /** A text question, with nothing more known of it. */
    public static SessionTurnRequest text(String text) {
        return new SessionTurnRequest(List.of(new ContentPart.Text(text)), Map.of());
    }

    /** This request, whose answer has to be a value of {@code answerType}, as {@link TurnRequest#answerAs} says it. */
    public SessionTurnRequest answerAs(Class<?> answerType) {
        Map<String, Object> asking = new HashMap<>(metadata);
        asking.put(TurnHistory.ANSWER_SCHEMA, TypeSchema.of(answerType).schema().toMap());
        return new SessionTurnRequest(input, asking);
    }

    /** This request in {@code sessionId}. */
    public TurnRequest in(SessionId sessionId) {
        return new TurnRequest(sessionId, input, metadata);
    }
}
