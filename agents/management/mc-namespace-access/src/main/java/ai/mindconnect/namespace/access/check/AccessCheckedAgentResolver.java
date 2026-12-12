package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;

/**
 * A session's managed agents, only those the session's user may {@link AccessAction#USE use}: a sub-agent runs
 * for the session's user, so what the user may not open a session on, their session's agent may not call
 * either, whoever the turn itself runs for.
 */
final class AccessCheckedAgentResolver implements AgentResolver {

    private final AgentResolver agentResolver;
    private final UserId user;
    private final Supplier<Optional<AccessGuard>> guard;

    /**
     * @param agentResolver the session's managed agents, unchecked
     * @param user          the session's user; {@code null} for the system
     * @param guard         the installation's guard, looked up at each call
     */
    AccessCheckedAgentResolver(AgentResolver agentResolver, UserId user, Supplier<Optional<AccessGuard>> guard) {
        this.agentResolver = agentResolver;
        this.user = user;
        this.guard = guard;
    }

    @Override
    public List<AgentDefinition> all() {
        return agentResolver.all().stream().filter(this::usable).toList();
    }

    @Override
    public Optional<AgentDefinition> resolve(String agentName) {
        return agentResolver.resolve(agentName).filter(this::usable);
    }

    private boolean usable(AgentDefinition agent) {
        return guard.get().map(found -> found.allows(user, AccessAction.USE, AccessResource.Agent.of(agent.name())))
                .orElse(true);
    }
}
