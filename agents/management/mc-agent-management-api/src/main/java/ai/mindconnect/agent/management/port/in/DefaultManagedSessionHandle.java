package ai.mindconnect.agent.management.port.in;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.common.NotFoundException;

/**
 * The {@link ManagedSessionHandle} of every {@link ManagementRuntime}: each method is one call on a service
 * of the runtime, naming the session. The runtime knows who acts and its services check what that caller
 * may do; the handle holds only the session's id, the listeners put through it and whether it is open.
 */
public final class DefaultManagedSessionHandle implements ManagedSessionHandle {

    private final ManagementRuntime runtime;
    private final SessionId sessionId;
    private final Set<KeptSubscription> subscriptions = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean open = new AtomicBoolean(true);

    /** @param runtime acts for the caller the handle is for, on any thread */
    public DefaultManagedSessionHandle(ManagementRuntime runtime, SessionId sessionId) {
        this.runtime = runtime;
        this.sessionId = sessionId;
    }

    @Override
    public String ask(String question) {
        return turnService().ask(sessionId, question);
    }

    @Override
    public <T> T ask(String question, Class<T> answerType) {
        return turnService().ask(sessionId, question, answerType);
    }

    @Override
    public String ask(String question, Function<Interruption, InterruptionAnswer> answerer) {
        return turnService().ask(sessionId, question, answerer);
    }

    @Override
    public <T> T ask(String question, Class<T> answerType, Function<Interruption, InterruptionAnswer> answerer) {
        return turnService().ask(sessionId, question, answerType, answerer);
    }

    @Override
    public Turn run(SessionTurnRequest request) {
        return turnService().run(request.in(sessionId));
    }

    @Override
    public TurnHandle submit(SessionTurnRequest request, TurnListener listener) {
        return new DefaultTurnHandle(this, sessionId, turnService().submit(request.in(sessionId), listener));
    }

    @Override
    public AnswerDelivery submitResume(List<InterruptionAnswer> answers) {
        return turnService().submitResume(sessionId, answers);
    }

    @Override
    public Turn resume(List<InterruptionAnswer> answers) {
        return turnService().resume(sessionId, answers);
    }

    @Override
    public Optional<TurnHandle> findTurn(TurnId turnId) {
        return turnService().findTurn(turnId).filter(turn -> isInTree(turn.sessionId()))
                .map(turn -> new DefaultTurnHandle(this, turn.sessionId(), turn.id()));
    }

    /** Whether {@code other} is this session or one beneath it, following the parents up. */
    private boolean isInTree(SessionId other) {
        SessionService sessionService = sessionService();
        Optional<SessionId> current = Optional.of(other);
        while (current.isPresent()) {
            if (current.get().equals(sessionId)) {
                return true;
            }
            current = sessionService.findSession(current.get()).flatMap(Session::parentId);
        }
        return false;
    }

    @Override
    public Optional<TurnHandle> findUnfinishedTurn() {
        return turnService().findUnfinishedTurn(sessionId)
                .map(turn -> new DefaultTurnHandle(this, turn.sessionId(), turn.id()));
    }

    @Override
    public List<Interruption> getOpenInterruptions() {
        return turnService().getOpenInterruptions(sessionId);
    }

    @Override
    public List<WaitingMessage> getWaitingMessages() {
        return turnService().getWaitingMessages(sessionId);
    }

    @Override
    public boolean withdrawMessage(String messageId) {
        return turnService().withdrawMessage(sessionId, messageId);
    }

    @Override
    public List<Session> getSubAgentSessions() {
        return sessionService().getSubAgentSessions(sessionId);
    }

    @Override
    public Optional<TurnId> cancel() {
        return turnService().cancel(sessionId);
    }

    @Override
    public Optional<TurnId> steer(String text) {
        return turnService().steer(sessionId, text);
    }

    @Override
    public SessionStatus awaitIdle() {
        return turnService().awaitIdle(sessionId);
    }

    @Override
    public SessionStatus awaitIdle(Duration timeout) {
        return turnService().awaitIdle(sessionId, timeout);
    }

    @Override
    public List<TurnMessage> getMessages() {
        return sessionService().getMessages(sessionId);
    }

    @Override
    public Subscription listen(SessionListener sessionListener) {
        SessionService sessionService = sessionService();
        return keep(kept -> sessionService.listen(sessionId, sessionListener));
    }

