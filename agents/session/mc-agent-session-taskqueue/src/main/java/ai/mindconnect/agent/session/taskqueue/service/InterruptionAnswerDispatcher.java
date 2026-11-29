package ai.mindconnect.agent.session.taskqueue.service;

import java.util.List;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.SessionEventTranslator;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * Hands the caller's answers to the parked tasks that asked: the answered calls run, are refused
 * or get the answer as their result, and the turn goes on in the background.
 */
final class InterruptionAnswerDispatcher {

    private final SessionStore sessions;
    private final TaskQueue queue;
    private final TurnTaskMapper turns;
    private final SessionEventHub events;

    InterruptionAnswerDispatcher(SessionStore sessions, TaskQueue queue, TurnTaskMapper turns, SessionEventHub events) {
        this.sessions = sessions;
        this.queue = queue;
        this.turns = turns;
        this.events = events;
    }

    /** @throws IllegalArgumentException for an answer to an interruption the turn does not have */
    void dispatch(Turn turn, List<InterruptionAnswer> answers) {
        TurnId turnId = turn.id();
        // All of them looked up first: an answers that fits nothing must not
        // leave the ones before it half delivered.
        List<Interruption> answered = answers.stream()
                .map(given -> turn.interruptions().stream()
                        .filter(open -> open.id().equals(given.interruptionId())).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Turn " + turnId + " has no open interruption " + given.interruptionId())))
                .toList();
        for (int i = 0; i < answers.size(); i++) {
            // To the task of the turn that asked — a sub-agent's when the
            // call is one of its; the turns above it are woken as it ends.
            queue.notify(answered.get(i).turnId(), TurnWorker.interruptionAnswer(answers.get(i)));
        }
        // Told here: what was answered runs now, and no worker of the turn is awake to say so.
        if (!answered.isEmpty()) {
            sessions.find(turn.sessionId()).ifPresent(session ->
                    queue.get(turn.id().value()).ifPresent(task -> events.publish(session,
                            turns.withTurnsAbove(task), SessionEventTranslator.resumed(session, turn))));
        }
    }
}
