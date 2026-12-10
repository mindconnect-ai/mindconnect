package ai.mindconnect.agent.session.builder;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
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
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * The {@link SessionHandle} a runtime hands out: every method passes on to the services it was given,
 * naming the session. The {@link PluginSessionRuntime} makes it; the management runtime holds one
 * inside each of its handles, given services that work in the handle's scope.
 */
public final class RuntimeSessionHandle implements SessionHandle {

    private final SessionService sessionService;
    private final TurnService turnService;
    private final Session session;
    private final Function<SessionSpec, ? extends SessionHandle> opener;
    private final Consumer<SessionHandle> closed;
    private final List<Subscription> subscriptions = new CopyOnWriteArrayList<>();
    private final AtomicBoolean open = new AtomicBoolean(true);

    /**
     * @param opener opens a session of the spec and hands out a handle on it, held as this one is:
     *               how a {@link #fork()} is handed out
     * @param closed told once the handle is closed: how the runtime that holds it lets go of it
     */
    public RuntimeSessionHandle(SessionService sessionService, TurnService turnService, Session session,
                                Function<SessionSpec, ? extends SessionHandle> opener, Consumer<SessionHandle> closed) {
        this.sessionService = sessionService;
        this.turnService = turnService;
        this.session = session;
        this.opener = opener;
        this.closed = closed;
    }

    @Override
    public String ask(String question) {
        requireOpen();
        return turnService.ask(session.id(), question);
    }

    @Override
    public <T> T ask(String question, Class<T> answerType) {
        requireOpen();
        return turnService.ask(session.id(), question, answerType);
    }

    @Override
    public String ask(String question, Function<Interruption, InterruptionAnswer> answerer) {
        requireOpen();
        return turnService.ask(session.id(), question, answerer);
    }

    @Override
    public <T> T ask(String question, Class<T> answerType, Function<Interruption, InterruptionAnswer> answerer) {
        requireOpen();
        return turnService.ask(session.id(), question, answerType, answerer);
    }

    @Override
    public Turn run(SessionTurnRequest request) {
        requireOpen();
        return turnService.run(request.in(session.id()));
    }

    @Override
    public TurnId submit(SessionTurnRequest request, TurnListener listener) {
        requireOpen();
        return turnService.submit(request.in(session.id()), listener);
    }

    @Override
    public AnswerDelivery submitResume(List<InterruptionAnswer> answers) {
        requireOpen();
        return turnService.submitResume(session.id(), answers);
    }

    @Override
    public Turn resume(List<InterruptionAnswer> answers) {
        requireOpen();
        AnswerDelivery delivery = turnService.submitResume(session.id(), answers);
        TurnId turn = delivery.turns().stream().findFirst()
                .or(() -> turnService.findUnfinishedTurn(session.id()).map(Turn::id))
                .orElseThrow(() -> new IllegalStateException("Nothing waits in session " + session.id().value()));
        return turnService.awaitStandstill(turn);
    }

    @Override
    public Optional<Turn> findTurn(TurnId turnId) {
        requireOpen();
        return turnService.findTurn(turnId).filter(turn -> isInTree(turn.sessionId()));
    }

    /** Whether {@code sessionId} is this session or one beneath it, following the parents up. */
    private boolean isInTree(SessionId sessionId) {
        Optional<SessionId> current = Optional.of(sessionId);
        while (current.isPresent()) {
            if (current.get().equals(session.id())) {
                return true;
            }
            current = sessionService.findSession(current.get()).flatMap(Session::parentId);
        }
        return false;
    }

    @Override
    public List<Session> getSubAgentSessions() {
        requireOpen();
        return sessionService.getSubAgentSessions(session.id());
    }

    @Override
    public Optional<TurnId> cancel() {
        requireOpen();
        Optional<TurnId> unfinished = turnService.findUnfinishedTurn(session.id()).map(Turn::id);
        unfinished.ifPresent(turnService::cancel);
        return unfinished;
    }

    @Override
    public Optional<TurnId> steer(String text) {
        requireOpen();
        return turnService.findUnfinishedTurn(session.id()).map(Turn::id)
                .filter(turn -> turnService.steer(turn, List.of(ContentPart.text(text))) == Steering.ACCEPTED);
    }

    @Override
    public SessionStatus awaitIdle() {
        requireOpen();
        return turnService.awaitIdle(session.id());
    }

    @Override
    public SessionStatus awaitIdle(Duration timeout) {
        requireOpen();
        return turnService.awaitIdle(session.id(), timeout);
    }

    @Override
    public List<TurnMessage> getMessages() {
        requireOpen();
        return sessionService.getMessages(session.id());
    }

    @Override
    public Subscription listen(SessionListener sessionListener) {
        requireOpen();
        Subscription subscription = sessionService.listen(session.id(), sessionListener);
        subscriptions.add(subscription);
        if (!open.get() && subscriptions.remove(subscription)) {
            subscription.close();     // closed meanwhile: close() may have missed it
        }
        return () -> {
            if (subscriptions.remove(subscription)) {
                subscription.close();
            }
        };
    }

    @Override
    public SessionHandle fork() {
        requireOpen();
        return opener.apply(SessionSpec.forkOf(getSession()));
    }

    @Override
    public void close() {
        if (open.compareAndSet(true, false)) {
            subscriptions.forEach(subscription -> {
                if (subscriptions.remove(subscription)) {
                    subscription.close();
                }
            });
            closed.accept(this);
        }
    }

    /**
     * Fails once the handle is closed: every method that does something in the session calls it
     * first, and so does a handle that holds this one for what it adds.
     *
     * @throws IllegalStateException if the handle is closed
     */
    public void requireOpen() {
        if (!open.get()) {
            throw new IllegalStateException("The handle on session " + session.id().value() + " is closed");
        }
    }

    @Override
    public SessionId getSessionId() {
        return session.id();
    }

    @Override
    public Session getSession() {
        return sessionService.findSession(session.id()).orElseThrow(() ->
                new IllegalStateException("The session " + session.id().value() + " no longer exists"));
    }
}
