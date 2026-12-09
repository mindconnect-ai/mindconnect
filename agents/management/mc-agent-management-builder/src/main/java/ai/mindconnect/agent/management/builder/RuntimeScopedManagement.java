package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * The {@link ScopedManagement} a {@link PluginManagementRuntime} hands out: each call is the runtime's
 * own, made in the view's scope, and each service is the runtime's, wrapped to work in that scope
 * ({@link InScope}).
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
        return runtime.callIn(scope, () -> runtime.openSession(sessionSpec));
    }

    @Override
    public ManagedSessionHandle openSession(String agentName) {
        UserId user = user();
        return runtime.callIn(scope, () -> runtime.openSession(user, agentName));
    }

    @Override
    public Optional<ManagedSessionHandle> findManagedSession(SessionId sessionId) {
        return runtime.callIn(scope, () -> runtime.findManagedSession(sessionId));
    }

    @Override
    public List<Session> getSessions() {
        UserId user = user();
        return runtime.callIn(scope, () -> runtime.getSessions(user));
    }

    @Override
    public Subscription listen(SessionListener listener) {
        UserId user = user();
        return runtime.callIn(scope, () -> runtime.listen(user, listener));
    }

    private UserId user() {
        return scope.userIfAny().orElseThrow(() -> new IllegalStateException("The scope " + scope + " has no user"));
    }
}
