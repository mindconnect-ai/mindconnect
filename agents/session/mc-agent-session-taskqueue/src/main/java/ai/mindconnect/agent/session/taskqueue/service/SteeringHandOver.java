package ai.mindconnect.agent.session.taskqueue.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * Keeps the promise of steering: a message a turn accepted is never lost. The steering messages
 * that still wait for a turn when it ends — however it ends — become one new turn of its session,
 * their content in the order they waited, behind the follow-ups already in line.
 *
 * <p>In two steps around the telling of the turn's end. Before it, the turn is closed in the store
 * step that reads what waits, so a message arriving at that instant is either taken along or
 * refused, never accepted for nobody. After it, the new turn is submitted, so its first events
 * follow the end of the turn it comes from; the messages stay with the session until the new turn
 * stands in line, and the session never reads as idle in between.
 */
final class SteeringHandOver {

    private final SessionStore sessionStore;
    private final TurnService turnService;

    SteeringHandOver(SessionStore sessionStore, TurnService turnService) {
        this.sessionStore = sessionStore;
        this.turnService = turnService;
    }

    /** Closes the ended turn for further messages; what still waits for it, oldest first. */
    List<WaitingMessage> close(Turn ended) {
        if (sessionStore.find(ended.sessionId()).isEmpty()) {
            return List.of();       // deleted, and its turns cancelled with it: nothing waits anywhere
        }
        SessionSteering kept = sessionStore.findSteering(ended.sessionId());
        if (!kept.accepts(ended.id()) && kept.waitingFor(ended.id()).isEmpty()) {
            return List.of();       // a turn that completed closed itself once nothing waited
        }
        AtomicReference<List<WaitingMessage>> left = new AtomicReference<>(List.of());
        sessionStore.updateSteering(ended.sessionId(), steering -> {
            // Set, not added to: a store may apply the change again when it loses a race.
            left.set(steering.waitingFor(ended.id()));
            return steering.closedFor(ended.id());
        });
        return left.get();
    }

    /** Says what {@link #close} found waiting as one new turn of the ended turn's session. */
    void handOn(Turn ended, List<WaitingMessage> left) {
        if (left.isEmpty()) {
            return;
        }
        List<ContentPart> content = left.stream().flatMap(message -> message.content().stream()).toList();
        try {
            turnService.submit(new TurnRequest(ended.sessionId(), content, Map.of()), TurnListener.NOBODY);
        } finally {
            // Also when a guard refuses the turn: what it refuses is not said, and must not wait for good.
            sessionStore.updateSteering(ended.sessionId(), steering -> steering.without(left::contains));
        }
    }
}
