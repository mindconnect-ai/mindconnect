package ai.mindconnect.agent.session.builder;

import java.util.List;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * Tells a {@link TurnListener} what the follow of its turn hears: every event, and after the event
 * of a stop at which the turn waits for an answer, that it waits — with the turn as the stop
 * carries it, never asked for afterwards. A wait is told once, whether its event or the follow
 * found it first.
 */
final class TurnListenerAdapter implements SessionEventListener {

    private final TurnId turnId;
    private final TurnListener listener;
    /** What the turn asked at the wait told last; a turn that goes on comes back asking something else. */
    private List<Interruption> asked = List.of();

    TurnListenerAdapter(TurnId turnId, TurnListener listener) {
        this.turnId = turnId;
        this.listener = listener;
    }

    @Override
    public void onEvent(SessionEvent event) {
        listener.event(event);
        event.stopOf(turnId).ifPresent(this::stopped);
    }

    /** The turn as a stop left it: told as waiting when it waits for an answer nobody was told of yet. */
    synchronized void stopped(Turn turn) {
        if (turn.waitsForAnswer() && !turn.interruptions().equals(asked)) {
            asked = turn.interruptions();
            listener.waiting(turn);
        }
    }
}
