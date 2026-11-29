package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.WaitingMessage;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * What waits in a session to be taken up: the steering messages its turns have not taken yet,
 * kept by the session store, and the follow-ups — turns in the session's line that stand
 * behind a turn that has not ended. A follow-up is withdrawn by cancelling its turn before it runs; it has written nothing
 * into the session then, so nothing of it remains.
 */
final class SessionInbox {

    private final SessionStore sessions;
    private final TaskQueue queue;
    private final TurnTaskMapper turns;
    private final SessionTurnOrder order;
    private final ScopeSupplier scope;

    SessionInbox(SessionStore sessions, TaskQueue queue, TurnTaskMapper turns, SessionTurnOrder order,
                 ScopeSupplier scope) {
        this.sessions = sessions;
        this.queue = queue;
        this.turns = turns;
        this.order = order;
        this.scope = scope;
    }

    /**
     * Keeps the message for the turn; refused for a turn that has ended. The store refuses it
     * too once the turn has closed its steering, which covers a turn that ends right now.
     */
    boolean steer(Turn turn, String text) {
        if (turn.status().isFinal()) {
            return false;
        }
        WaitingMessage message = new WaitingMessage(UUID.randomUUID().toString(), WaitingMessage.Kind.STEERING,
                turn.id(), text, Instant.now());
        return sessions.updateSteering(turn.sessionId(),
                        steering -> steering.accepts(turn.id()) ? steering.with(message) : steering)
                .waiting().stream().anyMatch(kept -> kept.id().equals(message.id()));
    }

    /** The steering messages, then the follow-ups, each oldest first. */
    List<WaitingMessage> waitingMessages(SessionId sessionId) {
        return Stream.concat(sessions.steering(sessionId).waiting().stream(),
                followUps(sessionId).stream()).toList();
    }

    /** A steering message is taken out of the store in one step; a follow-up is cancelled while it is still queued. */
    boolean withdraw(SessionId sessionId, String messageId) {
        AtomicBoolean steering = new AtomicBoolean();
        sessions.updateSteering(sessionId, kept -> {
            boolean waits = kept.waiting().stream().anyMatch(message -> message.id().equals(messageId));
            steering.set(waits);
            return waits ? kept.without(message -> message.id().equals(messageId)) : kept;
        });
        return steering.get()
                || followUps(sessionId).stream().anyMatch(message -> message.id().equals(messageId))
                && queue.cancel(messageId);
    }

    int withdrawAll(SessionId sessionId) {
        int withdrawn = 0;
        for (WaitingMessage message : waitingMessages(sessionId)) {
            if (withdraw(sessionId, message.id())) {
                withdrawn++;
            }
        }
        return withdrawn;
    }

    /** A turn cancelled while parked: no worker of it is left to close its steering. */
    void discardSteering(Turn turn) {
        sessions.updateSteering(turn.sessionId(), steering -> steering.closedFor(turn.id()));
    }

    /**
     * The unfinished turns at the end of the session's line that stand behind another, oldest
     * first. Whether a turn has started is not read from its status: a turn that waits in line is
     * woken now and then to look whether its way is free, and reads as running meanwhile.
     */
    private List<WaitingMessage> followUps(SessionId sessionId) {
        List<WaitingMessage> unfinished = new ArrayList<>();
        Optional<TurnId> next = order.last(scope.namespace().value(), sessionId);
        while (next.isPresent()) {
            Optional<Turn> turn = turns.turn(next.get());
            // A turn cancelled while it stood in line ended without being run: the turns before it may still run.
            if (turn.isEmpty() || turn.get().status().isFinal() && !turns.cancelledInLine(next.get())) {
                break;
            }
            if (!turn.get().status().isFinal()) {
                queue.get(next.get().value()).ifPresent(task -> unfinished.addFirst(new WaitingMessage(task.id(),
                        WaitingMessage.Kind.FOLLOW_UP, TurnId.of(task.id()), TurnTaskMapper.userMessage(task).text(),
                        task.submittedAt())));
            }
            next = turns.before(next.get());
        }
        // The first is the turn under way, or the one whose way is free: no follow-up any more.
        return unfinished.isEmpty() ? unfinished : unfinished.subList(1, unfinished.size());
    }
}