    @Override
    public ManagedSessionHandle fork() {
        return handOut(sessionManagement().fork(sessionId).id());
    }

    @Override
    public ManagedSessionHandle forkAsChild() {
        return handOut(sessionManagement().forkAsChild(sessionId).id());
    }

    @Override
    public ManagedSession getManagedSession() {
        return runtime.sessionManagement().findSession(sessionId).orElseThrow(() ->
                new IllegalStateException("The session " + sessionId.value() + " no longer exists"));
    }

    @Override
    public List<ManagedMessage> getManagedMessages() {
        return sessionManagement().getMessages(sessionId);
    }

    @Override
    public int deleteMessagesInRange(long from, long to) {
        return sessionManagement().deleteMessagesInRange(sessionId, from, to);
    }

    @Override
    public WorkingMemory getWorkingMemory() {
        return workspaceManagement().getWorkingMemory(sessionId);
    }

    @Override
    public int compress() {
        return workspaceManagement().compress(sessionId);
    }

    @Override
    public ManagedSession changeDirectories(SessionDirectories directories) {
        return sessionManagement().changeDirectories(sessionId, directories);
    }

    @Override
    public Optional<String> getOwnDirectory() {
        return workspaceManagement().getOwnDirectory(sessionId);
    }

    @Override
    public ManagedSession rename(String title) {
        return sessionManagement().rename(sessionId, title);
    }

    @Override
    public ManagedSession useAgent(String agentName) {
        requireOpen();
        AgentId agent = runtime.agentManagement().findAgentByName(agentName).orElseThrow(() ->
                new IllegalArgumentException("There is no agent " + agentName)).id();
        return runtime.sessionManagement().useAgent(sessionId, agent);
    }

    @Override
    public ManagedSession attachFile(SessionAttachment file) {
        return sessionManagement().attachFile(sessionId, file);
    }

    @Override
    public ManagedSession detachFile(String fileName) {
        return sessionManagement().detachFile(sessionId, fileName);
    }

    @Override
    public void delete() {
        sessionManagement().delete(sessionId);
        close();
    }

    /** Ends every listener put through the handle; a second close does nothing. */
    @Override
    public void close() {
        if (open.compareAndSet(true, false)) {
            List.copyOf(subscriptions).forEach(KeptSubscription::close);
        }
    }

    @Override
    public SessionId sessionId() {
        return sessionId;
    }

    @Override
    public Session getSession() {
        return runtime.get(SessionService.class).findSession(sessionId).orElseThrow(() ->
                new IllegalStateException("The session " + sessionId.value() + " no longer exists"));
    }

    /**
     * Keeps a listener's place until it is closed, the service lets go of it or the handle is closed.
     *
     * @param listen puts the listener in place, given the place handed out for it, and returns the service's
     */
    Subscription keep(Function<KeptSubscription, Subscription> listen) {
        KeptSubscription kept = new KeptSubscription();
        subscriptions.add(kept);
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

    /** @throws IllegalStateException if the handle is closed */
    void requireOpen() {
        if (!open.get()) {
            throw new IllegalStateException("The handle on session " + sessionId.value() + " is closed");
        }
    }

    TurnService turnService() {
        requireOpen();
        return runtime.turnService();
    }

    private SessionService sessionService() {
        requireOpen();
        return runtime.get(SessionService.class);
    }

    private SessionManagement sessionManagement() {
        requireOpen();
        return runtime.sessionManagement();
    }

    private SessionWorkspaceManagement workspaceManagement() {
        requireOpen();
        return runtime.sessionWorkspaceManagement();
    }

    private ManagedSessionHandle handOut(SessionId opened) {
        return runtime.openExistingSession(opened).orElseThrow(() ->
                new NotFoundException("There is no session " + opened.value()));
    }

    /**
     * A listener's place: closed by its caller or with the handle, it closes the service's place once; let
     * go of by the service, as at the end of a turn ({@link #release}), it closes nothing.
     */
    final class KeptSubscription implements Subscription {

        private Subscription given;
        private boolean closed;

        synchronized void placed(Subscription place) {
            given = place;
            if (closed) {
                place.close();
            }
        }

        @Override
        public void close() {
            Subscription toClose;
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
                toClose = given;
            }
            subscriptions.remove(this);
            if (toClose != null) {
                toClose.close();
            }
        }

        /** The service let go of the listener itself: nothing more to close. */
        synchronized void release() {
            closed = true;
            given = null;
            subscriptions.remove(this);
        }
    }
}
