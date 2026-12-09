package ai.mindconnect.agent.management.builder;

import java.util.function.Consumer;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * The {@link ManagedSessionHandle} a {@link PluginManagementRuntime} hands out: it is given the
 * runtime's services each in the handle's scope ({@link InScope}), so whatever it does runs there.
 */
final class RuntimeSessionHandle extends ManagedSessionHandle {

    private final PluginManagementRuntime runtime;
    private final Scope scope;

    /** @param closed told once the handle is closed: how the runtime lets go of it */
    RuntimeSessionHandle(PluginManagementRuntime runtime, ScopeSupplier scopeSupplier, Scope scope, Session session,
                         Consumer<SessionHandle> closed) {
        super(InScope.of(SessionService.class, runtime.sessionService(), scopeSupplier, scope),
                InScope.of(TurnService.class, runtime.turnService(), scopeSupplier, scope),
                InScope.of(SessionManagement.class, runtime.sessionManagement(), scopeSupplier, scope),
                InScope.of(AgentManagement.class, runtime.agentManagement(), scopeSupplier, scope),
                session, closed);
        this.runtime = runtime;
        this.scope = scope;
    }

    @Override
    public Scope getScope() {
        return scope;
    }

    @Override
    protected ManagedSessionHandle handOut(SessionId sessionId) {
        return runtime.handOut(scope, sessionId);
    }
}
