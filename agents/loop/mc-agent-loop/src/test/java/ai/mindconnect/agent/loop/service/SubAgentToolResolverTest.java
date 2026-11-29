package ai.mindconnect.agent.loop.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.AgentResolver;

class SubAgentToolResolverTest {

    private static final AgentDefinition RESEARCHER = new AgentDefinition("researcher", "Looks things up.",
            "You research.", ModelSettings.NONE, List.of(), 5, Map.of());

    private final SubAgentToolResolver tools = new SubAgentToolResolver(AgentResolver.of(RESEARCHER));

    @Test
    void run_agent_hands_the_task_to_the_agent_by_name_and_names_who_there_is() {
        assertThat(tools.toolDefinitions()).extracting(ToolDefinition::name).containsExactly("run_agent", "run_agents", "list_agents");
        assertThat(tools.toolDefinitions().get(0).description()).endsWith("Available to you: researcher.");
        assertThat(execute("run_agent", Map.of("name", "Researcher", "message", "Find it.")))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "Find it.")));
    }

    @Test
    void a_task_for_an_agent_there_is_not_is_refused_with_who_there_is() {
        assertThat(execute("run_agent", Map.of("name", "lead", "message", "Lead.")))
                .isEqualTo(ToolOutput.failed(
                        "Error: there is no agent named lead you can call. Available to you: researcher"));
    }

    @Test
    void run_agents_hands_out_every_task_or_none() {
        assertThat(execute("run_agents", Map.of("tasks", List.of(
                Map.of("name", "researcher", "message", "One."), Map.of("name", "researcher", "message", "Two.")))))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "One."), new AgentTask("researcher", "Two.")));
        assertThat(execute("run_agents", Map.of("tasks", List.of(
                Map.of("name", "researcher", "message", "One."), Map.of("name", "lead", "message", "Two.")))))
                .isInstanceOfSatisfying(ToolOutput.Completed.class, completed -> assertThat(completed.failed()).isTrue());
    }

    @Test
    void list_agents_names_each_with_what_it_is_for_and_without_agents_nothing_is_offered() {
        assertThat(execute("list_agents", Map.of())).isEqualTo(ToolOutput.ok("- researcher: Looks things up."));
        assertThat(new SubAgentToolResolver(AgentResolver.of()).toolDefinitions()).isEmpty();
    }

    private ToolOutput execute(String tool, Map<String, Object> arguments) {
        return tools.resolve(tool).orElseThrow().execute(new ToolCall("c1", tool, arguments));
    }
}
