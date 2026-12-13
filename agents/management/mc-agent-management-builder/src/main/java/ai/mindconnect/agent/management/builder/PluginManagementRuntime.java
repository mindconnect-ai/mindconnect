package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.builder.RuntimeSessionHandle;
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
 * session runtime closes the registry. A call runs in another namespace only where the scope is bound
 * per thread; a runtime fixed to one namespace runs a call in that one alone, for whichever user the
 * call names ({@link FixedNamespaceScope}).
 *
 * <p>The per-namespace work is done through the views {@link #in} and {@link #current} hand out
 * ({@link RuntimeScopedManagement}); the runtime holds what they open — the session handles that
 * listen, which keep their scope ({@link RuntimeManagedSessionHandle}), and the listeners on a user's
 * sessions — and closing closes them, then the session runtime. A handle that never listened holds
 * nothing; it asks the runtime on each use, so it is closed with it all the same.
 */
final class PluginManagementRuntime implements ManagementRuntime {

    private final SessionRuntime sessionRuntime;
    private final PluginRegistry registry;
    private final ScopeSupplier scope;
    private final Set<SessionHandle> handles = ConcurrentHashMap.newKeySet();
    private final Set<UserSessionListening> listenings = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();

    /** Holds the handles that listen, so closing the runtime lets go of their listeners. */
    private final RuntimeSessionHandle.Owner owner = new RuntimeSessionHandle.Owner() {

        @Override
        public void hold(SessionHandle handle) {
            handles.add(handle);
            if (closed.get()) {
                handle.close();     // closed meanwhile: close() may have missed it
                requireOpen();
            }
        }

        @Override
        public void letGo(SessionHandle handle) {
            handles.remove(handle);
        }

        @Override
        public boolean isClosed() {
            return closed.get();
        }
    };

    PluginManagementRuntime(SessionRuntime sessionRuntime, PluginRegistry registry, ScopeSupplier scope) {
        this.sessionRuntime = sessionRuntime;
        this.registry = registry;
        this.scope = scope;
    }

    /**
     * Lets the work go on where {@code where} may do {@code action} with {@code what}, as the installation's
     * {@link AccessGuard} answers in that scope; where none is installed, nothing is checked.
     *
     * @throws ai.mindconnect.agent.access.domain.AccessDeniedException where it may not
     */
    void require(Scope where, AccessAction action, AccessResource what) {
        callIn(where, () -> {
            registry.find(AccessGuard.class).ifPresent(guard -> guard.require(action, what));
            return null;
        });
    }

    /** The session runtime underneath, which works in the calling thread's scope; not handed out. */
    SessionRuntime sessionRuntime() {
        return sessionRuntime;
    }

    SessionService sessionService() {
        return sessionRuntime.sessionService();
    }

    TurnService turnService() {
        return sessionRuntime.turnService();
    }

    /** The agents as the registry hands them out: as the current work may use them. */
    AgentManagement agentManagement() {
        return registry.get(AgentManagement.class);
    }

    /** The sessions as the registry hands them out: as the current work may use them. */
    SessionManagement sessionManagement() {
        return registry.get(SessionManagement.class);
    }

    @Override
    public UserToolService userToolService() {
        return registry.get(UserToolService.class);
    }

    /**
     * Hears every session of {@code where}'s user in its namespace until the subscription or the
     * runtime is closed ({@link UserSessionListening}).
     */
    Subscription listen(Scope where, SessionListener listener) {
        requireOpen();
        UserSessionListening listening = new UserSessionListening(this, scope, where, listener, listenings::remove);
        listenings.add(listening);
        if (closed.get()) {
            listening.close();      // closed meanwhile: close() may have missed it
            requireOpen();
        }
        return listening.start();
    }

    /**
     * A handle on a session of {@code where}, read once through the session management, which answers
     * as the access policy lets {@code where} read: how a session just created or forked is handed out.
     *
     * @throws IllegalArgumentException for an id no session {@code where} may read has
     */
    ManagedSessionHandle handOut(Scope where, SessionId sessionId) {
        return handOut(where, callIn(where, () -> sessionManagement().findSession(sessionId))
                .orElseThrow(() -> new IllegalArgumentException("There is no session " + sessionId.value())));
    }

    /**
     * A handle on {@code session} of {@code where}, held from its first listener until it or the runtime
     * is closed; the listeners of its user hear it from its first turn on. The session is one the
     * session management found for {@code where}, so {@code where} may read it; it is not asked again.
     */
    ManagedSessionHandle handOut(Scope where, ManagedSession session) {
        requireOpen();
        listenings.forEach(listening -> listening.opened(where, session));
        return new RuntimeManagedSessionHandle(this, scope, where, session, owner);
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("The management runtime is closed");
        }
    }

    /** Whether the runtime holds the handle to close it: it listens, and was closed by neither itself nor the runtime. */
    boolean holds(SessionHandle handle) {
        return handles.contains(handle);
    }

    /**
     * Runs {@code body} in {@code where} as the scope supplier binds it; one fixed to a namespace binds
     * its user. Fails once the runtime is closed, so a closed runtime opens and finds nothing more.
     */
    <T> T callIn(Scope where, Supplier<T> body) {
        requireOpen();
        try {
            return scope.callIn(where, body::get);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public UserService userService() {
        return registry.get(UserService.class);
    }

    @Override
    public NamespaceService namespaceService() {
        return registry.get(NamespaceService.class);
    }

    @Override
    public ScopedManagement in(Scope scope) {
        requireNamespace(scope);
        return RuntimeScopedManagement.in(this, this.scope, scope);
    }

    /** Fails for a namespace a runtime fixed to another cannot work in; any user may act in its own. */
    private void requireNamespace(Scope scope) {
        if (!(this.scope instanceof ThreadBoundScopeSupplier) && !this.scope.namespace().equals(scope.namespace())) {
            throw new IllegalStateException("This runtime works in the namespace " + this.scope.namespace().value()
                    + " alone, not in " + scope);
        }
    }

    @Override
    public ScopedManagement current() {
        return RuntimeScopedManagement.current(this, scope);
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
        requireNamespace(scope);
        return callIn(scope, body);
    }

    /** What the registry provides of {@code type}. */
    @Override
    public <T> T get(Class<T> type) {
        return registry.get(type);
    }

    /** What the registry provides of {@code type}, if anything. */
    @Override
    public <T> Optional<T> find(Class<T> type) {
        return registry.find(type);
    }

    @Override
    public void close() {
        closed.set(true);
        List.copyOf(handles).forEach(SessionHandle::close);
        List.copyOf(listenings).forEach(UserSessionListening::close);
        sessionRuntime.close();
    }
}
