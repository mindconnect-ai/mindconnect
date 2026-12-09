package ai.mindconnect.agent.session.domain;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.schema.TypeSchema;

/**
 * What a user asks in a session that is already known — a {@link TurnRequest} without the session,
 * for whoever holds a {@code SessionHandle}. Made with {@link #of} or {@link #text} and the
 * {@code with…} copies; the constructor is for whoever already holds both parts.
 *
 * @param metadata what is known of the input beyond its parts; it is kept on the user's message
 */
public record SessionTurnRequest(List<ContentPart> input, Map<String, Object> metadata) {

    public SessionTurnRequest {
        input = List.copyOf(input);
        metadata = Map.copyOf(metadata);
    }

    /** A question of these parts — text, images, documents — with nothing more known of it. */
    public static SessionTurnRequest of(List<ContentPart> input) {
        return new SessionTurnRequest(input, Map.of());
    }

    /** A text question, with nothing more known of it: {@link #of} with one text part. */
    public static SessionTurnRequest text(String text) {
        return of(List.of(new ContentPart.Text(text)));
    }

    /** This request, whose answer has to be a value of {@code answerType}, as {@link TurnRequest#withAnswerType} says it. */
    public SessionTurnRequest withAnswerType(Class<?> answerType) {
        return withMetadata(TurnHistory.ANSWER_SCHEMA, TypeSchema.of(answerType).schema().toMap());
    }

    /** This request with one more entry of what is known of the input; one of the same key is replaced. */
    public SessionTurnRequest withMetadata(String key, Object value) {
        Map<String, Object> changed = new HashMap<>(metadata);
        changed.put(key, value);
        return new SessionTurnRequest(input, changed);
    }

    /**
     * This request with these files beside its text, each read as {@link ContentPart#file} says:
     * an image, audio or a document by its extension.
     *
     * @throws IllegalArgumentException for a file of an extension no model reads
     * @throws java.io.UncheckedIOException when a file cannot be read
     */
    public SessionTurnRequest withFiles(Path... files) {
        List<ContentPart> parts = new ArrayList<>(input);
        for (Path file : files) {
            parts.add(ContentPart.file(file));
        }
        return new SessionTurnRequest(parts, metadata);
    }

    /** This request in {@code sessionId}. */
    public TurnRequest in(SessionId sessionId) {
        return new TurnRequest(sessionId, input, metadata);
    }
}
