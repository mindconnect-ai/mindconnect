package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.SessionId;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnOutcome;

/**
 * A turn as it stands — data, not a handle: whoever wants to follow it asks
 * the runtime again by {@link #id} or subscribes to its events.
 *
 * @param parentId      the turn that called this one as a sub-agent; empty
 *                      for a turn a caller submitted
 * @param agent         the agent as the turn runs it, resolved when the turn
 *                      was accepted and kept: a definition changed meanwhile
 *                      does not change a turn underway. Its model settings
 *                      are the ones the turn uses — request, session and
 *                      agent laid over each other
 * @param interruptions  what the turn has to ask before it can go on — its
 *                      own and those of the sub-agent turns under it. Not
 *                      empty exactly when the status is
 *                      {@link TurnStatus#INTERRUPTED}
 * @param outcome       how the turn ended; empty until it has come to an outcome, and for a
 *                      turn that failed. The turn a stop event carries ({@link SessionEvent#stopOf})
 *                      while it waits for an answer has one too: what it asks, with what it used so far
 * @param failure       why the turn failed; empty unless its status is {@link TurnStatus#FAILED}
 */
public record Turn(
        TurnId id,
        Optional<TurnId> parentId,
        SessionId sessionId,
        AgentDefinition agent,
        TurnStatus status,
        List<Interruption> interruptions,
        Optional<TurnOutcome> outcome,
        Optional<TurnFailure> failure
) {

    public Turn {
        interruptions = List.copyOf(interruptions);
    }

    /**
     * Whether the turn stands still until someone answers what it asked; its interruption list says
     * what.
     */
    public boolean waitsForAnswer() {
        return status == TurnStatus.INTERRUPTED;
    }

    /**
     * The turn's answer; empty for a turn that has none — one that runs, waits, failed or ended
     * without completing — as {@code SessionStreamEvent.Done#text()} is for its end.
     */
    public String text() {
        return outcome.map(TurnOutcome::text).orElse("");
    }

    /** Whether the turn is over or waits for an answer: nothing happens until someone acts. */
    public boolean standsStill() {
        return status.isFinal() || waitsForAnswer();
    }
}
