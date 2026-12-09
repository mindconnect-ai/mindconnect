package ai.mindconnect.agent.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.command.CommandRunner.Outcome;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;

/**
 * {@code session open --agent NAME} finds the agent in the project's {@code .mindconnect/agents},
 * then in the home's {@code agents/}, then among the stored agents, then — for {@code assistant} —
 * the built-in one.
 */
@Timeout(60)
class AgentResolutionTest {

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final ScriptedModel model = new ScriptedModel();

    private CommandRunner mc() {
        return CommandRunner.scripted(home, project, model);
    }

    @Test
    void the_projects_agent_wins_over_the_homes_the_homes_over_a_stored_one_and_a_stored_one_over_the_built_in()
            throws IOException {
        Files.createDirectories(project.resolve(".mindconnect/agents"));
        Files.writeString(project.resolve(".mindconnect/agents/reviewer.md"), "You review for the project.");
        Files.createDirectories(home.resolve("agents"));
        Files.writeString(home.resolve("agents/reviewer.md"), "You review from home.");
        Files.writeString(home.resolve("agents/helper.md"), "You help from home.");
        store(AgentDefinition.builder()
                .name("helper")
                .description("Helps.")
                .instructions("You help as stored.")
                .model("any")
                .build(),
                AgentDefinition.builder()
                        .name("keeper")
                        .description("Keeps.")
                        .instructions("You keep as stored.")
                        .model("any")
                        .build());

        assertThat(instructionsOf("reviewer")).startsWith("You review for the project.");
        assertThat(instructionsOf("helper")).startsWith("You help from home.");
        assertThat(instructionsOf("keeper")).startsWith("You keep as stored.");
        assertThat(instructionsOf("assistant")).startsWith("You are a coding assistant");
    }

    @Test
    void a_stored_agent_named_assistant_wins_over_the_built_in_and_session_open_defaults_to_it() {
        store(AgentDefinition.builder()
                .name("assistant")
                .description("Assists.")
                .instructions("You assist as stored.")
                .model("any")
                .build());
        model.answer(TurnMessage.assistant("Done."));

        mc().run("ask", mc().open(), "Hi.");

        assertThat(model.prompts.getLast().instructions()).startsWith("You assist as stored.");
    }

    @Test
    void an_agent_that_is_nowhere_is_not_found() {
        Outcome opened = mc().run("session", "open", "--agent", "nobody");

        assertThat(opened.exitCode()).isEqualTo(4);
        assertThat(opened.err()).contains("There is no agent nobody");
    }

    @Test
    void a_directory_given_with_dir_is_the_sessions_and_its_agents_are_found_there() throws IOException {
        Path other = Files.createDirectories(project.resolve("other"));
        Files.createDirectories(other.resolve(".mindconnect/agents"));
        Files.writeString(other.resolve(".mindconnect/agents/local.md"), "You work in the other directory.");

        Outcome opened = mc().run("--json", "session", "open", "--agent", "local", "--dir", "other");

        assertThat(opened.exitCode()).isZero();
        assertThat(opened.json().get("workingDirectory").asText()).as("as the tools see it, symlinks resolved")
                .isEqualTo(other.toRealPath().toString());
        assertThat(mc().run("session", "open", "--dir", "missing").exitCode()).isEqualTo(2);
    }

    @Test
    void agent_list_and_show_look_where_session_open_looks_and_mark_what_is_shadowed() throws IOException {
        Files.createDirectories(project.resolve(".mindconnect/agents"));
        Files.writeString(project.resolve(".mindconnect/agents/reviewer.md"), "You review for the project.");
        Files.createDirectories(home.resolve("agents"));
        Files.writeString(home.resolve("agents/reviewer.md"), "You review from home.");
        Files.writeString(home.resolve("agents/writer.md"), "---\ndescription: Writes.\n---\nYou write.");
        store(AgentDefinition.builder()
                .name("writer")
                .description("Writes as stored.")
                .instructions("You write as stored.")
                .model("any")
                .build(),
                AgentDefinition.builder()
                        .name("keeper")
                        .description("Keeps.")
                        .instructions("You keep as stored.")
                        .model("any")
                        .build());

        Outcome listed = mc().run("--json", "agent", "list");

        assertThat(listed.exitCode()).isZero();
        assertThat(listed.json().get("agents")).extracting(agent -> agent.get("name").asText() + " "
                        + agent.get("source").asText() + " " + agent.get("shadowed").asBoolean())
                .containsExactly("reviewer project false", "reviewer home true", "writer home false",
                        "keeper stored false", "writer stored true", "assistant built-in false");
        assertThat(mc().run("agent", "list").out()).contains("reviewer  home (shadowed)", "assistant  built-in");
        Outcome writer = mc().run("agent", "show", "writer");
        assertThat(writer.exitCode()).isZero();
        assertThat(writer.out()).contains("agent: writer", "source: home", "You write.");
        assertThat(mc().run("--json", "agent", "show", "keeper").json().get("status").asText()).isEqualTo("active");
        assertThat(mc().run("--json", "agent", "show", "assistant").json().get("tools")).extracting(JsonNode::asText)
                .contains("bash");
        assertThat(mc().run("agent", "show", "nobody").exitCode()).isEqualTo(4);
    }

