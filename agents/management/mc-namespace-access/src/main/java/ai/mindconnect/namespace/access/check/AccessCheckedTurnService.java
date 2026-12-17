package ai.mindconnect.namespace.access.check;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.common.NotFoundException;

/**
 * The turns as whoever the current work runs for may reach them, asked of the session they run in: starting,
 * answering, steering, cancelling and withdrawing change the session and need {@link AccessAction#WRITE};
 * finding, listening, reading and waiting need {@link AccessAction#READ}. A session the current work may not
 * read does not exist to it, and nor does a turn of it: such a turn is answered as an unknown one. One it may
 * read but not change refuses with {@link AccessDeniedException}. The workers run a turn in the scope it was
 * submitted in, so what they ask passes as the submission did. The access plugin decorates the registry's turn
 * service with it ({@link AccessCheck}).
 */
final class AccessCheckedTurnService implements TurnService {

    private final TurnService turnService;
    private final SessionGuard sessionGuard;

    AccessCheckedTurnService(TurnService turnService, SessionGuard sessionGuard) {
        this.turnService = turnService;
        this.sessionGuard = sessionGuard;
    }

    @Override
    public TurnId submit(TurnRequest request, TurnListener listener) {
        sessionGuard.require(request.sessionId(), AccessAction.WRITE);
        return turnService.submit(request, listener);
    }

    @Override
    public Subscription listen(TurnId turnId, TurnListener listener) {
        requireTurn(turnId, AccessAction.READ);
        return turnService.listen(turnId, listener);
    }

    @Override
    public Steering steer(TurnId turnId, List<ContentPart> content) {
        requireTurn(turnId, AccessAction.WRITE);
        return turnService.steer(turnId, content);
    }

    @Override
    public List<WaitingMessage> getWaitingMessages(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return turnService.getWaitingMessages(sessionId);
    }

    @Override
    public boolean withdrawMessage(SessionId sessionId, String messageId) {
        sessionGuard.require(sessionId, AccessAction.WRITE);
        return turnService.withdrawMessage(sessionId, messageId);
    }

    @Override
    public int withdrawAllMessages(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.WRITE);
        return turnService.withdrawAllMessages(sessionId);
    }

    @Override
    public Optional<Turn> findTurn(TurnId turnId) {
        return turnService.findTurn(turnId).filter(turn -> !sessionGuard.hides(turn.sessionId()));
    }

    @Override
    public Optional<Turn> findUnfinishedTurn(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return turnService.findUnfinishedTurn(sessionId);
    }

    @Override
    public List<TurnMessage> getMessages(SessionId sessionId, TurnId turnId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return turnService.getMessages(sessionId, turnId);
    }

    @Override
    public AnswerDelivery submitResume(TurnId turnId, List<InterruptionAnswer> answers) {
        requireTurn(turnId, AccessAction.WRITE);
        return turnService.submitResume(turnId, answers);
    }

    @Override
    public List<Interruption> getOpenInterruptions(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return turnService.getOpenInterruptions(sessionId);
    }

    @Override
    public AnswerDelivery submitResume(SessionId sessionId, List<InterruptionAnswer> answers) {
        sessionGuard.require(sessionId, AccessAction.WRITE);
        return turnService.submitResume(sessionId, answers);
    }

    @Override
    public Turn awaitStandstill(TurnId turnId) {
        requireTurn(turnId, AccessAction.READ);
        return turnService.awaitStandstill(turnId);
    }

    @Override
    public Turn awaitStandstill(TurnId turnId, Duration timeout) {
        requireTurn(turnId, AccessAction.READ);
        return turnService.awaitStandstill(turnId, timeout);
    }

    @Override
    public SessionStatus getSessionStatus(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return turnService.getSessionStatus(sessionId);
    }

    @Override
    public SessionStatus awaitIdle(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return turnService.awaitIdle(sessionId);
    }

    @Override
    public SessionStatus awaitIdle(SessionId sessionId, Duration timeout) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return turnService.awaitIdle(sessionId, timeout);
    }

    /** Nothing happens for a turn of a session the current work may not read, as for an unknown turn. */
    @Override
    public void cancel(TurnId turnId) {
        Optional<Turn> found = turnService.findTurn(turnId);
        if (found.isPresent() && sessionGuard.hides(found.get().sessionId())) {
            return;
        }
        found.ifPresent(turn -> sessionGuard.require(turn.sessionId(), AccessAction.WRITE));
        turnService.cancel(turnId);
    }

    /** Needs {@link AccessAction#WRITE} on the session, whether or not a turn is underway. */
    @Override
    public Optional<TurnId> cancel(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.WRITE);
        return turnService.cancel(sessionId);
    }

    /** Needs {@link AccessAction#WRITE} on the session, whether or not a turn is underway. */
    @Override
    public Optional<TurnId> steer(SessionId sessionId, String text) {
        sessionGuard.require(sessionId, AccessAction.WRITE);
        return turnService.steer(sessionId, text);
    }

    /**
     * Lets the call on the turn pass where the current work may do {@code action} with its session, or where
     * there is no such turn.
     *
     * @throws ai.mindconnect.common.NotFoundException for a turn of a session it may not read, as for an unknown turn
     * @throws AccessDeniedException    for one it may read but not do {@code action} with
     */
    private void requireTurn(TurnId turnId, AccessAction action) {
        Optional<Turn> found = turnService.findTurn(turnId);
        if (found.isEmpty()) {
            return;
        }
        if (sessionGuard.hides(found.get().sessionId())) {
            throw new NotFoundException("There is no turn " + turnId);
        }
        sessionGuard.require(found.get().sessionId(), action);
    }
}
