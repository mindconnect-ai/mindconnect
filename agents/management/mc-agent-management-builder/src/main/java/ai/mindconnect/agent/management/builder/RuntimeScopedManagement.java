package ai.mindconnect.agent.management.builder;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * The {@link ScopedManagement} a {@link PluginManagementRuntime} hands out: each call is made in the
 * view's scope on the runtime's services, each service handed out is the runtime's, wrapped to work in
 * that scope ({@link InScope}), and the handles it opens are held by the runtime.
 */
final class RuntimeScopedManagement implements ScopedManagement {

    private final PluginManagementRuntime runtime;
    private final ScopeSupplier scopeSupplier;
    private final Scope scope;

    RuntimeScopedManagement(PluginManagementRuntime runtime, ScopeSupplier scopeSupplier, Scope scope) {
        this.runtime = runtime;
        this.scopeSupplier = scopeSupplier;
        this.scope = scope;
    }

    @Override
    public Scope getScope() {
        return scope;
    }

    @Override
    public AgentManagement agentManagement() {
        return InScope.of(AgentManagement.class, runtime.agentManagement(), scopeSupplier, scope);
    }

    @Override
    public SessionManagement sessionManagement() {
        return InScope.of(SessionManagement.class, runtime.sessionManagement(), scopeSupplier, scope);
    }

    @Override
    public UserToolService userToolService() {
        return InScope.of(UserToolService.class, runtime.userToolService(), scopeSupplier, scope);
    }

    @Override
    public ManagedSessionHandle openSession(SessionSpec sessionSpec) {
        return runtime.callIn(scope, () -> runtime.handOut(scope, runtime.sessionService().open(sessionSpec)));
    }

    @Override
    public ManagedSessionHandle openSession(String agentName) {
        UserId user = user();
        return runtime.callIn(scope, () -> {
            ManagedAgent agent = runtime.agentManagement().findByName(agentName).orElseThrow(() ->
                    new IllegalArgumentException("There is no agent " + agentName));
            SessionId opened = runtime.sessionManagement().openOn(user, agent.id()).id();
            return runtime.handOut(scope, opened);
        });
    }

    @Override
    public Optional<ManagedSessionHandle> findManagedSession(SessionId sessionId) {
        return runtime.callIn(scope, () -> runtime.sessionService().findSession(sessionId)
                .map(session -> runtime.handOut(scope, session)));
    }

    @Override
    public Subscription listen(SessionListener listener) {
        user();
        return runtime.listen(scope, listener);
    }

    private UserId user() {
        return scope.userIfAny().orElseThrow(() -> new IllegalStateException("The scope " + scope + " has no user"));
    }
}
