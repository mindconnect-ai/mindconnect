package ai.mindconnect.agent.api.service.stream;

import ai.mindconnect.agent.api.service.dto.InterruptionJson;

import java.util.List;

/**
 * The last frame of a turn stream that stopped at a question: the turn waits for the answers to
 * {@code interruptions}, the open questions of the session tree, of every kind.
 * {@code POST /api/sessions/{id}/interruptions/{interruptionId}/answer} answers one of them; the
 * session's stream carries the turn on.
 */
public record IncompleteFrame(String type, String turnId, List<InterruptionJson> interruptions) {

    public static IncompleteFrame of(String turnId, List<InterruptionJson> interruptions) {
        return new IncompleteFrame("incomplete", turnId, List.copyOf(interruptions));
    }
}
