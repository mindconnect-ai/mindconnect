package ai.mindconnect.namespace.access.check;


import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.service.ActiveAgentResolver;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import org.junit.jupiter.api.Test;

import static ai.mindconnect.namespace.access.check.RuleGuard.OWNER;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * A session's agent calls only the sub-agents the session's user may use — whoever the turn itself runs for,
 * the system included: what the user may not open a session on, their session's agent may not call either.
 */
class AccessCheckedAgentResolverTest {

    private final ScopeSupplier scope = ScopeSupplier.withHome(new Namespace("test"));
    private final AgentManagement agents = new RepositoryAgentManagement(new InMemoryAgentRepository(scope));

    private AgentResolver forSessionOf(UserId user) {
        return new AccessCheckedAgentResolver(new ActiveAgentResolver(agents), user,
                new RuleGuard(scope));
    }

    private void stored(String name) {
        agents.create(ManagedAgent.of(AgentDefinition.of(name, "any").withDescription("An agent.").withInstructions("Work.")));
    }

    @Test
    void a_sub_agent_the_sessions_user_may_not_use_is_not_offered_and_not_found_though_the_turn_runs_as_the_system() {
        stored("helper");
        stored(RuleGuard.VAULT);

        AgentResolver bens = forSessionOf(UserId.of("ben"));
        assertThat(bens.all()).extracting(AgentDefinition::name).containsExactly("helper");
        assertThat(bens.resolve(RuleGuard.VAULT)).isEmpty();
        assertThat(bens.resolve("helper")).isPresent();

        AgentResolver adas = forSessionOf(OWNER);
        assertThat(adas.all()).extracting(AgentDefinition::name).containsExactlyInAnyOrder("helper", RuleGuard.VAULT);
        assertThat(adas.resolve(RuleGuard.VAULT)).isPresent();
    }
}
