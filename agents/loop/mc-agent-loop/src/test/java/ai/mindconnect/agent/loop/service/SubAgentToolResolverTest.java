package ai.mindconnect.agent.loop.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.AgentResolver;

class SubAgentToolResolverTest {

    private static final AgentDefinition RESEARCHER = AgentDefinition.builder()
            .name("researcher")
            .description("Looks things up.")
            .instructions("You research.")
            .model("any")
            .maxRounds(5)
            .build();

    private final SubAgentToolResolver tools = new SubAgentToolResolver(AgentResolver.of(RESEARCHER), false);
    private final SubAgentToolResolver inSessions = new SubAgentToolResolver(AgentResolver.of(RESEARCHER), true);

    @Test
    void run_agent_hands_the_task_to_the_agent_by_name_and_names_who_there_is() {
        assertThat(tools.toolDefinitions()).extracting(ToolDefinition::name).containsExactly("run_agent", "run_agents", "list_agents");
        assertThat(tools.toolDefinitions().get(0).description()).endsWith("Available to you: researcher.");
        assertThat(execute("run_agent", Map.of("name", "Researcher", "message", "Find it.")))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "Find it.", null, false, false)));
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
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "One.", null, false, false), new AgentTask("researcher", "Two.", null, false, false)));
        assertThat(execute("run_agents", Map.of("tasks", List.of(
                Map.of("name", "researcher", "message", "One."), Map.of("name", "lead", "message", "Two.")))))
                .isInstanceOfSatisfying(ToolOutput.Completed.class, completed -> assertThat(completed.failed()).isTrue());
    }

    @Test
    void list_agents_names_each_with_what_it_is_for_and_without_agents_nothing_is_offered() {
        assertThat(execute("list_agents", Map.of())).isEqualTo(ToolOutput.ok("- researcher: Looks things up."));
        assertThat(new SubAgentToolResolver(AgentResolver.of(), true).toolDefinitions()).isEmpty();
    }

    @Test
    void in_a_loop_the_tools_name_no_session_and_refuse_one() {
        assertThat(sessionParameter(tools, 0)).isNull();
        assertThat(taskSessionParameter(tools)).isNull();
        assertThat(tools.toolDefinitions()).extracting(ToolDefinition::description)
                .noneMatch(description -> description.contains("send_to_agent"));
        assertThat(execute("run_agent", Map.of("name", "researcher", "message", "Find it.", "session", "r")))
                .isEqualTo(ToolOutput.failed("Error: sub-agents keep no sessions here, so \"session\" names "
                        + "nothing; leave it out"));
        assertThat(execute("run_agents", Map.of("tasks", List.of(
                Map.of("name", "researcher", "message", "One.", "session", "r")))))
                .isInstanceOfSatisfying(ToolOutput.Completed.class, completed -> assertThat(completed.failed()).isTrue());
    }

    @Test
    void in_sessions_a_task_may_name_its_session_and_the_descriptions_point_to_send_to_agent() {
        assertThat(sessionParameter(inSessions, 0)).isNotNull();
        assertThat(taskSessionParameter(inSessions)).isNotNull();
        assertThat(inSessions.toolDefinitions().get(0).description())
                .contains("[sub-agent session <name>]", "send_to_agent").endsWith("Available to you: researcher.");
        assertThat(inSessions.toolDefinitions().get(1).description()).contains("send_to_agent");
        assertThat(execute(inSessions, "run_agent", Map.of("name", "researcher", "message", "Find it.",
                "session", " researcher-a ")))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "Find it.", "researcher-a", false, false)));
        // A blank name is no name: one is made up for it.
        assertThat(execute(inSessions, "run_agent", Map.of("name", "researcher", "message", "Find it.", "session", "")))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "Find it.", null, false, false)));
        assertThat(execute(inSessions, "run_agents", Map.of("tasks", List.of(
                Map.of("name", "researcher", "message", "One.", "session", "a"),
                Map.of("name", "researcher", "message", "Two.")))))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "One.", "a", false, false),
                        new AgentTask("researcher", "Two.", null, false, false)));
    }

    @Test
    void in_a_loop_run_agent_offers_no_background_and_refuses_it() {
        assertThat(parameter(tools, 0, "background")).isNull();
        assertThat(tools.toolDefinitions().get(0).description()).doesNotContain("background");
        assertThat(execute("run_agent", Map.of("name", "researcher", "message", "Find it.", "background", true)))
                .isEqualTo(ToolOutput.failed("Error: sub-agents keep no sessions here, so none can work in the "
                        + "\"background\" while you go on; leave it out"));
        // Not asking for it is the same as leaving it out.
        assertThat(execute("run_agent", Map.of("name", "researcher", "message", "Find it.", "background", false)))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "Find it.", null, false, false)));
    }

    @Test
    void in_sessions_run_agent_may_go_on_in_the_background_and_run_agents_may_not() {
        assertThat(parameter(inSessions, 0, "background")).isNotNull();
        assertThat(inSessions.toolDefinitions().get(0).description()).contains("\"background\": true",
                "Cancelling your turn does not stop");
        assertThat(execute(inSessions, "run_agent", Map.of("name", "researcher", "message", "Find it.",
                "background", true)))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "Find it.", null, false, true)));
        assertThat(execute(inSessions, "run_agent", Map.of("name", "researcher", "message", "Find it.",
                "background", "true")))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "Find it.", null, false, true)));
        assertThat(execute(inSessions, "run_agents", Map.of("tasks", List.of(
                Map.of("name", "researcher", "message", "One.", "background", true)))))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "One.", null, false, false)));
    }

    private ToolOutput execute(String tool, Map<String, Object> arguments) {
        return execute(tools, tool, arguments);
    }

    private static ToolOutput execute(SubAgentToolResolver resolver, String tool, Map<String, Object> arguments) {
        return resolver.resolve(tool).orElseThrow().execute(ToolCall.of("c1", tool, arguments));
    }

    private static Object sessionParameter(SubAgentToolResolver resolver, int tool) {
        return parameter(resolver, tool, "session");
    }

    private static Object parameter(SubAgentToolResolver resolver, int tool, String name) {
        return ((Map<?, ?>) resolver.toolDefinitions().get(tool).parametersSchema().get("properties")).get(name);
    }

    private static Object taskSessionParameter(SubAgentToolResolver resolver) {
        Map<?, ?> tasks = (Map<?, ?>) ((Map<?, ?>) resolver.toolDefinitions().get(1).parametersSchema()
                .get("properties")).get("tasks");
        return ((Map<?, ?>) ((Map<?, ?>) tasks.get("items")).get("properties")).get("session");
    }
}
