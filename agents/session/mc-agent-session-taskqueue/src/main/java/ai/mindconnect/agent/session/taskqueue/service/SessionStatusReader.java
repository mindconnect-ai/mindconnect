package ai.mindconnect.agent.session.taskqueue.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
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
 * outweighs work: it shows the moment it is asked, also while calls or sub-agents beside it still
 * work, and once it is answered and something still works the tree is busy again. Whether the
 * tree still works is read apart from that, for whoever waits until it no longer does: a turn
 * stands still only once nothing of it works, and a tree that asks then lists everything it has
 * to ask.
 */
final class SessionStatusReader {

    private final TurnService turnService;
    private final TaskQueue queue;
    private final Function<SessionId, Optional<TurnId>> lastTurn;
    private final Function<SessionId, List<SessionId>> childSessions;

    /**
     * What is read of a tree: whether anything in it works, and the weightiest question it asks —
     * {@link SessionStatus#IDLE} for none.
     */
    private record Reading(boolean works, SessionStatus question) {

        Reading and(Reading other) {
            return new Reading(works || other.works,
                    weight(question) >= weight(other.question) ? question : other.question);
        }

        /** Nothing read later can change it: something works, and an approval is asked. */
        boolean settled() {
            return works && question == SessionStatus.NEEDS_APPROVAL;
        }

        SessionStatus status() {
            return question != SessionStatus.IDLE ? question : works ? SessionStatus.BUSY : SessionStatus.IDLE;
        }
    }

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

    /** Where the tree stands right now: a question it asks, else whether it works. */
    SessionStatus status(SessionId sessionId) {
        return read(sessionId).status();
    }

    /**
     * Where the tree stands once nothing in it works any more — idle, or asking all it has to ask;
     * empty while something still works.
     */
    Optional<SessionStatus> findStandstill(SessionId sessionId) {
        Reading reading = read(sessionId);
        return reading.works() ? Optional.empty() : Optional.of(reading.status());
    }

    /**
     * The session is read before and again after the sessions beneath it, since work moves between
     * them while they are read one after the other: a turn hands a sub-agent its task before it
     * ends — read first, the session still works or the sub-agent's turn is there to see — and a
     * sub-agent's answer is handed to its caller before its report ends — read last, the caller's
     * new turn is there to see.
     */
    private Reading read(SessionId sessionId) {
        Reading reading = ownReading(sessionId);
        for (SessionId child : childSessions.apply(sessionId)) {
            if (reading.settled()) {
                return reading;
            }
            reading = reading.and(read(child));
        }
        return reading.settled() ? reading : reading.and(ownReading(sessionId));
    }

    /** An approval outweighs another question, a question outweighs none. */
    private static int weight(SessionStatus question) {
        return switch (question) {
            case IDLE, BUSY -> 0;
            case NEEDS_INPUT -> 1;
            case NEEDS_APPROVAL -> 2;
        };
    }

    /**
     * The session alone. Its unfinished turn asks what it lists, a sub-agent's question included,
     * from the moment a call asks; it works until it stands still for an answer. Messages that wait
     * behind a turn that waits for an answer wait for that answer too; with no turn underway they
     * are about to start one.
     */
    private Reading ownReading(SessionId sessionId) {
        Optional<Turn> running = turnService.findUnfinishedTurn(sessionId);
        if (running.isPresent()) {
            List<Interruption> asked = running.get().interruptions();
            SessionStatus question = asked.isEmpty() ? SessionStatus.IDLE
                    : asked.stream().anyMatch(open -> open.toolApproval().isPresent())
                    ? SessionStatus.NEEDS_APPROVAL : SessionStatus.NEEDS_INPUT;
            return new Reading(!running.get().waitsForAnswer(), question);
        }
        return new Reading(!turnService.getWaitingMessages(sessionId).isEmpty() || reportUnderway(sessionId),
                SessionStatus.IDLE);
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
