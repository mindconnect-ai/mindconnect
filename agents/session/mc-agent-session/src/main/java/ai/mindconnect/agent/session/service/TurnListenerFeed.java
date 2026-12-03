package ai.mindconnect.agent.session.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.TurnListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells one listener what the hub hands it, in order: each event and piece, and after a stop
 * event that a turn it carries waits or has ended — read from the turns the stop carries, never
 * asked for afterwards.
 *
 * <p>A turn's end is told from that turn's own end event, which there is exactly one of. That a
 * turn waits is told for the turn that parked and for the submitted turn above it, and only when
 * it asks something else than at the wait told last: a turn parks again with every tool that
 * comes back while its question stays open, and a submitted turn rides on every stop beneath it.
 */
final class TurnListenerFeed {

    private static final Logger log = LoggerFactory.getLogger(TurnListenerFeed.class);

    private final TurnListener listener;
    private final Predicate<TurnId> stopsHeard;
    /** What each turn asked at the wait told last; let go when the turn ends. */
    private final Map<TurnId, List<Interruption>> asked = new ConcurrentHashMap<>();
    /** Set once the listener's place is closed: what the stream still held for it is not told. */
    private volatile boolean closed;

    /** @param stopsHeard the turns whose waits and ends the listener is told */
    TurnListenerFeed(TurnListener listener, Predicate<TurnId> stopsHeard) {
        this.listener = listener;
        this.stopsHeard = stopsHeard;
    }

    void event(TurnEvent event) {
        if (closed) {
            return;
        }
        tell(() -> listener.event(event));
        for (Turn stopped : event.stoppedTurns()) {
            if (closed || !stopsHeard.test(stopped.id())) {
                continue;
            }
            if (stopped.waitsForAnswer()) {
                if (!stopped.interruptions().equals(asked.put(stopped.id(), stopped.interruptions()))) {
                    tell(() -> listener.waiting(stopped));
                }
            } else if (event.endsTurn() && event.turnId().filter(stopped.id()::equals).isPresent()) {
                asked.remove(stopped.id());
                tell(() -> listener.ended(stopped));
            }
        }
    }

    /**
     * Tells a stop the turn stood at before the listener was put in place, read from the turn and
     * not from an event; the event of the same wait, should it still come, tells it no second time.
     */
    void stoodStill(Turn stop) {
        if (stop.waitsForAnswer()) {
            asked.put(stop.id(), stop.interruptions());
            tell(() -> listener.waiting(stop));
        } else {
            tell(() -> listener.ended(stop));
        }
    }

    /** Whether both are the same standstill of a turn: the same end, or a wait for the same answers. */
    static boolean sameStop(Turn one, Turn other) {
        return other != null && one.status() == other.status() && one.interruptions().equals(other.interruptions());
    }

    void delta(TurnDelta delta) {
        if (!closed) {
            tell(() -> listener.delta(delta));
        }
    }

    /** From here on the listener is told nothing, though the stream may still hand things over. */
    void close() {
        closed = true;
    }

    /** A listener that throws loses that call, and whoever tells it goes on. */
    static void tell(Runnable call) {
        try {
            call.run();
        } catch (RuntimeException e) {
            log.warn("A session listener failed: {}", e.toString());
        }
    }
}
