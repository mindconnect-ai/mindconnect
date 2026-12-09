package ai.mindconnect.agent.session.port.in;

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
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;

/**
 * One open session, held by a program: its turns are asked and streamed here without naming the
 * session each time. Every method hands on to the {@link TurnService} or the {@link SessionService}
 * of the runtime that opened it ({@link SessionRuntime#openSession}); closing lets go of every
 * listener put on the session here, the session itself stays. Closing the runtime closes the handle.
 * A closed handle does nothing more: each method that works in the session throws
 * {@link IllegalStateException}, all but {@link #close}, {@link #getSessionId} and {@link #getSession}.
 *
 * <p>Open to be extended by a runtime that hands out more of a session than its turns; such a
 * handle passes what it does here on to the services it was given, as this one does.
 */
public class SessionHandle implements AutoCloseable {

    private final SessionService sessionService;
    private final TurnService turnService;
    private final Session session;
    private final Consumer<SessionHandle> closed;
    private final List<Subscription> subscriptions = new CopyOnWriteArrayList<>();
    private final AtomicBoolean open = new AtomicBoolean(true);

    /** @param closed told once the handle is closed: how the runtime that holds it lets go of it */
    public SessionHandle(SessionService sessionService, TurnService turnService, Session session,
                         Consumer<SessionHandle> closed) {
        this.sessionService = sessionService;
        this.turnService = turnService;
        this.session = session;
        this.closed = closed;
    }

    /**
     * As {@link TurnService#ask(SessionId, String)}, in this session: says {@code question} and returns
     * the answer; a turn that asks or fails is thrown as that says.
     */
    public String ask(String question) {
        requireOpen();
        return turnService.ask(session.id(), question);
    }

    /** As {@link TurnService#ask(SessionId, String, Function)}, in this session. */
    public String ask(String question, Function<Interruption, InterruptionAnswer> answerer) {
        requireOpen();
        return turnService.ask(session.id(), question, answerer);
    }

    /** As {@link TurnService#ask(SessionId, String, Class, Function)}, in this session. */
    public <T> T ask(String question, Class<T> responseType, Function<Interruption, InterruptionAnswer> answerer) {
        requireOpen();
        return turnService.ask(session.id(), question, responseType, answerer);
    }

    /**
     * As {@link TurnService#run}, in this session: the turn runs and is returned once it stands still —
     * with its answer, or with what it asks in its interruptions.
     */
    public Turn run(SessionTurnRequest request) {
        requireOpen();
        return turnService.run(request.in(session.id()));
    }

    /**
     * As {@link TurnService#submit}, in this session: the turn is set going and {@code listener} hears
     * it as it happens, its {@link TurnListener#delta pieces} included; returns at once.
     */
    public TurnId submit(SessionTurnRequest request, TurnListener listener) {
        requireOpen();
        return turnService.submit(request.in(session.id()), listener);
    }

    /** As {@link TurnService#submitResume(SessionId, List)}: answers what waits in this session's tree. */
    public AnswerDelivery submitResume(List<InterruptionAnswer> answers) {
        requireOpen();
        return turnService.submitResume(session.id(), answers);
    }

    /**
     * Answers what waits in this session's tree, as {@link #submitResume} does, and waits until the
     * turn that took the answers stands still again ({@link TurnService#awaitStandstill(TurnId)}):
     * ended, or waiting again for what it or a sub-agent asks. That is the session's own turn, or a
     * sub-agent's in the background that asked; where no answer was delivered, the session's turn
     * that has not ended comes back as it stands.
     *
     * @throws IllegalStateException if nothing of this session took the answers and no turn of it is
     *                               unfinished, or the waiting thread is interrupted
     */
    public Turn resume(List<InterruptionAnswer> answers) {
        requireOpen();
        AnswerDelivery delivery = turnService.submitResume(session.id(), answers);
        TurnId turn = delivery.turns().stream().findFirst()
                .or(() -> turnService.findUnfinishedTurn(session.id()).map(Turn::id))
                .orElseThrow(() -> new IllegalStateException("Nothing waits in session " + session.id().value()));
        return turnService.awaitStandstill(turn);
    }

