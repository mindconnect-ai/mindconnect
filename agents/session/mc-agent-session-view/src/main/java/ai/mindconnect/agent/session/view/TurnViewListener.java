package ai.mindconnect.agent.session.view;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * Hears a turn as the views a client shows of it: what {@link TurnEventViewMapper} makes of its events
 * and pieces, in the order they are told, and nothing for what a client is not shown. Of a wait and of
 * the turn's end it is told as any {@link TurnListener} is. One listener is for one turn.
 */
public abstract class TurnViewListener implements TurnListener {

    private volatile TurnEventViewMapper mapper;

    /** An override, for a listener that wants the turn's id or its place, calls this one first. */
    @Override
    public void onListening(TurnId turnId, Subscription place) {
        mapper = new TurnEventViewMapper(turnId);
    }

    @Override
    public void onEvent(TurnEvent event) {
        mapper.view(event).ifPresent(this::view);
    }

    @Override
    public void onDelta(TurnDelta delta) {
        view(mapper.view(delta));
    }

    /** Something to show of the turn, or of a turn that runs under it. */
    protected abstract void view(TurnEventView view);
}
