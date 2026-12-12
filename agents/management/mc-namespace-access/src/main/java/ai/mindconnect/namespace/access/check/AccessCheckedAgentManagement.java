package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;

/**
 * The agent management as whoever the current work runs for may use it — the user of the thread's scope, or
 * the system where the scope has none — every call asking the installation's {@link AccessGuard} first: an
 * agent it may not {@link AccessAction#READ read} does not exist to it; creating, changing, copying and
 * deleting one needs {@link AccessAction#MANAGE}, by the default rules the namespace's managers', and refuses
 * with {@link AccessDeniedException} otherwise. A rename or a delete is told to the guard, so that the grants
 * on the agent's name go with it. The access plugin decorates the registry's agent management with it
 * ({@link AccessCheck}); each write goes through a {@link DefinitionWrite}, which also reports it to the audit.
 */
final class AccessCheckedAgentManagement implements AgentManagement {

    private final AgentManagement agentManagement;
    private final AccessGuard guard;
    private final DefinitionWrite write;

    AccessCheckedAgentManagement(AgentManagement agentManagement, AccessGuard guard) {
        this.agentManagement = agentManagement;
        this.guard = guard;
        this.write = new DefinitionWrite(guard);
    }

    @Override
    public List<ManagedAgent> getAgents() {
        return agentManagement.getAgents().stream().filter(this::reads).toList();
    }

    @Override
    public Optional<ManagedAgent> findAgentById(AgentId id) {
        return agentManagement.findAgentById(id).filter(this::reads);
    }

    @Override
    public Optional<ManagedAgent> findAgentByName(String name) {
        return agentManagement.findAgentByName(name).filter(this::reads);
    }

    @Override
    public ManagedAgent create(ManagedAgent agent) {
        return write.save(Optional.empty(), resource(agent), () -> agentManagement.create(agent));
    }

    @Override
    public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
        return write.update(stored(id), () -> agentManagement.update(id, expectedVersion, change), AccessCheckedAgentManagement::resource);
    }

    @Override
    public ManagedAgent update(AgentId id, UnaryOperator<ManagedAgent> change) {
        return write.update(stored(id), () -> agentManagement.update(id, change), AccessCheckedAgentManagement::resource);
    }

    @Override
    public ManagedAgent copy(AgentId id) {
        return write.copy(stored(id), () -> agentManagement.copy(id), AccessCheckedAgentManagement::resource);
    }

    @Override
    public void delete(AgentId id) {
        write.delete(stored(id), () -> agentManagement.delete(id));
    }

    /** The agent as stored, whoever may read it, for the check. */
    private Optional<AccessResource.Agent> stored(AgentId id) {
        return agentManagement.findAgentById(id).map(AccessCheckedAgentManagement::resource);
    }

    private boolean reads(ManagedAgent agent) {
        return guard.allows(AccessAction.READ, resource(agent));
    }

    private static AccessResource.Agent resource(ManagedAgent agent) {
        return AccessResource.Agent.of(agent.definition().name());
    }
}
