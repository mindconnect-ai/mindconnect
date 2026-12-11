package ai.mindconnect.agent.management.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;

/**
 * The agent management as whoever the current work runs for may use it — the user of the thread's scope, or
 * the system where the scope has none — every call asking the installation's {@link AccessGuard} first: an
 * agent it may not {@link AccessAction#READ read} does not exist to it, for a change and a delete too;
 * creating, changing, copying and deleting one needs {@link AccessAction#MANAGE}, by the default rules the
 * namespace's managers', a rename under both names, and refuses with {@link AccessDeniedException} otherwise.
 * A rename or a delete is told to the {@link AccessGrantFollower}, so that the grants on the agent's name go
 * with it. It is the only agent management the registry hands out; the guard is asked at each call, and where
 * none is installed nothing is checked.
 */
final class AccessCheckedAgentManagement implements AgentManagement {

    private final AgentManagement agentManagement;
    private final Supplier<Optional<AccessGuard>> guard;
    private final Supplier<Optional<AccessGrantFollower>> follower;

    AccessCheckedAgentManagement(AgentManagement agentManagement, Supplier<Optional<AccessGuard>> guard,
                                 Supplier<Optional<AccessGrantFollower>> follower) {
        this.agentManagement = agentManagement;
        this.guard = guard;
        this.follower = follower;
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
        manage(agent);
        return agentManagement.create(agent);
    }

    /** A rename needs {@link AccessAction#MANAGE} on the new name as well, asked of the change as it is made. */
    @Override
    public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
        Optional<ManagedAgent> before = readable(id);
        before.ifPresent(this::manage);
        ManagedAgent after = agentManagement.update(id, expectedVersion, stored -> {
            ManagedAgent changed = change.apply(stored);
            if (!resource(changed).equals(resource(stored))) {
                manage(changed);
            }
            return changed;
        });
        before.ifPresent(stored -> follower.get().ifPresent(found -> found.renamed(resource(stored), resource(after))));
        return after;
    }

    @Override
    public ManagedAgent copy(AgentId id) {
        readable(id).ifPresent(this::manage);
        return agentManagement.copy(id);
    }

    /** Nothing happens for an agent the current work may not read, as for one that does not exist. */
    @Override
    public void delete(AgentId id) {
        Optional<ManagedAgent> found = agentManagement.findAgentById(id);
        if (found.isPresent() && !reads(found.get())) {
            return;
        }
        found.ifPresent(this::manage);
        agentManagement.delete(id);
        found.ifPresent(gone -> follower.get().ifPresent(following -> following.deleted(resource(gone))));
    }

    /**
     * The stored agent, where the current work may read it; one that does not exist is the management's to
     * refuse, as it does for everybody.
     *
     * @throws IllegalArgumentException for one it may not read, as the management answers for one that does not exist
     */
    private Optional<ManagedAgent> readable(AgentId id) {
        Optional<ManagedAgent> found = agentManagement.findAgentById(id);
        if (found.isPresent() && !reads(found.get())) {
            throw new IllegalArgumentException("There is no agent " + id.value());
        }
        return found;
    }

    private void manage(ManagedAgent agent) {
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE, resource(agent)));
    }

    private boolean reads(ManagedAgent agent) {
        return guard.get().map(found -> found.allows(AccessAction.READ, resource(agent))).orElse(true);
    }

    private static AccessResource.Agent resource(ManagedAgent agent) {
        return AccessResource.Agent.of(agent.definition().name());
    }
}
