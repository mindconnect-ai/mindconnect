package ai.mindconnect.agent.session.taskqueue.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStatus;

/**
 * Reads where a session tree stands from what the queue and the turn service say right now,
 * keeping nothing: whether anything in it still works, else whether something waits for an
 * answer. Busy outweighs a question, since the work that goes on may end, or ask, by itself.
 */
final class SessionStatusReader {

    private final TurnService turnService;
    private final TaskQueue queue;
    private final Function<SessionId, Optional<TurnId>> lastTurn;
    private final Function<SessionId, List<SessionId>> childSessions;

    /**
     * @param lastTurn      the turn of a session that began to run last, ended or not
     * @param childSessions the sessions opened under a session — a sub-agent's, a fork taken as a child
     */
    SessionStatusReader(TurnService turnService, TaskQueue queue, Function<SessionId, Optional<TurnId>> lastTurn,
                        Function<SessionId, List<SessionId>> childSessions) {
        this.turnService = turnService;
        this.queue = queue;
        this.lastTurn = lastTurn;
        this.childSessions = childSessions;
    }

    /**
     * The session is read before and again after the sessions beneath it, since work moves between
     * them while they are read one after the other: a turn hands a sub-agent its task before it
     * ends — read first, the session still works or the sub-agent's turn is there to see — and a
     * sub-agent's answer is handed to its caller before its report ends — read last, the caller's
     * new turn is there to see.
     */
    SessionStatus status(SessionId sessionId) {
        SessionStatus status = ownStatus(sessionId);
        for (SessionId child : childSessions.apply(sessionId)) {
            if (status == SessionStatus.BUSY) {
                return status;
            }
            status = weightier(status, status(child));
        }
        return status == SessionStatus.BUSY ? status : weightier(status, ownStatus(sessionId));
    }

    /** Busy outweighs a question, a question outweighs idle. */
    private static SessionStatus weightier(SessionStatus one, SessionStatus other) {
        return one == SessionStatus.BUSY || other == SessionStatus.IDLE ? one
                : other == SessionStatus.BUSY || one == SessionStatus.IDLE ? other : one;
    }

    /**
     * The session alone. Messages that wait behind a turn that waits for an answer wait for that
     * answer too; with no turn underway they are about to start one.
     */
    private SessionStatus ownStatus(SessionId sessionId) {
        Optional<Turn> running = turnService.unfinishedTurn(sessionId);
        if (running.isPresent()) {
            return running.get().waitsForAnswer() ? SessionStatus.NEEDS_ANSWER : SessionStatus.BUSY;
        }
        return !turnService.waitingMessages(sessionId).isEmpty() || reportUnderway(sessionId)
                ? SessionStatus.BUSY : SessionStatus.IDLE;
    }

    /**
     * Whether the end of the session's last turn — a sub-agent's in the background — is still on
     * its way into the caller's session. Its report is woken in the same step that ends the turn,
     * and hands the answer on before it ends itself, so there is no moment in between where the
     * session tree reads as done.
     */
    private boolean reportUnderway(SessionId sessionId) {
        return lastTurn.apply(sessionId)
                .flatMap(turnId -> queue.get(BackgroundTurnReporter.reportOf(turnId)))
                .map(report -> report.status() == TaskStatus.QUEUED || report.status() == TaskStatus.RUNNING)
                .orElse(false);
    }
}
