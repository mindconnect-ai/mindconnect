package ai.mindconnect.agent.management.builder;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.builder.RuntimeSessionHandle;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * The {@link ManagedSessionHandle} a {@link PluginManagementRuntime} hands out. It holds a
 * {@link RuntimeSessionHandle} for the session's turns, messages and listeners and passes those on to
 * it; what is done to the session as a managed one it does on the session and agent management. Every
 * service it is given works in the handle's scope ({@link InScope}), so whatever it does runs there.
 *
 * <p>The handle is handed out only to a scope that may read the session; what changes it — a turn, a
 * steer, a cancel, a rename — asks the access policy first and refuses with
 * {@link AccessDeniedException} where the scope may not write it, as an
 * admin may not write another user's session unless the installation says so.
 */
final class RuntimeManagedSessionHandle implements ManagedSessionHandle {

    private final PluginManagementRuntime runtime;
    private final Scope scope;
    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    private final RuntimeSessionHandle session;
    /** The session as the access policy is asked about it: its owner never changes. */
    private final AccessResource.Session resource;

    /** @param closed told once the handle is closed: how the runtime lets go of it */
    RuntimeManagedSessionHandle(PluginManagementRuntime runtime, ScopeSupplier scopeSupplier, Scope scope,
                                Session session, Consumer<SessionHandle> closed) {
        this.runtime = runtime;
        this.scope = scope;
        this.resource = AccessCheck.of(session);
        this.sessionManagement = new AccessCheckedSessionManagement(
                InScope.of(SessionManagement.class, runtime.sessionManagement(), scopeSupplier, scope),
                runtime.access(), () -> scope);
        this.agentManagement = InScope.of(AgentManagement.class, runtime.agentManagement(), scopeSupplier, scope);
        SessionService sessionService = InScope.of(SessionService.class, runtime.sessionService(), scopeSupplier, scope);
        this.session = new RuntimeSessionHandle(sessionService,
                InScope.of(TurnService.class, runtime.turnService(), scopeSupplier, scope), session,
                spec -> runtime.handOut(scope, sessionService.createSession(spec)), ignored -> closed.accept(this));
    }

    @Override
    public Scope scope() {
        return scope;
    }

    @Override
    public ManagedSessionHandle fork() {
        session.requireOpen();
        return runtime.handOut(scope, sessionManagement.fork(sessionId()).id());
    }

    @Override
    public ManagedSession rename(String title) {
        session.requireOpen();
        return sessionManagement.rename(sessionId(), title);
    }

    @Override
    public ManagedSession useAgent(String agentName) {
        session.requireOpen();
        AgentId agent = agentManagement.findAgentByName(agentName).orElseThrow(() ->
                new IllegalArgumentException("There is no agent " + agentName)).id();
        return sessionManagement.useAgent(sessionId(), agent);
    }

    @Override
    public ManagedSession attachFile(SessionAttachment file) {
        session.requireOpen();
        return sessionManagement.attachFile(sessionId(), file);
    }

    @Override
    public ManagedSession detachFile(String fileName) {
        session.requireOpen();
        return sessionManagement.detachFile(sessionId(), fileName);
    }

    @Override
    public void delete() {
        session.requireOpen();
        sessionManagement.delete(sessionId());
        close();
    }

    @Override
    public String ask(String question) {
        requireWrite();
        return session.ask(question);
    }

    @Override
    public <T> T ask(String question, Class<T> answerType) {
        requireWrite();
        return session.ask(question, answerType);
    }

    @Override
    public String ask(String question, Function<Interruption, InterruptionAnswer> answerer) {
        requireWrite();
        return session.ask(question, answerer);
    }

    @Override
    public <T> T ask(String question, Class<T> answerType, Function<Interruption, InterruptionAnswer> answerer) {
        requireWrite();
        return session.ask(question, answerType, answerer);
    }

    @Override
    public Turn run(SessionTurnRequest request) {
        requireWrite();
        return session.run(request);
    }

    @Override
    public TurnId submit(SessionTurnRequest request, TurnListener listener) {
        requireWrite();
        return session.submit(request, listener);
    }

    @Override
    public AnswerDelivery submitResume(List<InterruptionAnswer> answers) {
        requireWrite();
        return session.submitResume(answers);
    }

    @Override
    public Turn resume(List<InterruptionAnswer> answers) {
        requireWrite();
        return session.resume(answers);
    }

    @Override
    public Optional<Turn> findTurn(TurnId turnId) {
        return session.findTurn(turnId);
    }

    @Override
    public List<Session> getSubAgentSessions() {
        return session.getSubAgentSessions();
    }

    @Override
    public Optional<TurnId> cancel() {
        requireWrite();
        return session.cancel();
    }

    @Override
    public Optional<TurnId> steer(String text) {
        requireWrite();
        return session.steer(text);
    }

    @Override
    public SessionStatus awaitIdle() {
        return session.awaitIdle();
    }

    @Override
    public SessionStatus awaitIdle(Duration timeout) {
        return session.awaitIdle(timeout);
    }

    @Override
    public List<TurnMessage> getMessages() {
        return session.getMessages();
    }

    @Override
    public Subscription listen(SessionListener sessionListener) {
        return session.listen(sessionListener);
    }

    @Override
    public void close() {
        session.close();
    }

    /**
     * Lets a turn, a steer or a cancel pass where the handle's scope may write the session.
     *
     * @throws AccessDeniedException where it may not
     */
    private void requireWrite() {
        AccessCheck access = runtime.access();
        access.require(access.principalOf(scope), AccessAction.WRITE, resource);
    }

    @Override
    public SessionId sessionId() {
        return session.sessionId();
    }

    @Override
    public Session getSession() {
        return session.getSession();
    }
}
