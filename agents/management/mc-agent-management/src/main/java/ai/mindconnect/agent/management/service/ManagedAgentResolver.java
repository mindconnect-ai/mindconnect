package ai.mindconnect.agent.management.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;

/**
 * The managed agents as the runtime finds them by name: how an agent that
 * names another as a sub-agent gets it. Only an active one — a draft is not
 * called by anybody, and neither is one that was put out of use — and only one
 * the session's user may {@link AccessAction#USE use}: a sub-agent runs for the
 * session's user, so what the user may not open a session on, their session's
 * agent may not call either, whoever the turn itself runs for. Where no
 * {@link AccessGuard} is installed, every active agent is called.
 */
public final class ManagedAgentResolver implements AgentResolver {

    private final AgentManagement agentManagement;
    private final UserId user;
    private final Supplier<Optional<AccessGuard>> guard;

    /**
     * @param agentManagement the agents themselves, unchecked: the session's user is asked here
     * @param user            the session's user; {@code null} for the system
     * @param guard           the installation's guard, looked up at each call
     */
    public ManagedAgentResolver(AgentManagement agentManagement, UserId user, Supplier<Optional<AccessGuard>> guard) {
        this.agentManagement = agentManagement;
        this.user = user;
        this.guard = guard;
    }

    @Override
    public List<AgentDefinition> all() {
        return agentManagement.getAgents().stream()
                .filter(agent -> agent.status() == ManagedAgent.Status.ACTIVE)
                .map(ManagedAgent::definition)
                .filter(this::usable)
                .toList();
    }

    @Override
    public Optional<AgentDefinition> resolve(String agentName) {
        return agentManagement.findAgentByName(agentName)
                .filter(agent -> agent.status() == ManagedAgent.Status.ACTIVE)
                .map(ManagedAgent::definition)
                .filter(this::usable);
    }

    private boolean usable(AgentDefinition agent) {
        return guard.get().map(found -> found.allows(user, AccessAction.USE, AccessResource.Agent.of(agent.name())))
                .orElse(true);
    }
}
