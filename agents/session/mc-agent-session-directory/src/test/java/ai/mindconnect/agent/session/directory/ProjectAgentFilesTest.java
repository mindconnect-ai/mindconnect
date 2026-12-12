package ai.mindconnect.agent.session.directory;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A project's agent files may narrow what the calling agent is allowed, and nothing else. */
class ProjectAgentFilesTest {

    private static final ToolBinding BASH = new ToolBinding("bash", false, Map.of("needsApproval", true));
    private static final AgentDefinition CALLER = AgentDefinition.of("coder", "big")
            .withDescription("Codes.")
            .withInstructions("You code.")
            .withToolBindings(List.of(BASH, ToolBinding.of("file_read"), ToolBinding.deferred("read_pdf")))
            .withMaxRounds(12)
            .withMetadata(AgentDefinition.AGENT_ID, "a1")
            .withMetadata("reviewers", List.of("checker"))
            .withSubAgents(List.of("explorer"));

    @TempDir
    Path project;

    private final ProjectAgentFiles files = new ProjectAgentFiles();
    private Session session;

    @BeforeEach
    void a_session_working_in_the_project() throws IOException {
        Files.createDirectories(project.resolve(".mindconnect/agents"));
        session = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), CALLER,
                Map.of(Session.WORKING_DIRECTORY, project.toString()), Instant.EPOCH);
    }

    @Test
    void a_file_with_only_a_body_is_an_agent_named_after_the_file_with_the_callers_tools_model_and_sub_agents()
            throws IOException {
        write("reader.md", "You read.");

        AgentDefinition reader = files.subAgents(CALLER, session).get(0);

        assertThat(reader.name()).isEqualTo("reader");
        assertThat(reader.instructions()).isEqualTo("You read.");
        assertThat(reader.tools()).isEqualTo(CALLER.tools());
        assertThat(reader.modelSettings()).isEqualTo(CALLER.modelSettings());
        assertThat(reader.maxRounds()).isEqualTo(12);
        // The sub-agents are kept in the metadata under the key stored agents have always carried.
        assertThat(reader.metadata()).isEqualTo(
                Map.of(AgentDefinition.AGENT_ID, "a1", "subAgents", List.of("explorer"),
                        SubAgentToolResolver.ORIGIN, "this project"));
        assertThat(reader.source()).isEqualTo(AgentSource.PROJECT);
        assertThat(reader.file()).as("relative to the working directory").isEqualTo(".mindconnect/agents/reader.md");
    }

    @Test
    void tools_are_narrowed_and_never_granted_and_keep_the_callers_binding() throws IOException {
        write("verifier.md", """
                ---
                name: checker
                description: Checks the build
                model: small
                tools:
                  - bash
                  - read_pdf
                  - web_search
                ---
                You verify.""");
        write("quiet.md", "---\ntools: []\n---\nYou think.");
        write("careful.md", "---\ndisallowedTools: bash\n---\nYou read.");

        List<AgentDefinition> agents = files.subAgents(CALLER, session);

        AgentDefinition checker = agents.stream().filter(a -> a.name().equals("checker")).findFirst().orElseThrow();
        assertThat(checker.description()).isEqualTo("Checks the build");
        assertThat(checker.modelSettings().model()).isEqualTo("small");
        // bash with the caller's approval; the deferred tool named by hand is offered outright; no web_search.
        assertThat(checker.tools()).containsExactly(BASH, ToolBinding.of("read_pdf"));
        assertThat(agents.stream().filter(a -> a.name().equals("quiet")).findFirst().orElseThrow().tools()).isEmpty();
        assertThat(agents.stream().filter(a -> a.name().equals("careful")).findFirst().orElseThrow().tools())
                .containsExactly(ToolBinding.of("file_read"), ToolBinding.deferred("read_pdf"));
    }

    @Test
    void a_file_that_names_a_reasoning_effort_keeps_it_and_one_that_names_none_takes_the_callers() throws IOException {
        write("thinker.md", "---\nreasoningEffort: high\n---\nYou think hard.");
        write("reader.md", "You read.");

        List<AgentDefinition> agents = files.subAgents(CALLER, session);

        assertThat(agents.stream().filter(a -> a.name().equals("thinker")).findFirst().orElseThrow()
                .modelSettings().reasoningEffort()).isEqualTo("high");
        assertThat(agents.stream().filter(a -> a.name().equals("reader")).findFirst().orElseThrow()
                .modelSettings().reasoningEffort()).isEqualTo(CALLER.modelSettings().reasoningEffort());
    }

    @Test
    void an_agent_does_not_reach_itself_by_its_callers_list() throws IOException {
        write("explorer.md", "You explore.");

        AgentDefinition explorer = files.subAgents(CALLER, session).get(0);

        assertThat(explorer.subAgents()).isEmpty();
    }

    @Test
    void a_project_without_agents_and_a_session_without_a_directory_bring_none() throws IOException {
        write("empty.md", "---\nname: nothing\n---\n");
        write("notes.txt", "not an agent");

        assertThat(files.subAgents(CALLER, session)).isEmpty();
        assertThat(files.subAgents(CALLER, new Session(SessionId.of("s2"), UserId.of("ada"), Optional.empty(), CALLER, Map.of(),
                Instant.EPOCH))).isEmpty();
    }

    private void write(String name, String content) throws IOException {
        Files.writeString(project.resolve(".mindconnect/agents").resolve(name), content);
    }
}
