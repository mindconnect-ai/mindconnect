package ai.mindconnect.agent.management.builder;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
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
 *       service handed out is the runtime's, wrapped to work in that scope ({@link InScope});</li>
 *   <li>{@link #current}: following the calling thread's scope — each call is made in the scope the
 *       scope supplier answers at that moment, and the services are the runtime's as they are, which
 *       read the thread's scope themselves.</li>
 * </ul>
 *
 * The handles either opens are held by the runtime and keep the scope they were opened in.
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
        return new AccessCheckedAgentManagement(inScope(AgentManagement.class, runtime.agentManagement()),
                runtime, this::scope);
    }

    @Override
    public SessionManagement sessionManagement() {
        return new AccessCheckedSessionManagement(inScope(SessionManagement.class, runtime.sessionManagement()),
                runtime, this::scope);
    }

    @Override
    public AccessManagement accessManagement() {
        return new RuntimeAccessManagement(runtime, this::scope);
    }

    @Override
    public OwnToolService ownToolService() {
        return new RuntimeOwnToolService(runtime, this::scope);
    }

    @Override
    public ManagedSessionHandle openSession(SessionSpec sessionSpec) {
        if (sessionSpec.source().isPresent()) {
            throw new IllegalArgumentException("A fork is opened with fork() on the handle of its source, not with openSession");
        }
        Scope scope = scope();
        SessionSpec spec = forUserOf(scope, sessionSpec);
        AccessCheckedSessionManagement.requireUse(runtime, runtime.principalOf(scope), spec.agent());
        return runtime.callIn(scope, () -> runtime.handOut(scope, runtime.sessionManagement().createSession(spec).id()));
    }

    /**
     * {@code spec} as the scope's user opens it: one that names nobody or the program's
     * {@link SessionSpec#LOCAL_USER} becomes the user's; one of another user is refused unless the
     * access policy lets the scope write that user's sessions.
     */
    private SessionSpec forUserOf(Scope scope, SessionSpec spec) {
        if (scope.userIfAny().isEmpty() || scope.user().equals(spec.userId())) {
            return spec;
        }
        if (spec.userId() == null || SessionSpec.LOCAL_USER.equals(spec.userId())) {
            return new SessionSpec(scope.user(), spec.parentId(), spec.agent(), spec.metadata(), spec.source());
        }
        if (runtime.access().allows(runtime.principalOf(scope), AccessAction.WRITE, AccessResource.Session.ofOwner(spec.userId()))) {
            return spec;
        }
        throw new IllegalArgumentException("A session of " + spec.userId().value() + " cannot be opened for "
                + scope.user().value());
    }

    @Override
    public ManagedSessionHandle openSession(String agentName) {
        Scope scope = scope();
        UserId user = user(scope);
        return runtime.callIn(scope, () -> {
            AccessPolicy access = runtime.access();
            AccessPrincipal who = runtime.principalOf(scope);
            // One the scope may not read does not exist for it.
            ManagedAgent agent = runtime.agentManagement().findAgentByName(agentName)
                    .filter(found -> access.allows(who, AccessAction.READ, AccessResource.Agent.of(found.definition().name())))
                    .orElseThrow(() -> new IllegalArgumentException("There is no agent " + agentName));
            AccessCheckedSessionManagement.requireUse(runtime, who, agent.definition());
            SessionManagement management = runtime.sessionManagement();
            SessionId opened = management.createSession(agent.sessionSpec(user)).id();
            return runtime.handOut(scope, opened);
        });
    }

    @Override
    public Optional<ManagedSessionHandle> openExistingSession(SessionId sessionId) {
        Scope scope = scope();
        return runtime.callIn(scope, () -> runtime.sessionService().findSession(sessionId)
                .filter(session -> runtime.reads(scope, session))
                .map(session -> runtime.handOut(scope, session)));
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
}
