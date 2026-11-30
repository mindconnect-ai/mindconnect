package ai.mindconnect.agent.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.command.CommandRunner.Outcome;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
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
        store(AgentDefinition.of("helper", "Helps.", "You help as stored."),
                AgentDefinition.of("keeper", "Keeps.", "You keep as stored."));

        assertThat(instructionsOf("reviewer")).startsWith("You review for the project.");
        assertThat(instructionsOf("helper")).startsWith("You help from home.");
        assertThat(instructionsOf("keeper")).startsWith("You keep as stored.");
        assertThat(instructionsOf("assistant")).startsWith("You are a coding assistant");
    }

    @Test
    void a_stored_agent_named_assistant_wins_over_the_built_in_and_session_open_defaults_to_it() {
        store(AgentDefinition.of("assistant", "Assists.", "You assist as stored."));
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
        assertThat(opened.json().get("workingDirectory").asText()).isEqualTo(other.toString());
        assertThat(mc().run("session", "open", "--dir", "missing").exitCode()).isEqualTo(2);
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
