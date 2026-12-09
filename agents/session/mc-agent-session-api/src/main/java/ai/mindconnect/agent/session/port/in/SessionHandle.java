package ai.mindconnect.agent.session.port.in;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;

/**
 * One open session, held by a program: its turns are asked and streamed here without naming the
 * session each time. Every method hands on to the {@link TurnService} or the {@link SessionService}
 * of the runtime that opened it ({@link SessionRuntime#openSession}); closing lets go of every
 * listener put on the session here, the session itself stays. Closing the runtime closes the handle.
 */
public final class SessionHandle implements AutoCloseable {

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

    /** As {@link TurnService#ask(SessionId, String, Function)}, in this session. */
    public String ask(String question, Function<Interruption, InterruptionAnswer> answerer) {
        return turnService.ask(session.id(), question, answerer);
    }

    /** As {@link TurnService#ask(SessionId, String, Class, Function)}, in this session. */
    public <T> T ask(String question, Class<T> responseType, Function<Interruption, InterruptionAnswer> answerer) {
        return turnService.ask(session.id(), question, responseType, answerer);
    }

    /**
     * As {@link TurnService#submit}, in this session: the turn is set going and {@code listener} hears
     * it as it happens, its {@link TurnListener#delta pieces} included; returns at once.
     */
    public TurnId submit(SessionTurnRequest request, TurnListener listener) {
        return turnService.submit(request.in(session.id()), listener);
    }

    /** As {@link TurnService#submitResume(SessionId, List)}: answers what waits in this session's tree. */
    public AnswerDelivery submitResume(List<InterruptionAnswer> answers) {
        return turnService.submitResume(session.id(), answers);
    }

    /** Hears this session and every session beneath it, as {@link SessionService#listen} says, until {@link #close}. */
    public void listen(SessionListener sessionListener) {
        subscriptions.add(sessionService.listen(session.id(), sessionListener));
    }

    /** Lets go of every listener put on the session here; a second close does nothing. */
    @Override
    public void close() {
        if (open.compareAndSet(true, false)) {
            subscriptions.forEach(Subscription::close);
            subscriptions.clear();
            closed.accept(this);
        }
    }

    public SessionId getSessionId() {
        return session.id();
    }

    public Session getSession() {
        return session;
    }
}
