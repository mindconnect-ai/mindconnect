package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.scope.Scope;

/**
 * The agent management as the principal of a scope may use it, every call asking the installation's access
 * policy first: an agent it may not {@link AccessAction#READ read} does not exist to it; creating, changing,
 * copying and deleting one needs {@link AccessAction#MANAGE}, by the default rules the namespace's managers',
 * and refuses with {@link AccessDeniedException} otherwise. The scope is asked at each call.
 */
final class AccessCheckedAgentManagement implements AgentManagement {

    private final AgentManagement agentManagement;
    private final PluginManagementRuntime runtime;
    private final Supplier<Scope> scope;

    AccessCheckedAgentManagement(AgentManagement agentManagement, PluginManagementRuntime runtime,
                                 Supplier<Scope> scope) {
        this.agentManagement = agentManagement;
        this.runtime = runtime;
        this.scope = scope;
    }

    @Override
    public List<ManagedAgent> getAgents() {
        AccessPrincipal who = principal();
        return agentManagement.getAgents().stream().filter(agent -> allows(who, AccessAction.READ, agent)).toList();
    }

    @Override
    public Optional<ManagedAgent> findAgentById(AgentId id) {
        AccessPrincipal who = principal();
        return agentManagement.findAgentById(id).filter(agent -> allows(who, AccessAction.READ, agent));
    }

    @Override
    public Optional<ManagedAgent> findAgentByName(String name) {
        AccessPrincipal who = principal();
        return agentManagement.findAgentByName(name).filter(agent -> allows(who, AccessAction.READ, agent));
    }

    @Override
    public ManagedAgent create(ManagedAgent agent) {
        runtime.access().require(principal(), AccessAction.MANAGE, resource(agent));
        return agentManagement.create(agent);
    }

    @Override
    public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
        manage(id);
        return agentManagement.update(id, expectedVersion, change);
    }

    @Override
    public ManagedAgent copy(AgentId id) {
        manage(id);
        return agentManagement.copy(id);
    }

    @Override
    public void delete(AgentId id) {
        manage(id);
        agentManagement.delete(id);
    }

    /** One that does not exist is the management's to refuse, as it does for everybody. */
    private void manage(AgentId id) {
        AccessPrincipal who = principal();
        agentManagement.findAgentById(id).ifPresent(agent -> runtime.access().require(who, AccessAction.MANAGE, resource(agent)));
    }

    private boolean allows(AccessPrincipal who, AccessAction action, ManagedAgent agent) {
        return runtime.access().allows(who, action, resource(agent));
    }

    private AccessPrincipal principal() {
        return runtime.principalOf(scope.get());
    }

    private static AccessResource.Agent resource(ManagedAgent agent) {
        return AccessResource.Agent.of(agent.definition().name());
    }
}
