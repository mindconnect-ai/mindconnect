package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.DefaultManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.OwnToolService;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.in.SessionWorkspaceManagement;
import ai.mindconnect.agent.management.port.in.WorkingDirectoryBrowser;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * The {@link LocalManagementRuntime} on the registry of a session runtime: its services are what
 * the registry's plugins provide, unwrapped, and act for whoever the scope supplier has bound on the calling
 * thread; {@link #in} hands out a {@link ScopedManagementRuntime} for one fixed scope. A handle opened here
 * acts over such a view for whoever acted at that moment, so it works afterwards on any thread.
 *
 * <p>The runtime holds the listeners on a user's sessions ({@link UserSessionListening}); closing closes
 * them, then the session runtime, whose event hub ends every listener a handle put in place. A runtime fixed
 * to one namespace refuses a view of another.
 */
final class PluginManagementRuntime implements LocalManagementRuntime {

    private final SessionRuntime sessionRuntime;
    private final PluginRegistry registry;
    private final ThreadBoundScopeSupplier scopeSupplier;
    /** The one namespace a runtime fixed to it works in; {@code null} for any. */
    private final Namespace only;
    /** The installation's own namespace, which the start works in where nobody acts. */
    private final Namespace startup;
    private final Set<UserSessionListening> listenings = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();

    PluginManagementRuntime(SessionRuntime sessionRuntime, PluginRegistry registry, ThreadBoundScopeSupplier scopeSupplier,
                            Namespace only, Namespace startup) {
        this.sessionRuntime = sessionRuntime;
        this.registry = registry;
        this.scopeSupplier = scopeSupplier;
        this.only = only;
        this.startup = startup;
    }

    /** In the installation's own namespace, where a strict scope would otherwise refuse the unbound thread. */
    @Override
    public void start() {
        StartupScope.run(scopeSupplier, startup, sessionRuntime::start);
    }

    @Override
    public ScopeSupplier scopeSupplier() {
        return scopeSupplier;
    }

    /** The scope bound to the calling thread, else the home scope. */
    @Override
    public Scope scope() {
        return scopeSupplier.get();
    }

    @Override
    public ManagementRuntime in(Scope scope) {
        requireNamespace(scope);
        return new ScopedManagementRuntime(this, scopeSupplier, scope);
    }

    /** Fails for a namespace a runtime fixed to another cannot work in; any user may act in its own. */
    private void requireNamespace(Scope scope) {
        if (only != null && !only.equals(scope.namespace())) {
            throw new IllegalStateException("This runtime works in the namespace " + only.value()
                    + " alone, not in " + scope);
        }
    }

    @Override
    public SessionManagement sessionManagement() {
        return get(SessionManagement.class);
    }

    @Override
    public TurnService turnService() {
        return get(TurnService.class);
    }

    @Override
    public AgentManagement agentManagement() {
        return get(AgentManagement.class);
    }

    @Override
    public AccessManagement accessManagement() {
        requireOpen();
        return new RuntimeAccessManagement(this, scopeSupplier::get);
    }

    /** The registry's guard; where none is installed, one that allows everything. */
    @Override
    public AccessGuard accessGuard() {
        return find(AccessGuard.class).orElseGet(AllowingEverything::new);
    }

    @Override
    public WorkingDirectoryBrowser workingDirectoryBrowser() {
        requireOpen();
        return new RuntimeWorkingDirectoryBrowser(this, scopeSupplier::get);
    }

    @Override
    public SessionWorkspaceManagement sessionWorkspaceManagement() {
        return get(SessionWorkspaceManagement.class);
    }

    @Override
    public OwnToolService ownToolService() {
        requireOpen();
        return new RuntimeOwnToolService(this, scopeSupplier::get);
    }

    @Override
    public UserToolService userToolService() {
        return get(UserToolService.class);
    }

    @Override
    public NamespaceService namespaceService() {
        return get(NamespaceService.class);
    }

    @Override
    public UserService userService() {
        return get(UserService.class);
    }

    @Override
    public <T> T get(Class<T> type) {
        requireOpen();
        return registry.get(type);
    }

    @Override
    public <T> Optional<T> find(Class<T> type) {
        requireOpen();
        return registry.find(type);
    }

    /** The session runtime underneath, which works in the calling thread's scope; not handed out. */
    SessionRuntime sessionRuntime() {
        return sessionRuntime;
    }

    /** The session service underneath, which the user's listeners hear the sessions' turns through. */
    SessionService sessionService() {
        return get(SessionService.class);
    }

    @Override
    public ManagedSessionHandle openSession(SessionSpec sessionSpec) {
        return openSession(actingNow(), sessionSpec);
    }

    @Override
    public ManagedSessionHandle openSession(AgentId agentId) {
        return openSession(actingNow(), agentId);
    }

    @Override
    public Optional<ManagedSessionHandle> openExistingSession(SessionId sessionId) {
        return openExistingSession(actingNow(), sessionId);
    }

    @Override
    public Subscription listen(SessionListener listener) {
        return listen(scopeSupplier.get(), listener);
    }

    /** A view for whoever acts on the calling thread now: what a handle opened here acts over. */
    private ScopedManagementRuntime actingNow() {
        return new ScopedManagementRuntime(this, scopeSupplier, scopeSupplier.get());
    }

    /** Opens the spec through the session management, which asks the access policy, as {@code over} acts. */
    ManagedSessionHandle openSession(ScopedManagementRuntime over, SessionSpec spec) {
        if (spec.source().isPresent()) {
            throw new IllegalArgumentException("A fork is opened with fork() on the handle of its source, not with openSession");
        }
        return callIn(over.scope(), () -> handOut(over, sessionManagement().createSession(spec).id()));
    }

    /** One the scope may not read does not exist for it; one it may read but not use opens no session. */
    ManagedSessionHandle openSession(ScopedManagementRuntime over, AgentId agentId) {
        UserId user = user(over.scope());
        return callIn(over.scope(), () -> {
            ManagedAgent agent = agentManagement().findAgentById(agentId)
                    .orElseThrow(() -> NotFoundException.of("Agent", agentId.value()));
            return handOut(over, sessionManagement().createSession(agent.sessionSpec(user)).id());
        });
    }

    Optional<ManagedSessionHandle> openExistingSession(ScopedManagementRuntime over, SessionId sessionId) {
        return callIn(over.scope(), () -> sessionManagement().findSession(sessionId)
                .map(found -> handOut(over, found)));
    }

    /** A handle on a session just created, read once through the session management as the scope may read it. */
    private ManagedSessionHandle handOut(ScopedManagementRuntime over, SessionId sessionId) {
        return handOut(over, sessionManagement().findSession(sessionId)
                .orElseThrow(() -> new NotFoundException("There is no session " + sessionId.value())));
    }

    /** A handle on {@code session} over {@code over}; the listeners of its user hear it from its first turn on. */
    private ManagedSessionHandle handOut(ScopedManagementRuntime over, ManagedSession session) {
        requireOpen();
        listenings.forEach(listening -> listening.opened(over.scope(), session));
        return new DefaultManagedSessionHandle(over, session.id());
    }

    /**
     * Hears every session of {@code where}'s user in its namespace until the subscription or the
     * runtime is closed ({@link UserSessionListening}).
     *
     * @throws IllegalStateException if {@code where} has no user
     */
    Subscription listen(Scope where, SessionListener listener) {
        user(where);
        requireOpen();
        UserSessionListening listening = new UserSessionListening(this, scopeSupplier, where, listener, listenings::remove);
        listenings.add(listening);
        if (closed.get()) {
            listening.close();      // closed meanwhile: close() may have missed it
            requireOpen();
        }
        return listening.start();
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

    /** Runs {@code body} in {@code where}, bound to the calling thread; fails once the runtime is closed. */
    <T> T callIn(Scope where, Supplier<T> body) {
        requireOpen();
        try {
            return scopeSupplier.callIn(where, body::get);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("The management runtime is closed");
        }
    }

    private static UserId user(Scope scope) {
        return scope.userIfAny().orElseThrow(() -> new IllegalStateException("The scope " + scope + " has no user"));
    }

    @Override
    public void close() {
        if (closed.getAndSet(true)) {
            return;
        }
        List.copyOf(listenings).forEach(UserSessionListening::close);
        sessionRuntime.close();
    }

    /** What a runtime without an access plugin checks: nothing. */
    private static final class AllowingEverything implements AccessGuard {

        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return true;
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return true;
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
        }
    }
}
