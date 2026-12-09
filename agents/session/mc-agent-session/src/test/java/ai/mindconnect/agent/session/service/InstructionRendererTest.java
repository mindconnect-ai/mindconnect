package ai.mindconnect.agent.session.service;

import java.util.Optional;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.plugin.SessionPlugin;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.PromptVariableProvider;
import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** What every template has with no plugin at all, and what the core counts with when nobody counts better. */
class InstructionRendererTest {

    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("planner")
            .description("Plans.")
            .instructions("You plan.")
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash")))
            .maxRounds(5)
            .build();

    /** The variables a template was rendered with. */
    private final Map<String, Object> seen = new HashMap<>();

    private Map<String, Object> rendered(Session session, List<PromptVariableProvider> providers) {
        new InstructionRenderer((template, variables) -> {
            seen.putAll(variables);
            return template;
        }, () -> providers).render(new AgentContext(session, AGENT, TurnId.of("t1")));
        return seen;
    }

    @Test
    void a_template_can_refer_to_the_agent_the_user_the_session_and_the_tools_without_any_plugin() {
        assertThat(rendered(session(UserId.of("ada")), List.of())).containsEntry("agent_name", "planner")
                .containsEntry("user_id", "ada").containsEntry("session_id", "s1")
                .containsEntry("tools", List.of(Map.of("name", "bash", "description", "")));
    }

    @Test
    void a_session_nobody_owns_has_no_user_id() {
        assertThat(rendered(session(null), List.of())).containsEntry("user_id", null);
    }

    @Test
    void a_provider_adds_to_the_facts_and_may_replace_one() {
        assertThat(rendered(session(UserId.of("ada")), List.of((agent, session) -> Map.of("agent_name", "renamed",
                "mood", "calm")))).containsEntry("agent_name", "renamed").containsEntry("mood", "calm")
                .containsEntry("session_id", "s1");
    }

    @Test
    void the_core_counts_by_estimate_until_a_plugin_counts_better() {
        PluginRegistry registry = new DefaultPluginRegistry().install(new SessionPlugin());

        assertThat(registry.get(TokenCounter.class)).isInstanceOf(EstimatingTokenCounter.class);
    }

    private static Session session(UserId user) {
        return new Session(SessionId.of("s1"), user, Optional.empty(), null, Map.of(), Instant.EPOCH);
    }
}
