package ai.mindconnect.agent.session.directory;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DirectoryPromptPluginTest {

    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("coder")
            .description("Codes.")
            .instructions("You code.")
            .model("any")
            .maxRounds(5)
            .build();

    @TempDir
    Path home;
    @TempDir
    Path project;

    @Test
    void the_instructions_name_the_directory_then_the_users_then_the_projects_file() throws IOException {
        Files.writeString(home.resolve("AGENTS.md"), "Answer in German.");
        Files.writeString(project.resolve("AGENTS.md"), "Build with Maven.");

        String instructions = instructions(Map.of(Session.WORKING_DIRECTORY, project.toString(),
                Session.ADDITIONAL_DIRECTORIES, List.of("/data/shared")));

        assertThat(instructions).startsWith("You code.\n\n## Working directory\nYou are working in `" + project + "`.")
                .contains("by absolute path:\n- `/data/shared`");
        assertThat(instructions.indexOf("## Working directory"))
                .isLessThan(instructions.indexOf("## User instructions"));
        assertThat(instructions.indexOf("Answer in German."))
                .isLessThan(instructions.indexOf("## Project instructions"));
        assertThat(instructions).endsWith("Build with Maven.");
    }

    @Test
    void a_session_that_works_nowhere_and_a_user_without_a_file_add_nothing() {
        assertThat(instructions(Map.of())).isEqualTo("You code.");
    }

    private String instructions(Map<String, Object> metadata) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.set(DirectoryPromptPlugin.USER_INSTRUCTIONS, home.toString());
        registry.install(new DirectoryPromptPlugin());
        Session session = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null, metadata, Instant.EPOCH);
        return registry.run(SessionHook.INSTRUCTIONS, new AgentContext(session, AGENT, TurnId.of("t1")),
                ignored -> "You code.");
    }
}
