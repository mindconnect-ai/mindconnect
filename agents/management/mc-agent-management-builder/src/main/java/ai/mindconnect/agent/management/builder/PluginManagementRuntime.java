package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * A {@link ManagementRuntime} on the started registry of a session runtime: the management API is
 * what the registry's plugins provide, the scope is the one the registry's stores ask, and closing the
 * session runtime closes the registry. A call runs in another scope only where the scope is bound per
 * thread; a runtime fixed to one scope runs a call in that one alone.
 *
 * <p>The session handles it opens keep their scope ({@link RuntimeSessionHandle}); closing closes
 * them and every listener on a user's sessions, then the session runtime.
 */
final class PluginManagementRuntime implements ManagementRuntime {

    private final SessionRuntime sessionRuntime;
    private final PluginRegistry registry;
    private final ScopeSupplier scope;
    private final Set<SessionHandle> handles = ConcurrentHashMap.newKeySet();
    private final Set<UserSessionListening> listenings = ConcurrentHashMap.newKeySet();

    PluginManagementRuntime(SessionRuntime sessionRuntime, PluginRegistry registry, ScopeSupplier scope) {
        this.sessionRuntime = sessionRuntime;
        this.registry = registry;
        this.scope = scope;
    }

    @Override
    public SessionService sessionService() {
        return sessionRuntime.sessionService();
    }

    @Override
    public TurnService turnService() {
        return sessionRuntime.turnService();
    }

    @Override
    public ManagedSessionHandle openSession(SessionSpec sessionSpec) {
        return handOut(scope.get(), sessionService().open(sessionSpec));
    }

    @Override
    public ManagedSessionHandle openSession(UserId user, String agentName) {
        Scope where = scope.get().withUser(user);
        return callIn(where, () -> {
            ManagedAgent agent = agentManagement().findByName(agentName).orElseThrow(() ->
                    new IllegalArgumentException("There is no agent " + agentName));
            SessionId opened = sessionManagement().openOn(user, agent.id()).id();
            return handOut(where, opened);
        });
    }

    @Override
    public Optional<ManagedSessionHandle> findManagedSession(SessionId sessionId) {
        Scope where = scope.get();
        return callIn(where, () -> sessionService().findSession(sessionId).map(session -> handOut(where, session)));
    }

    @Override
    public Subscription listen(UserId user, SessionListener listener) {
        UserSessionListening listening = new UserSessionListening(this, scope, scope.get().withUser(user), listener,
                listenings::remove);
        listenings.add(listening);
        return listening.start();
    }

    /** A handle on a session of {@code where}, held until it or the runtime is closed. */
    ManagedSessionHandle handOut(Scope where, SessionId sessionId) {
        return callIn(where, () -> handOut(where, sessionService().findSession(sessionId).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + sessionId.value()))));
    }

    private ManagedSessionHandle handOut(Scope where, Session session) {
        listenings.forEach(listening -> listening.opened(where, session));
        ManagedSessionHandle handle = new RuntimeSessionHandle(this, scope, where, session, handles::remove);
        handles.add(handle);
        return handle;
    }

    /** Whether the handle is still held: open, and closed by neither itself nor the runtime. */
    boolean holds(SessionHandle handle) {
        return handles.contains(handle);
    }

    /** Runs {@code body} in {@code where} as the scope supplier binds it; one fixed for good runs it as it is. */
    <T> T callIn(Scope where, Supplier<T> body) {
        try {
            return scope.callIn(where, body::get);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public AgentManagement agentManagement() {
        return registry.get(AgentManagement.class);
    }

    @Override
    public SessionManagement sessionManagement() {
        return registry.get(SessionManagement.class);
    }

    @Override
    public UserService userService() {
        return registry.get(UserService.class);
    }

    @Override
    public UserToolService userToolService() {
        return registry.get(UserToolService.class);
    }

    @Override
    public NamespaceService namespaceService() {
        return registry.get(NamespaceService.class);
    }

    @Override
    public ScopedManagement in(Scope scope) {
        if (!(this.scope instanceof ThreadBoundScopeSupplier) && !this.scope.get().equals(scope)) {
            throw new IllegalStateException("This runtime works in " + this.scope.get() + " alone, not in " + scope);
        }
        return new RuntimeScopedManagement(this, this.scope, scope);
    }

    @Override
    public void runIn(Scope scope, Runnable body) {
        runIn(scope, () -> {
            body.run();
            return null;
        });
    }

    @Override
    public <T> T runIn(Scope scope, Supplier<T> body) {
        if (this.scope instanceof ThreadBoundScopeSupplier bound) {
            return bound.runIn(scope, body);
        }
        if (!this.scope.get().equals(scope)) {
            throw new IllegalStateException("This runtime works in " + this.scope.get() + " alone, not in " + scope);
        }
        return body.get();
    }

    @Override
    public <T> T get(Class<T> type) {
        return registry.get(type);
    }

    @Override
    public void close() {
        List.copyOf(handles).forEach(SessionHandle::close);
        List.copyOf(listenings).forEach(UserSessionListening::close);
        sessionRuntime.close();
    }
}
