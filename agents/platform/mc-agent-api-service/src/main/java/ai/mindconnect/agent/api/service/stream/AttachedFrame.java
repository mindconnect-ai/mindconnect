package ai.mindconnect.agent.api.service.stream;

import java.util.List;

import ai.mindconnect.agent.loop.domain.Interruption;

/**
 * The event of the first frame of every session stream: where the buffer starts and ends,
 * whether a turn is running right now and what waits for an answer. {@code firstBufferedSequence}
 * greater than the requested {@code lastSequence + 1} means the replay has a gap — the
 * client should refresh from the persisted history instead of trusting the
 * tail. {@code liveTurnId} is absent when the session is idle; {@code interruptions}
 * are the questions of the session tree still open, of every kind, so a client that attaches while a turn waits
 * learns for what without having been there when they were asked.
 */
public record AttachedFrame(String type, long firstBufferedSequence, long latestSequence,
                            String liveTurnId, List<Interruption> interruptions) implements StreamEvent {

    public static AttachedFrame of(long firstBufferedSequence, long latestSequence, String liveTurnId,
                                   List<Interruption> interruptions) {
        return new AttachedFrame("attached", firstBufferedSequence, latestSequence, liveTurnId,
                List.copyOf(interruptions));
    }
}
