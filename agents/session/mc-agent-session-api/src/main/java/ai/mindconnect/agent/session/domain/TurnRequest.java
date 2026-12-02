package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.SessionId;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.schema.TypeSchema;

/**
 * What a user asks in a session. Who answers is the session's business: a
 * turn runs as the agent its session has when the turn is accepted, so
 * whoever wants another agent to answer changes the session first.
 *
 * @param metadata what is known of the input beyond its parts; it is kept
 *                 on the user's message
 */
public record TurnRequest(
        SessionId sessionId,
        List<ContentPart> input,
        Map<String, Object> metadata
) {

    public TurnRequest {
        input = List.copyOf(input);
        metadata = Map.copyOf(metadata);
    }

    /** A text question, with nothing more known of it. */
    public static TurnRequest text(SessionId sessionId, String text) {
        return new TurnRequest(sessionId, List.of(new ContentPart.Text(text)), Map.of());
    }

    /**
     * A question whose answer has to be a value of {@code answerType}: the type's schema rides on the
     * user's message, and the turn gives its answer by calling the {@link TurnHistory#ANSWER_TOOL}.
     *
     * @throws IllegalArgumentException for a type no schema describes
     */
    public static TurnRequest answering(SessionId sessionId, List<ContentPart> input, Class<?> answerType) {
        return new TurnRequest(sessionId, input,
                Map.of(TurnHistory.ANSWER_SCHEMA, TypeSchema.of(answerType).schema().toMap()));
    }

    /**
     * The text of the input — its text parts joined in order, as {@code TurnMessage.text()} joins
     * them. Media parts contribute nothing.
     */
    public String text() {
        return TurnMessage.user(input).text();
    }
}
