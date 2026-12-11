package ai.mindconnect.agent.management.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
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
 * on the agent's name go with it. It is the only agent management the registry hands out; the guard is asked
 * at each call, and where none is installed nothing is checked.
 */
final class AccessCheckedAgentManagement implements AgentManagement {

    private final AgentManagement agentManagement;
    private final Supplier<Optional<AccessGuard>> guard;

    AccessCheckedAgentManagement(AgentManagement agentManagement, Supplier<Optional<AccessGuard>> guard) {
        this.agentManagement = agentManagement;
        this.guard = guard;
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

    @Override
    public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
        return checked(id, () -> agentManagement.update(id, expectedVersion, change));
    }

    @Override
    public ManagedAgent update(AgentId id, UnaryOperator<ManagedAgent> change) {
        return checked(id, () -> agentManagement.update(id, change));
    }

    /** The change once the agent may be managed; a rename takes the grants on its name along. */
    private ManagedAgent checked(AgentId id, Supplier<ManagedAgent> change) {
        Optional<ManagedAgent> before = agentManagement.findAgentById(id);
        before.ifPresent(this::manage);
        ManagedAgent after = change.get();
        before.ifPresent(stored -> guard.get().ifPresent(found -> found.renamed(resource(stored), resource(after))));
        return after;
    }

    @Override
    public ManagedAgent copy(AgentId id) {
        manage(id);
        return agentManagement.copy(id);
    }

    @Override
    public void delete(AgentId id) {
        Optional<ManagedAgent> before = agentManagement.findAgentById(id);
        before.ifPresent(this::manage);
        agentManagement.delete(id);
        before.ifPresent(gone -> guard.get().ifPresent(found -> found.deleted(resource(gone))));
    }

    /** One that does not exist is the management's to refuse, as it does for everybody. */
    private void manage(AgentId id) {
        agentManagement.findAgentById(id).ifPresent(this::manage);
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
