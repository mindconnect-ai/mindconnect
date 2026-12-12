package ai.mindconnect.agent.loop.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;

class DirectoryAgentResolverTest {

    @TempDir
    Path dir;

    @Test
    void an_agent_file_gives_name_description_instructions_model_tools_and_sub_agents() throws Exception {
        Files.writeString(dir.resolve("verifier.md"), """
                ---
                description: Checks that a change builds
                tools: bash, file_read
                model: small
                reasoningEffort: low
                agents: [fact-checker]
                maxRounds: 6
                ---
                You verify.
                """);

        AgentDefinition verifier = new DirectoryAgentResolver(dir, AgentSource.PROJECT, ".mindconnect/agents", () -> "default").resolve("Verifier").orElseThrow();

        assertThat(verifier.name()).isEqualTo("verifier");
        assertThat(verifier.description()).isEqualTo("Checks that a change builds");
        assertThat(verifier.instructions()).isEqualTo("You verify.");
        assertThat(verifier.modelSettings().model()).isEqualTo("small");
        assertThat(verifier.modelSettings().reasoningEffort()).isEqualTo("low");
        assertThat(verifier.tools()).containsExactly(ToolBinding.of("bash"), ToolBinding.of("file_read"));
        assertThat(verifier.maxRounds()).isEqualTo(6);
        assertThat(verifier.subAgents()).containsExactly("fact-checker");
        assertThat(verifier.metadata()).containsEntry("tools", "bash, file_read");
        assertThat(verifier.source()).as("where the directory says it comes from").isEqualTo(AgentSource.PROJECT);
        assertThat(verifier.file()).as("as the directory is known").isEqualTo(".mindconnect/agents/verifier.md");
    }

    @Test
    void a_file_without_instructions_is_no_agent_and_a_missing_directory_has_none() throws Exception {
        Files.writeString(dir.resolve("empty.md"), "---\ndescription: nothing\n---\n");
        Files.writeString(dir.resolve("reader.md"), "You read.");

        assertThat(new DirectoryAgentResolver(dir, AgentSource.PROJECT, null, () -> "default").all()).extracting(AgentDefinition::name).containsExactly("reader");
        assertThat(new DirectoryAgentResolver(dir, AgentSource.PROJECT, null, () -> "default").resolve("reader").orElseThrow().maxRounds())
                .isEqualTo(AgentDefinition.DEFAULT_MAX_ROUNDS);
        assertThat(new DirectoryAgentResolver(dir.resolve("nope"), AgentSource.PROJECT, null, () -> "default").all()).isEmpty();
        assertThat(new DirectoryAgentResolver(null, AgentSource.PROJECT, null, () -> "default").all()).isEmpty();
    }

    @Test
    void a_file_without_a_model_runs_on_the_default_and_is_refused_where_there_is_none() throws Exception {
        Files.writeString(dir.resolve("reader.md"), "You read.");

        assertThat(new DirectoryAgentResolver(dir, AgentSource.PROJECT, null, () -> "default").resolve("reader").orElseThrow()
                .modelSettings().model()).isEqualTo("default");
        assertThat(new DirectoryAgentResolver(dir, AgentSource.PROJECT, null, () -> null).all()).isEmpty();
        assertThatThrownBy(() -> DirectoryAgentResolver.parse("reader", "You read.", null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("reader.md names no model");
    }
}
