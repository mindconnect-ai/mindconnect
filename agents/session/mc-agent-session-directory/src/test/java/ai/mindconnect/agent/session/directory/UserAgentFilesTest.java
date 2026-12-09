package ai.mindconnect.agent.session.directory;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.session.domain.Session;

/** The user's own agents are there in every session, with no tool the caller lacks. */
class UserAgentFilesTest {

    private static final AgentDefinition CALLER = AgentDefinition.builder()
            .name("coder")
            .description("Codes.")
            .instructions("You code.")
            .model("big")
            .toolBindings(List.of(ToolBinding.of("file_read")))
            .maxRounds(12)
            .build();

    @TempDir
    Path agents;

    @Test
    void a_home_agent_is_found_without_a_working_directory_and_its_tools_are_narrowed() throws IOException {
        Files.writeString(agents.resolve("helper.md"), "---\ntools: file_read, bash\n---\nYou help.");
        Session session = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), CALLER, Map.of(), Instant.EPOCH);

        AgentDefinition helper = new UserAgentFiles(agents).subAgents(CALLER, session).get(0);

        assertThat(helper.name()).isEqualTo("helper");
        assertThat(helper.tools()).containsExactly(ToolBinding.of("file_read"));
        assertThat(helper.metadata()).containsEntry(SubAgentToolResolver.ORIGIN, "the user's home");
    }

    @Test
    void a_missing_directory_brings_none() {
        Session session = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), CALLER, Map.of(), Instant.EPOCH);

        assertThat(new UserAgentFiles(agents.resolve("missing")).subAgents(CALLER, session)).isEmpty();
    }
}