    @Test
    void agent_list_with_dir_sees_that_directorys_project_agents() throws IOException {
        Path other = Files.createDirectories(project.resolve("other"));
        Files.createDirectories(other.resolve(".mindconnect/agents"));
        Files.writeString(other.resolve(".mindconnect/agents/local.md"), "You work in the other directory.");

        assertThat(mc().run("agent", "list").out()).doesNotContain("local");
        assertThat(mc().run("agent", "list", "--dir", "other").out()).contains("local  project");
        assertThat(mc().run("agent", "show", "local", "--dir", "other").out()).contains("source: project");
        assertThat(mc().run("agent", "list", "--dir", "missing").exitCode()).isEqualTo(2);
    }

    @Test
    void an_edit_of_a_stored_agent_between_two_asks_does_not_reach_the_session() {
        store(AgentDefinition.builder()
                .name("keeper")
                .description("Keeps.")
                .instructions("You keep as stored.")
                .model("any")
                .toolBindings(ToolBinding.allOf("file_read"))
                .maxRounds(10)
                .build());
        String session = mc().open("--agent", "keeper");
        model.answer(TurnMessage.assistant("Kept."), TurnMessage.assistant("Kept again."));
        mc().run("ask", session, "Hi.");
        assertThat(model.prompts.getLast().tools()).extracting(ToolDefinition::name).contains("file_read")
                .doesNotContain("grep");

        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model)
                .dataDirectory(home.resolve("data")).build()) {
            ManagedAgent keeper = runtime.agentManagement().getAgents().getFirst();
            runtime.agentManagement().update(keeper.id(), keeper.version(), stored -> stored.withDefinition(
                    AgentDefinition.builder()
                            .name("keeper")
                            .description("Keeps.")
                            .instructions("You keep as edited.")
                            .model("any")
                            .toolBindings(ToolBinding.allOf("file_read", "grep"))
                            .maxRounds(10)
                            .build()));
        }
        mc().run("ask", session, "Again.");

        assertThat(model.prompts.getLast().instructions()).startsWith("You keep as stored.");
        assertThat(model.prompts.getLast().tools()).extracting(ToolDefinition::name).contains("file_read")
                .doesNotContain("grep");
    }

    @Test
    void an_edit_of_a_homes_agent_file_between_two_asks_is_seen_by_the_second() throws IOException {
        Files.createDirectories(home.resolve("agents"));
        Files.writeString(home.resolve("agents/helper.md"), "---\ntools: file_read\n---\nYou help from home.");
        String session = mc().open("--agent", "helper");
        model.answer(TurnMessage.assistant("Helped."), TurnMessage.assistant("Helped again."));
        mc().run("ask", session, "Hi.");

        Files.writeString(home.resolve("agents/helper.md"), "---\ntools: file_read, grep\n---\nYou help as edited.");
        mc().run("ask", session, "Again.");

        assertThat(model.prompts.getLast().instructions()).startsWith("You help as edited.");
        assertThat(model.prompts.getLast().tools()).extracting(ToolDefinition::name)
                .contains("file_read", "grep");
    }

    @Test
    void an_edit_of_a_projects_agent_file_is_seen_and_a_deleted_file_leaves_the_session_on_its_last_definition()
            throws IOException {
        Files.createDirectories(project.resolve(".mindconnect/agents"));
        Files.writeString(project.resolve(".mindconnect/agents/reviewer.md"), "You review for the project.");
        String session = mc().open("--agent", "reviewer");
        model.answer(TurnMessage.assistant("Reviewed."), TurnMessage.assistant("Reviewed again."),
                TurnMessage.assistant("Still reviewing."));
        mc().run("ask", session, "Hi.");

        Files.writeString(project.resolve(".mindconnect/agents/reviewer.md"), "You review as edited.");
        mc().run("ask", session, "Again.");
        assertThat(model.prompts.getLast().instructions()).startsWith("You review as edited.");

        Files.delete(project.resolve(".mindconnect/agents/reviewer.md"));
        assertThat(mc().run("ask", session, "Still there?").exitCode()).isZero();
        assertThat(model.prompts.getLast().instructions()).startsWith("You review as edited.");
    }

    private String instructionsOf(String agent) {
        model.answer(TurnMessage.assistant("Done."));
        mc().run("ask", mc().open("--agent", agent), "Hi.");
        return model.prompts.getLast().instructions();
    }

    private void store(AgentDefinition... agents) {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model)
                .dataDirectory(home.resolve("data")).build()) {
            for (AgentDefinition agent : agents) {
                runtime.agentManagement().create(ManagedAgent.of(agent));
            }
        }
    }
}
