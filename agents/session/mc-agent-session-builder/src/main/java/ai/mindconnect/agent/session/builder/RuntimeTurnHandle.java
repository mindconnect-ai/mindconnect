package ai.mindconnect.agent.session.builder;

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
 * The {@link TurnHandle} a {@link RuntimeSessionHandle} hands out: every method passes on to the
 * session handle's {@link TurnService}, naming the turn. It asks the session handle whether it is still
 * open, and before a change whether it may write; a listener put on the turn the session handle keeps
 * until it is closed or the turn has ended.
 */
final class RuntimeTurnHandle implements TurnHandle {

    private final RuntimeSessionHandle session;
    private final TurnService turnService;
    /** The session the turn runs in: the handle's own, or one beneath it for a sub-agent's turn. */
    private final SessionId sessionId;
    private final TurnId turnId;

    RuntimeTurnHandle(RuntimeSessionHandle session, TurnService turnService, SessionId sessionId, TurnId turnId) {
        this.session = session;
        this.turnService = turnService;
        this.sessionId = sessionId;
        this.turnId = turnId;
    }

    @Override
    public TurnId turnId() {
        return turnId;
    }

    @Override
    public Turn getTurn() {
        session.requireOpen();
        return turnService.findTurn(turnId).orElseThrow(() ->
                NotFoundException.of("Turn", turnId.value()));
    }

    @Override
    public List<TurnMessage> getMessages() {
        session.requireOpen();
        return turnService.getMessages(sessionId, turnId);
    }

    @Override
    public Turn awaitStandstill() {
        session.requireOpen();
        return turnService.awaitStandstill(turnId);
    }

    @Override
    public Turn awaitStandstill(Duration timeout) {
        session.requireOpen();
        return turnService.awaitStandstill(turnId, timeout);
    }

    @Override
    public Subscription listen(TurnListener listener) {
        session.requireOpen();
        return session.keep(place -> turnService.listen(turnId, new KeptTurnListener(listener, place, turnId)));
    }

    @Override
    public void cancel() {
        session.requireWrite();
        turnService.cancel(turnId);
    }

    @Override
    public Steering steer(List<ContentPart> content) {
        session.requireWrite();
        return turnService.steer(turnId, content);
    }

    @Override
    public Steering steer(String text) {
        return steer(List.of(ContentPart.text(text)));
    }

    /**
     * The caller's listener, told the place the session handle keeps, which it lets go of when the
     * turn has ended: the service lets go of the listener then.
     */
    private record KeptTurnListener(TurnListener listener, KeptSubscription place, TurnId turnId)
            implements TurnListener {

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
