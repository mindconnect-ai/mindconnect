package ai.mindconnect.agent.session.builder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * The {@link SessionHandle} a runtime hands out: every method passes on to the services it was given,
 * naming the session, and a turn is handed out as a {@link RuntimeTurnHandle} on the same services.
 * The {@link PluginSessionRuntime} makes it; the management runtime's handle is one, given services
 * that work in the handle's scope, which asks the access policy before each change
 * ({@link #requireWrite}).
 *
 * <p>The handle is held by its {@link Owner} only while a listener put through it is in place, since
 * only then has it something to let go of: one that only asks and submits leaves nothing behind, and
 * one whose listeners are all gone is let go of again. Whether its owner is
 * closed it asks on each use, so a handle the owner never held is closed with it all the same.
 */
public class RuntimeSessionHandle implements SessionHandle {

    /** The runtime a handle is of: it holds the handles that listen, and closes them when it is closed. */
    public interface Owner {

        /**
         * Holds {@code handle} until it is let go of or the owner is closed; told when the handle's first
         * listener is put in place, and again after it had none.
         *
         * @throws IllegalStateException once the owner is closed, after closing the handle
         */
        void hold(SessionHandle handle);

        /** Lets go of {@code handle}, told once its last listener is gone, closed by its caller, with its turn or with the handle. */
        void letGo(SessionHandle handle);

        /** Whether the owner is closed, and with it every handle it made. */
        boolean isClosed();
    }

    private final SessionService sessionService;
    private final TurnService turnService;
    private final SessionId sessionId;
    private final Function<SessionSpec, ? extends SessionHandle> opener;
    private final Owner owner;
    /** The listeners' places in use; guarded by itself, the owner holds the handle while it is not empty. */
    private final List<KeptSubscription> subscriptions = new ArrayList<>();
    private final AtomicBoolean open = new AtomicBoolean(true);

    /**
     * @param opener opens a session of the spec and hands out a handle on it, held as this one is:
     *               how a {@link #fork()} is handed out
     * @param owner  the runtime that holds the handle once it listens, and lets go of it once it is closed
     */
    public RuntimeSessionHandle(SessionService sessionService, TurnService turnService, SessionId sessionId,
                                Function<SessionSpec, ? extends SessionHandle> opener, Owner owner) {
        this.sessionService = sessionService;
        this.turnService = turnService;
        this.sessionId = sessionId;
        this.opener = opener;
        this.owner = owner;
    }

    @Override
    public String ask(String question) {
        requireWrite();
        return turnService.ask(sessionId, question);
    }

    @Override
    public <T> T ask(String question, Class<T> answerType) {
        requireWrite();
        return turnService.ask(sessionId, question, answerType);
    }

    @Override
    public String ask(String question, Function<Interruption, InterruptionAnswer> answerer) {
        requireWrite();
        return turnService.ask(sessionId, question, answerer);
    }

    @Override
    public <T> T ask(String question, Class<T> answerType, Function<Interruption, InterruptionAnswer> answerer) {
        requireWrite();
        return turnService.ask(sessionId, question, answerType, answerer);
    }

    @Override
    public Turn run(SessionTurnRequest request) {
        requireWrite();
        return turnService.run(request.in(sessionId));
    }

    @Override
    public TurnHandle submit(SessionTurnRequest request, TurnListener listener) {
        requireWrite();
        return new RuntimeTurnHandle(this, turnService, sessionId, turnService.submit(request.in(sessionId), listener));
    }

    @Override
    public AnswerDelivery submitResume(List<InterruptionAnswer> answers) {
        requireWrite();
        return turnService.submitResume(sessionId, answers);
    }

    @Override
    public Turn resume(List<InterruptionAnswer> answers) {
        requireWrite();
        AnswerDelivery delivery = turnService.submitResume(sessionId, answers);
        TurnId turn = delivery.turns().stream().findFirst()
                .or(() -> turnService.findUnfinishedTurn(sessionId).map(Turn::id))
                .orElseThrow(() -> new IllegalStateException("Nothing waits in session " + sessionId.value()));
        return turnService.awaitStandstill(turn);
    }

    @Override
    public Optional<TurnHandle> findTurn(TurnId turnId) {
        requireOpen();
        return turnService.findTurn(turnId).filter(turn -> isInTree(turn.sessionId()))
                .map(turn -> new RuntimeTurnHandle(this, turnService, turn.sessionId(), turn.id()));
    }

    /** Whether {@code sessionId} is this session or one beneath it, following the parents up. */
    private boolean isInTree(SessionId sessionId) {
        Optional<SessionId> current = Optional.of(sessionId);
        while (current.isPresent()) {
            if (current.get().equals(this.sessionId)) {
                return true;
            }
            current = sessionService.findSession(current.get()).flatMap(Session::parentId);
        }
        return false;
    }

    @Override
    public Optional<TurnHandle> findUnfinishedTurn() {
        requireOpen();
        return turnService.findUnfinishedTurn(sessionId)
                .map(turn -> new RuntimeTurnHandle(this, turnService, turn.sessionId(), turn.id()));
    }

    @Override
    public List<Interruption> getOpenInterruptions() {
        requireOpen();
        return turnService.getOpenInterruptions(sessionId);
    }

    @Override
    public List<WaitingMessage> getWaitingMessages() {
        requireOpen();
        return turnService.getWaitingMessages(sessionId);
    }

    @Override
    public boolean withdrawMessage(String messageId) {
        requireWrite();
        return turnService.withdrawMessage(sessionId, messageId);
    }

    @Override
    public List<Session> getSubAgentSessions() {
        requireOpen();
        return sessionService.getSubAgentSessions(sessionId);
    }

    @Override
    public Optional<TurnId> cancel() {
        requireWrite();
        Optional<TurnId> unfinished = turnService.findUnfinishedTurn(sessionId).map(Turn::id);
        unfinished.ifPresent(turnService::cancel);
        return unfinished;
    }

    @Override
    public Optional<TurnId> steer(String text) {
        requireWrite();
        return turnService.findUnfinishedTurn(sessionId).map(Turn::id)
                .filter(turn -> turnService.steer(turn, List.of(ContentPart.text(text))) == Steering.ACCEPTED);
    }

    @Override
    public SessionStatus awaitIdle() {
        requireOpen();
        return turnService.awaitIdle(sessionId);
    }

    @Override
    public SessionStatus awaitIdle(Duration timeout) {
        requireOpen();
        return turnService.awaitIdle(sessionId, timeout);
    }

    @Override
    public List<TurnMessage> getMessages() {
        requireOpen();
        return sessionService.getMessages(sessionId);
    }

    @Override
    public Subscription listen(SessionListener sessionListener) {
        requireOpen();
        return keep(kept -> sessionService.listen(sessionId, sessionListener));
    }

    /**
     * Keeps a listener's place until it is closed, the service lets go of it ({@link KeptSubscription#release})
     * or the handle is closed: what a listener on the session or on one of its turns is closed with. The
     * owner holds the handle while it keeps one, from the first on, and lets go of it after the last.
     *
     * @param listen puts the listener in place, given the place handed out for it, and returns the
     *               service's
     * @return the place to hand out
     */
    Subscription keep(Function<KeptSubscription, Subscription> listen) {
        KeptSubscription kept = new KeptSubscription(this::forget);
        synchronized (subscriptions) {
            if (subscriptions.isEmpty()) {
                owner.hold(this);
            }
            subscriptions.add(kept);
        }
        try {
            kept.placed(listen.apply(kept));
        } catch (RuntimeException e) {
            kept.release();
            throw e;
        }
        if (!open.get()) {
            kept.close();     // closed meanwhile: close() may have missed it
        }
        return kept;
    }

    /** Forgets a place that is gone; the owner lets go of the handle once it keeps none. */
    private void forget(KeptSubscription kept) {
        synchronized (subscriptions) {
            if (subscriptions.remove(kept) && subscriptions.isEmpty()) {
                owner.letGo(this);
            }
        }
    }

    @Override
    public SessionHandle fork() {
        requireOpen();
        return opener.apply(SessionSpec.forkOf(getSession()));
    }

    @Override
    public void close() {
        if (open.compareAndSet(true, false)) {
            List<KeptSubscription> kept;
            synchronized (subscriptions) {
                kept = List.copyOf(subscriptions);
            }
            kept.forEach(KeptSubscription::close);     // the last one closed lets go of the handle
        }
    }

    /**
     * Fails once the handle or its owner is closed: every method that does something in the session
     * calls it first, and so does a handle that holds this one for what it adds.
     *
     * @throws IllegalStateException if the handle is closed
     */
    protected void requireOpen() {
        if (!open.get() || owner.isClosed()) {
            throw new IllegalStateException("The handle on session " + sessionId.value() + " is closed");
        }
    }

    /**
     * Lets a change of the session pass — a turn, an answer, a steer, a cancel, a withdrawn message —
     * here and on the turns handed out: fails as {@link #requireOpen} does. A handle that asks the
     * access policy first adds that.
     *
     * @throws IllegalStateException if the handle is closed
     */
    protected void requireWrite() {
        requireOpen();
    }

    @Override
    public SessionId sessionId() {
        return sessionId;
    }

    @Override
    public Session getSession() {
        return sessionService.findSession(sessionId).orElseThrow(() ->
                new IllegalStateException("The session " + sessionId.value() + " no longer exists"));
    }
}
