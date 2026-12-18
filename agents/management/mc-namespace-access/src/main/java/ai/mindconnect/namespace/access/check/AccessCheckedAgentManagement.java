package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.NotFoundException;

/**
 * The agent management as whoever the current work runs for may use it — the user of the thread's scope, or
 * the system where the scope has none — every call asking the installation's {@link AccessGuard} first: an
 * agent it may not {@link AccessAction#READ read} does not exist to it, for a change and a delete too;
 * creating, changing, copying and deleting one needs {@link AccessAction#MANAGE}, by the default rules the
 * namespace's managers', a rename under both names, and refuses with {@link AccessDeniedException} otherwise.
 * A rename or a delete is told to the {@link AccessGrantFollower}, so that the grants on the agent's name go
 * with it. The access plugin decorates the registry's agent management with it ({@link AccessCheck}); each
 * write goes through a {@link DefinitionWrite}, which also reports it to the audit.
 */
final class AccessCheckedAgentManagement implements AgentManagement {

    private final AgentManagement agentManagement;
    private final AccessGuard guard;
    private final DefinitionWrite write;

    AccessCheckedAgentManagement(AgentManagement agentManagement, AccessGuard guard, AccessGrantFollower follower) {
        this.agentManagement = agentManagement;
        this.guard = guard;
        this.write = new DefinitionWrite(guard, follower);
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

    /** A rename needs {@link AccessAction#MANAGE} on the new name as well, asked of the change as it is made. */
    @Override
    public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
        return write.update(readable(id), () -> agentManagement.update(id, expectedVersion, managingRename(change)),
                AccessCheckedAgentManagement::resource);
    }

    /** As {@link #update(AgentId, long, UnaryOperator)}, without the version check. */
    @Override
    public ManagedAgent update(AgentId id, UnaryOperator<ManagedAgent> change) {
        return write.update(readable(id), () -> agentManagement.update(id, managingRename(change)),
                AccessCheckedAgentManagement::resource);
    }

    @Override
    public ManagedAgent copy(AgentId id) {
        return write.copy(readable(id), () -> agentManagement.copy(id), AccessCheckedAgentManagement::resource);
    }

    /** Nothing happens for an agent the current work may not read, as for one that does not exist. */
    @Override
    public void delete(AgentId id) {
        ManagedAgent found = agentManagement.findAgentById(id).filter(this::reads)
                .orElseThrow(() -> NotFoundException.of("Agent", id.value()));
        write.delete(Optional.of(resource(found)), () -> agentManagement.delete(id));
    }

    /**
     * The stored agent, where the current work may read it; one that does not exist is the management's to
     * refuse, as it does for everybody.
     *
     * @throws DomainException NOT_FOUND for one it may not read, as the management answers for one that does not exist
     */
    private Optional<AccessResource.Agent> readable(AgentId id) {
        Optional<ManagedAgent> found = agentManagement.findAgentById(id);
        if (found.isPresent() && !reads(found.get())) {
            throw NotFoundException.of("Agent", id.value());
        }
        return found.map(AccessCheckedAgentManagement::resource);
    }

    private UnaryOperator<ManagedAgent> managingRename(UnaryOperator<ManagedAgent> change) {
        return stored -> {
            ManagedAgent changed = change.apply(stored);
            if (!resource(changed).equals(resource(stored))) {
                write.manage(resource(changed));
            }
            return changed;
        };
    }

    private boolean reads(ManagedAgent agent) {
        return guard.allows(AccessAction.READ, resource(agent));
    }

    private static AccessResource.Agent resource(ManagedAgent agent) {
        return AccessResource.Agent.of(agent.definition().name());
    }
}
