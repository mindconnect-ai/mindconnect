package ai.mindconnect.agent.session.domain;

import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * The steering messages a session keeps until its turns take them up, as the session store holds
 * them. Kept with the session and not with a worker, because the turn may go on in another
 * process or after a restart.
 *
 * @param waiting    the messages not taken up yet, oldest first
 * @param closedTurn the turn that has ended and takes no message any more; {@code null} before
 *                   the first turn ends. Closing it in the same step that finds nothing waiting
 *                   is what keeps a message from arriving after the turn's last look and being
 *                   accepted for nobody
 */
public record SessionSteering(SessionId sessionId, List<WaitingMessage> waiting, TurnId closedTurn) {

    public SessionSteering {
        waiting = List.copyOf(waiting);
    }

    /** A session with nothing waiting. */
    public static SessionSteering none(SessionId sessionId) {
        return new SessionSteering(sessionId, List.of(), null);
    }

    /** Whether a message for this turn is still taken. */
    public boolean accepts(TurnId turnId) {
        return !turnId.equals(closedTurn);
    }

    /** The messages waiting for this turn, oldest first. */
    public List<WaitingMessage> waitingFor(TurnId turnId) {
        return waiting.stream().filter(message -> message.turnId().equals(turnId)).toList();
    }

    /** With one more message at the end. */
    public SessionSteering with(WaitingMessage message) {
        return new SessionSteering(sessionId, Stream.concat(waiting.stream(), Stream.of(message)).toList(),
                closedTurn);
    }

    /** Without the messages {@code which} selects. */
    public SessionSteering without(Predicate<WaitingMessage> which) {
        return new SessionSteering(sessionId, waiting.stream().filter(which.negate()).toList(), closedTurn);
    }

    /**
     * The turn takes no message any more. What still waits for it stays until whoever closed it has
     * handed it on: it was accepted, and is not dropped.
     */
    public SessionSteering closedFor(TurnId turnId) {
        return new SessionSteering(sessionId, waiting, turnId);
    }
}
