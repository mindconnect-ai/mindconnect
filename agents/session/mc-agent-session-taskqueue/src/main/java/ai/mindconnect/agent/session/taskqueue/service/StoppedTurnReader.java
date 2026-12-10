package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Optional;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnProgress;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * Reads a turn that stands still as whoever hears of the stop or waited for it is given it. A
 * turn that waits for an answer keeps no outcome, so what it asks and what it used so far —
 * counted from what it wrote — are put on it here; a turn that has ended is as its task left it.
 */
final class StoppedTurnReader {

    private final SessionStore sessionStore;

    StoppedTurnReader(SessionStore sessionStore) {
        this.sessionStore = sessionStore;
    }

    Turn asStopped(Turn turn) {
        if (!turn.waitsForAnswer()) {
            return turn;
        }
        TurnProgress soFar = TurnProgress.of(sessionStore.findMessages(turn.sessionId(), turn.id()));
        TurnOutcome waiting = TurnOutcome.waiting(
                turn.interruptions().stream().map(Interruption::id).collect(Collectors.toUnmodifiableSet()),
                turn.interruptions(), soFar.usage(), soFar.modelRounds());
        return new Turn(turn.id(), turn.parentId(), turn.sessionId(), turn.agent(), turn.status(),
                turn.interruptions(), Optional.of(waiting), turn.failure());
    }
}
