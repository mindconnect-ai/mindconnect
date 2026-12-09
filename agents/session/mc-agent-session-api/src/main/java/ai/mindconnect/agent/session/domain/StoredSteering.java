package ai.mindconnect.agent.session.domain;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;

/**
 * {@link SessionSteering} in the form a store writes as JSON: each message's content as the JSON
 * of its parts, which names each part's kind, so an image reads back as an image.
 */
public record StoredSteering(SessionId sessionId, List<Waiting> waiting, TurnId closedTurn) {

    private static final TurnMessageConverter CONTENT = new TurnMessageConverter();

    public StoredSteering {
        waiting = List.copyOf(waiting);
    }

    /**
     * One {@link WaitingMessage} as it is stored.
     *
     * @param text a message stored before steering took content parts, which was text only;
     *             {@code null} for every message stored since
     */
    public record Waiting(String id, WaitingMessage.Kind kind, TurnId turnId, List<Map<String, Object>> content,
                          String text, Instant createdAt) { }

    public static StoredSteering of(SessionSteering steering) {
        return new StoredSteering(steering.sessionId(), steering.waiting().stream()
                .map(message -> new Waiting(message.id(), message.kind(), message.turnId(),
                        CONTENT.contentToJson(message.content()), null, message.createdAt()))
                .toList(), steering.closedTurn());
    }

    public SessionSteering steering() {
        return new SessionSteering(sessionId, waiting.stream()
                .map(stored -> new WaitingMessage(stored.id(), stored.kind(), stored.turnId(),
                        stored.content() != null ? CONTENT.contentFromJson(stored.content())
                                : List.of(new ContentPart.Text(stored.text())),
                        stored.createdAt()))
                .toList(), closedTurn);
    }
}
