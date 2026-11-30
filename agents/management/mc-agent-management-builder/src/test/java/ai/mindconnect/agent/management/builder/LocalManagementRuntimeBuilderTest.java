package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;

/** The local installation reads the files of its home and of the project a session works in. */
@Timeout(20)
class LocalManagementRuntimeBuilderTest {

    private static final AgentDefinition CODER = AgentDefinition.of("coder", "Codes.", "You code.");

    @TempDir
    Path home;
    @TempDir
    Path project;

    @Test
    void a_session_reads_the_homes_instructions_and_skill_and_is_offered_the_projects_agent() throws IOException {
        write(home.resolve("AGENTS.md"), "Answer in haiku.");
        write(home.resolve("skills/commit-message/SKILL.md"), """
                ---
                name: commit-message
                description: How the user writes commit messages
                ---
                Imperative subject line.
                """);
        write(project.resolve(".mindconnect/agents/verifier.md"), "---\ndescription: Checks the build\n---\nYou verify.");
        AnsweringModel model = new AnsweringModel();

        try (ManagementRuntime runtime = new LocalManagementRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionRuntime().sessionService().open(SessionSpec.of(CODER).inDirectory(project));
            runtime.sessionRuntime().ask(session, "Hello?");
        }

        LlmPrompt asked = model.prompts.get(0);
        assertThat(asked.instructions()).contains("Answer in haiku.", "commit-message");
        assertThat(asked.tool()).filteredOn(tool -> tool.name().equals("run_agent")).singleElement()
                .extracting(ToolDefinition::description).asString().contains("verifier");
        assertThat(home.resolve("data")).isDirectory();
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
