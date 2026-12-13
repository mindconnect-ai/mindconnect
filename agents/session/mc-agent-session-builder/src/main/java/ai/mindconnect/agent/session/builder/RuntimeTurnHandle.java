package ai.mindconnect.agent.session.builder;

import java.time.Duration;
import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * The {@link TurnHandle} a {@link RuntimeSessionHandle} hands out: every method passes on to the
 * session handle's {@link TurnService}, naming the turn. It asks the session handle whether it is still
 * open, and before a change whether it may write; a listener put on the turn the session handle keeps.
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
                new IllegalStateException("The turn " + turnId.value() + " is no longer known"));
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
        return session.keep(turnService.listen(turnId, listener));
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
    public AnswerDelivery submitResume(List<InterruptionAnswer> answers) {
        session.requireWrite();
        return turnService.submitResume(turnId, answers);
    }

    @Override
    public Turn resume(List<InterruptionAnswer> answers) {
        session.requireWrite();
        return turnService.resume(turnId, answers);
    }
}
