package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.SessionId;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.schema.TypeSchema;

/**
 * What a user asks in a session. Who answers is the session's business: a
 * turn runs as the agent its session has when the turn is accepted, so
 * whoever wants another agent to answer changes the session first. Made with {@link #of} or
 * {@link #text} and the {@code with…} copies; the constructor is for whoever already holds every part.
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

    /** A question of these parts in {@code sessionId}, with nothing more known of it. */
    public static TurnRequest of(SessionId sessionId, List<ContentPart> input) {
        return new TurnRequest(sessionId, input, Map.of());
    }

    /** A text question, with nothing more known of it: {@link #of} with one text part. */
    public static TurnRequest text(SessionId sessionId, String text) {
        return of(sessionId, List.of(new ContentPart.Text(text)));
    }

    /**
     * This request, whose answer has to be a value of {@code answerType} — a record or a simple class
     * of strings, numbers, booleans, enums and lists ({@link TypeSchema}). The type's schema rides on
     * the user's message; the turn is offered the {@link TurnHistory#ANSWER_TOOL} and gives its answer
     * by calling it, after tools and sub-agents worked as in any turn. Arguments that do not fit the
     * schema are handed back to the model as the call's error, and a turn that answers in plain text
     * is reminded once. The answer is stored as the turn's final message, as JSON text, so the session
     * goes on as after any other turn; {@link Turn#answer(Class)} reads it as the value.
     *
     * @throws IllegalArgumentException for a type no schema describes
     */
    public TurnRequest withAnswerType(Class<?> answerType) {
        return withMetadata(TurnHistory.ANSWER_SCHEMA, TypeSchema.of(answerType).schema().toMap());
    }

    /** This request with one more entry of what is known of the input; one of the same key is replaced. */
    public TurnRequest withMetadata(String key, Object value) {
        Map<String, Object> changed = new HashMap<>(metadata);
        changed.put(key, value);
        return new TurnRequest(sessionId, input, changed);
    }

    /**
     * The text of the input — its text parts joined in order, as {@code TurnMessage.text()} joins
     * them. Media parts contribute nothing.
     */
    public String text() {
        return TurnMessage.user(input).text();
    }
}
