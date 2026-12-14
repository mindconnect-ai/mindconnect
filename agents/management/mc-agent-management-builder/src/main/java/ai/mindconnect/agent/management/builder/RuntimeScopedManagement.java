package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.WorkingDirectoryBrowser;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.OwnToolService;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;

/**
 * The {@link ScopedManagement} a {@link PluginManagementRuntime} hands out, in one of two kinds:
 *
 * <ul>
 *   <li>{@link #in}: fixed to one scope — each call is made in it on the runtime's services, each
 *       service handed out is the registry's, wrapped to work in that scope ({@link InScope});</li>
 *   <li>{@link #current}: following the calling thread's scope — each call is made in the scope the
 *       scope supplier answers at that moment, and the services are the runtime's as they are, which
 *       read the thread's scope themselves.</li>
 * </ul>
 *
 * The handles either opens are held by the runtime and keep the scope they were opened in. Who may do
 * what is not asked here: the registry's services ask the access policy themselves, in the scope a call is
 * made in, so the view binds the scope and nothing more.
 */
final class RuntimeScopedManagement implements ScopedManagement {

    private final PluginManagementRuntime runtime;
    private final ScopeSupplier scopeSupplier;
    /** The scope the view is fixed to; {@code null} for one that follows the thread's. */
    private final Scope fixed;

    private RuntimeScopedManagement(PluginManagementRuntime runtime, ScopeSupplier scopeSupplier, Scope fixed) {
        this.runtime = runtime;
        this.scopeSupplier = scopeSupplier;
        this.fixed = fixed;
    }

    /** A view fixed to {@code scope}, on whatever thread it is called. */
    static RuntimeScopedManagement in(PluginManagementRuntime runtime, ScopeSupplier scopeSupplier, Scope scope) {
        return new RuntimeScopedManagement(runtime, scopeSupplier, scope);
    }

    /** A view in the scope the calling thread carries at each call, as {@code scopeSupplier} answers it. */
    static RuntimeScopedManagement current(PluginManagementRuntime runtime, ScopeSupplier scopeSupplier) {
        return new RuntimeScopedManagement(runtime, scopeSupplier, null);
    }

    @Override
    public Scope scope() {
        return fixed != null ? fixed : scopeSupplier.get();
    }

    @Override
    public AgentManagement agentManagement() {
        return inScope(AgentManagement.class, runtime.agentManagement());
    }

    @Override
    public SessionManagement sessionManagement() {
        return inScope(SessionManagement.class, runtime.sessionManagement());
    }

    @Override
    public AccessManagement accessManagement() {
        return new RuntimeAccessManagement(runtime, this::scope);
    }

    /** The registry's guard, asked in the view's scope; where none is installed, one that allows everything. */
    @Override
    public AccessGuard accessGuard() {
        return inScope(AccessGuard.class, runtime.find(AccessGuard.class).orElseGet(AllowingEverything::new));
    }

    @Override
    public WorkingDirectoryBrowser workingDirectoryBrowser() {
        return new RuntimeWorkingDirectoryBrowser(runtime, this::scope);
    }

    @Override
    public OwnToolService ownToolService() {
        return new RuntimeOwnToolService(runtime, this::scope);
    }

    /**
     * Opens the spec through the session management, which asks the access policy: one that names nobody or
     * the program's {@link SessionSpec#LOCAL_USER} becomes the scope's user's; one of another user is refused
     * unless the scope may write that user's sessions.
     */
    @Override
    public ManagedSessionHandle openSession(SessionSpec spec) {
        if (spec.source().isPresent()) {
            throw new IllegalArgumentException("A fork is opened with fork() on the handle of its source, not with openSession");
        }
        Scope scope = scope();
        return runtime.callIn(scope, () -> runtime.handOut(scope, runtime.sessionManagement().createSession(spec).id()));
    }

    /** One the scope may not read does not exist for it; one it may read but not use opens no session. */
    @Override
    public ManagedSessionHandle openSession(String agentName) {
        Scope scope = scope();
        UserId user = user(scope);
        return runtime.callIn(scope, () -> {
            ManagedAgent agent = runtime.agentManagement().findAgentByName(agentName)
                    .orElseThrow(() -> new IllegalArgumentException("There is no agent " + agentName));
            return runtime.handOut(scope, runtime.sessionManagement().createSession(agent.sessionSpec(user)).id());
        });
    }

    @Override
    public Optional<ManagedSessionHandle> openExistingSession(SessionId sessionId) {
        Scope scope = scope();
        return runtime.callIn(scope, () -> runtime.sessionManagement().findSession(sessionId))
                .map(found -> runtime.handOut(scope, found));
    }

    @Override
    public Subscription listen(SessionListener listener) {
        Scope scope = scope();
        user(scope);
        return runtime.listen(scope, listener);
    }

    /** The runtime's {@code service}: wrapped to work in the fixed scope, as it is where the thread's is followed. */
    private <T> T inScope(Class<T> type, T service) {
        return fixed != null ? InScope.of(type, service, scopeSupplier, fixed) : service;
    }

    private static UserId user(Scope scope) {
        return scope.userIfAny().orElseThrow(() -> new IllegalStateException("The scope " + scope + " has no user"));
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
