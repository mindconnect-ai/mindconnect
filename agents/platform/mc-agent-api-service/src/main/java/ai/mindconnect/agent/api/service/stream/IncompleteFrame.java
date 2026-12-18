package ai.mindconnect.agent.api.service.stream;

import ai.mindconnect.agent.loop.domain.Interruption;

import java.util.List;

/**
 * The event of the last frame of a turn stream that stopped at a question: the turn its frame names waits for the
 * answers to {@code interruptions}, the open questions of the session tree, of every kind.
 * {@code POST /api/sessions/{id}/interruptions/{interruptionId}/answer} answers one of them; the
 * session's stream carries the turn on.
 */
public record IncompleteFrame(String type, List<Interruption> interruptions) implements StreamEvent {

    public static IncompleteFrame of(List<Interruption> interruptions) {
        return new IncompleteFrame("incomplete", List.copyOf(interruptions));
    }
}
