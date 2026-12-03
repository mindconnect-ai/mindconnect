package ai.mindconnect.agent.session.taskqueue.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStatus;

/**
 * Reads where a session tree stands from what the queue and the turn service say right now,
 * keeping nothing — the one place that knows the rule: something in the tree waits for an
 * approval, else for another answer, else something in it works, else it is idle. A question
 * outweighs work that goes on elsewhere in the tree: whoever looks at the session is asked first.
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
            if (status == SessionStatus.NEEDS_APPROVAL) {
                return status;
            }
            status = weightier(status, status(child));
        }
        return status == SessionStatus.NEEDS_APPROVAL ? status : weightier(status, ownStatus(sessionId));
    }

    /** An approval outweighs another question, a question outweighs work, work outweighs idle. */
    private static SessionStatus weightier(SessionStatus one, SessionStatus other) {
        return weight(one) >= weight(other) ? one : other;
    }

    private static int weight(SessionStatus status) {
        return switch (status) {
            case IDLE -> 0;
            case BUSY -> 1;
            case NEEDS_INPUT -> 2;
            case NEEDS_APPROVAL -> 3;
        };
    }

    /**
     * The session alone. Its turn that waits for an answer lists what it asks, a sub-agent's
     * question it waits for included. Messages that wait behind a turn that waits for an answer
     * wait for that answer too; with no turn underway they are about to start one.
     */
    private SessionStatus ownStatus(SessionId sessionId) {
        Optional<Turn> running = turnService.unfinishedTurn(sessionId);
        if (running.isPresent()) {
            if (!running.get().waitsForAnswer()) {
                return SessionStatus.BUSY;
            }
            return running.get().interruptions().stream().anyMatch(asked -> asked.toolApproval().isPresent())
                    ? SessionStatus.NEEDS_APPROVAL : SessionStatus.NEEDS_INPUT;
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
