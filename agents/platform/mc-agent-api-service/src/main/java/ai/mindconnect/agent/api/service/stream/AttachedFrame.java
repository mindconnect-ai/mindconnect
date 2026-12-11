package ai.mindconnect.agent.api.service.stream;

import java.util.List;

import ai.mindconnect.agent.api.service.dto.InterruptionJson;

/**
 * The first frame of every session stream: where the buffer starts and ends,
 * whether a turn is running right now and what waits for an answer. {@code firstBufferedSeq}
 * greater than the requested {@code afterSeq + 1} means the replay has a gap — the
 * client should refresh from the persisted history instead of trusting the
 * tail. {@code liveTurnId} is null when the session is idle; {@code interruptions}
 * are the questions of the session tree still open, of every kind, so a client that attaches while a turn waits
 * learns for what without having been there when they were asked.
 */
public record AttachedFrame(String type, long firstBufferedSeq, long latestSeq,
                            String liveTurnId, Integer liveRun, List<InterruptionJson> interruptions) {
}
