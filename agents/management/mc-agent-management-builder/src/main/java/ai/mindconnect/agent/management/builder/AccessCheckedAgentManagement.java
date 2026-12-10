package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.Principal;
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
    private final AccessCheck check;
    private final Supplier<Scope> scope;

    AccessCheckedAgentManagement(AgentManagement agentManagement, AccessCheck check, Supplier<Scope> scope) {
        this.agentManagement = agentManagement;
        this.check = check;
        this.scope = scope;
    }

    @Override
    public List<ManagedAgent> getAgents() {
        Principal who = principal();
        return agentManagement.getAgents().stream().filter(agent -> allows(who, AccessAction.READ, agent)).toList();
    }

    @Override
    public Optional<ManagedAgent> findAgentById(AgentId id) {
        Principal who = principal();
        return agentManagement.findAgentById(id).filter(agent -> allows(who, AccessAction.READ, agent));
    }

    @Override
    public Optional<ManagedAgent> findAgentByName(String name) {
        Principal who = principal();
        return agentManagement.findAgentByName(name).filter(agent -> allows(who, AccessAction.READ, agent));
    }

    @Override
    public ManagedAgent create(ManagedAgent agent) {
        check.require(principal(), AccessAction.MANAGE, resource(agent));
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
        Principal who = principal();
        agentManagement.findAgentById(id).ifPresent(agent -> check.require(who, AccessAction.MANAGE, resource(agent)));
    }

    private boolean allows(Principal who, AccessAction action, ManagedAgent agent) {
        return check.allows(who, action, resource(agent));
    }

    private Principal principal() {
        return check.principalOf(scope.get());
    }

    private static AccessResource.Agent resource(ManagedAgent agent) {
        return AccessResource.Agent.of(agent.definition().name());
    }
}
