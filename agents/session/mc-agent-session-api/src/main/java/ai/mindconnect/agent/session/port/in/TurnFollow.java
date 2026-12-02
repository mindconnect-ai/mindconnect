package ai.mindconnect.agent.session.port.in;

import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.session.domain.Turn;

/**
 * One turn followed ({@link TurnService#follow}): how it stood when the follow was in place, what
 * its session tree says from where the turn last stood still on, and when it stands still and when
 * it ends — read from the stops it tells, never from the turn service afterwards.
 *
 * <p>The listener hears the turn's session and every session beneath it — the sub-agents' too; one
 * that wants the turn's own session alone passes by what {@code event.ofSubAgent()} marks. It is
 * held until the turn has ended or the follow is closed, so a holder that is done earlier closes it.
 * Every event up to a stop has been handed to the listener before the future the stop completes.
 *
 * <p>A turn that stops in another process tells no stop here: the follow then finds the stop by
 * looking at the turn every few seconds, and the listener may not have heard everything before it.
 */
public interface TurnFollow extends AutoCloseable {

    /** The turn as it stood when the follow was in place. */
    Turn turn();

    /**
     * Completes at the turn's next standstill — at once for a turn that stands still already: it has
     * ended, or it waits for an answer to what it or a sub-agent it waits for asked
     * ({@link Turn#waitsForAnswer()}). A sub-agent in the background that asks is no standstill of
     * this turn, which runs on.
     */
    CompletableFuture<Turn> standstill();

    /** Completes once the turn has ended, through every wait for an answer that someone gives meanwhile. */
    CompletableFuture<Turn> end();

    /** Lets go of the listener and fails the futures that have not completed; the turn runs on. */
    @Override
    void close();
}
