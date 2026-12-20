package ai.mindconnect.agent.management.port.in;

import java.time.Duration;
import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.common.NotFoundException;

/**
 * The {@link TurnHandle} a {@link DefaultManagedSessionHandle} hands out: each method is one call on the
 * runtime's turn service, naming the turn; a listener put here the session handle keeps until it is
 * closed or the turn has ended.
 */
final class DefaultTurnHandle implements TurnHandle {

    private final DefaultManagedSessionHandle session;
    /** The session the turn runs in: the handle's own, or one beneath it for a sub-agent's turn. */
    private final SessionId sessionId;
    private final TurnId turnId;

    DefaultTurnHandle(DefaultManagedSessionHandle session, SessionId sessionId, TurnId turnId) {
        this.session = session;
        this.sessionId = sessionId;
        this.turnId = turnId;
    }

    @Override
    public TurnId turnId() {
        return turnId;
    }

    @Override
    public Turn getTurn() {
        return session.turnService().findTurn(turnId).orElseThrow(() ->
                NotFoundException.of("Turn", turnId.value()));
    }

    @Override
    public List<TurnMessage> getMessages() {
        return session.turnService().getMessages(sessionId, turnId);
    }

    @Override
    public Turn awaitStandstill() {
        return session.turnService().awaitStandstill(turnId);
    }

    @Override
    public Turn awaitStandstill(Duration timeout) {
        return session.turnService().awaitStandstill(turnId, timeout);
    }

    @Override
    public Subscription listen(TurnListener listener) {
        TurnService turnService = session.turnService();
        return session.keep(place -> turnService.listen(turnId, new KeptTurnListener(listener, place, turnId)));
    }

    @Override
    public void cancel() {
        session.turnService().cancel(turnId);
    }

    @Override
    public Steering steer(List<ContentPart> content) {
        return session.turnService().steer(turnId, content);
    }

    @Override
    public Steering steer(String text) {
        return steer(List.of(ContentPart.text(text)));
    }

    /** The caller's listener, told the place the session handle keeps, which is let go when the turn has ended. */
    private record KeptTurnListener(TurnListener listener, DefaultManagedSessionHandle.KeptSubscription place,
                                    TurnId turnId) implements TurnListener {

        @Override
        public void onListening(TurnId turnId, Subscription ignored) {
            listener.onListening(turnId, place);
        }

        @Override
        public void onEvent(TurnEvent event) {
            listener.onEvent(event);
        }

        @Override
        public void onDelta(TurnDelta delta) {
            listener.onDelta(delta);
        }

        @Override
        public void onWaiting(Turn turn) {
            listener.onWaiting(turn);
        }

        @Override
        public void onEnded(Turn turn) {
            try {
                listener.onEnded(turn);
            } finally {
                if (turn.id().equals(turnId)) {
                    place.release();
                }
            }
        }
    }
}