    /** As {@link #resume(List)}, for answers that are at hand one by one. */
    public Turn resume(InterruptionAnswer... answers) {
        requireOpen();
        return resume(List.of(answers));
    }

    /**
     * As {@link TurnService#findTurn}, for a turn of this session or of a session beneath it, such as a
     * sub-agent's; empty for an unknown id and for a turn of any other session.
     */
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

    /** The sessions this session's agent opened for its sub-agents, as {@link SessionService#getSubAgentSessions} lists them. */
    public List<Session> getSubAgentSessions() {
        requireOpen();
        return sessionService.getSubAgentSessions(session.id());
    }

    /**
     * Tells the turn of this session that has not ended to stop, without waiting; it ends cancelled at
     * the next point it can.
     *
     * @return the turn told to stop; empty when no turn was underway
     */
    public Optional<TurnId> cancel() {
        requireOpen();
        Optional<TurnId> unfinished = turnService.findUnfinishedTurn(session.id()).map(Turn::id);
        unfinished.ifPresent(turnService::cancel);
        return unfinished;
    }

    /**
     * Says {@code text} into the turn of this session that has not ended, as {@link TurnService#steer}
     * does; the turn takes it up before the model is asked again.
     *
     * @return the turn that took the message; empty when no turn was underway, so the caller can
     *         {@link #ask(String) ask} or {@link #submit} it as a new turn instead
     */
    public Optional<TurnId> steer(String text) {
        requireOpen();
        return turnService.findUnfinishedTurn(session.id()).map(Turn::id)
                .filter(turn -> turnService.steer(turn, List.of(ContentPart.text(text))) == Steering.ACCEPTED);
    }

    /**
     * As {@link TurnService#awaitIdle(SessionId)}: waits until nothing runs in this session's tree or
     * something waits for an answer.
     */
    public SessionStatus awaitIdle() {
        requireOpen();
        return turnService.awaitIdle(session.id());
    }

    /**
     * As {@link TurnService#awaitIdle(SessionId, Duration)}: {@link #awaitIdle()} for at most
     * {@code timeout}; {@link SessionStatus#BUSY} when the time limit passed first.
     */
    public SessionStatus awaitIdle(Duration timeout) {
        requireOpen();
        return turnService.awaitIdle(session.id(), timeout);
    }

    /** What was said in this session, as {@link SessionService#getMessages} reads it. */
    public List<TurnMessage> getMessages() {
        requireOpen();
        return sessionService.getMessages(session.id());
    }

    /** Hears this session and every session beneath it, as {@link SessionService#listen} says, until {@link #close}. */
    public void listen(SessionListener sessionListener) {
        requireOpen();
        Subscription subscription = sessionService.listen(session.id(), sessionListener);
        subscriptions.add(subscription);
        if (!open.get() && subscriptions.remove(subscription)) {
            subscription.close();     // closed meanwhile: close() may have missed it
        }
    }

    /** Lets go of every listener put on the session here; a second close does nothing. */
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
     * first, the ones a subclass adds too.
     *
     * @throws IllegalStateException if the handle is closed
     */
    protected void requireOpen() {
        if (!open.get()) {
            throw new IllegalStateException("The handle on session " + session.id().value() + " is closed");
        }
    }

    /** The id of the session, as it was opened; works on a closed handle too. */
    public SessionId getSessionId() {
        return session.id();
    }

    /**
     * The session as it stands now, read from the {@link SessionService} — a rename or another agent
     * included; works on a closed handle too.
     *
     * @throws IllegalStateException if the session no longer exists, such as after it was deleted
     */
    public Session getSession() {
        return sessionService.findSession(session.id()).orElseThrow(() ->
                new IllegalStateException("The session " + session.id().value() + " no longer exists"));
    }
}
