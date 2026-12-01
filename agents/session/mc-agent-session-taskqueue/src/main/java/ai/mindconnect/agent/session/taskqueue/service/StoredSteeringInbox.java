package ai.mindconnect.agent.session.taskqueue.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.SteeringInbox;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * The steering messages of one turn, taken from the session store: the store keeps them, so a
 * message said to a turn that goes on in another worker, or after a restart, is still there.
 * Each take removes what it hands over in the same step, so a message reaches exactly one round.
 */
final class StoredSteeringInbox implements SteeringInbox {

    private final SessionStore sessionStore;
    private final Turn turn;

    StoredSteeringInbox(SessionStore sessionStore, Turn turn) {
        this.sessionStore = sessionStore;
        this.turn = turn;
    }

    /** Every message waiting for the turn, oldest first, as user messages that keep the id they waited under. */
    @Override
    public List<TurnMessage> drain() {
        AtomicReference<List<WaitingMessage>> taken = new AtomicReference<>(List.of());
        sessionStore.updateSteering(turn.sessionId(), steering -> {
            List<WaitingMessage> waiting = steering.waitingFor(turn.id());
            // Set, not added to: a store may apply the change again when it loses a race.
            taken.set(waiting);
            return waiting.isEmpty() ? steering : steering.without(waiting::contains);
        });
        return taken.get().stream()
                .map(message -> new TurnMessage(message.id(), null, TurnMessage.Type.USER,
                        List.of(new ContentPart.Text(message.text())), List.of(),
                        Map.of(SessionStreamEvent.Steered.STEERING, true)))
                .toList();
    }

    /**
     * The turn takes no message any more — unless one waits, which arrived after the loop's last
     * look: then nothing is closed and the turn has to go on with it.
     *
     * @return whether the turn is closed
     */
    boolean closeUnlessWaiting() {
        AtomicBoolean closed = new AtomicBoolean();
        sessionStore.updateSteering(turn.sessionId(), steering -> {
            boolean nothingWaits = steering.waitingFor(turn.id()).isEmpty();
            closed.set(nothingWaits);
            return nothingWaits ? steering.closedFor(turn.id()) : steering;
        });
        return closed.get();
    }

    /** The turn broke off: it takes no message any more, and what waited for it is dropped. */
    void discard() {
        sessionStore.updateSteering(turn.sessionId(), steering -> steering.closedFor(turn.id()));
    }
}
