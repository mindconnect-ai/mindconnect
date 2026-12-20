package ai.mindconnect.agent.cli.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

class McpProjectApprovalStoreTest {

    @TempDir
    Path home;
    @TempDir
    Path project;

    private McpProjectApprovalStore store() {
        return new McpProjectApprovalStore(home.resolve("mcp-projects.json"), new ObjectMapper());
    }

    private Path projectFile(String content) throws IOException {
        return Files.writeString(project.resolve("mcp.json"), content);
    }

    @Test
    void a_file_counts_once_it_is_trusted_and_the_trust_outlasts_the_process() throws IOException {
        Path file = projectFile("{\"mcpServers\": {}}");

        assertThat(store().approves(file)).isFalse();
        store().approve(file);

        assertThat(store().approves(file)).isTrue();
    }

    @Test
    void a_trusted_file_that_has_changed_is_not_trusted_any_more() throws IOException {
        Path file = projectFile("{\"mcpServers\": {\"fs\": {\"command\": \"safe\"}}}");
        store().approve(file);

        projectFile("{\"mcpServers\": {\"fs\": {\"command\": \"something-else\"}}}");

        assertThat(store().approves(file)).isFalse();
    }

    @Test
    void trust_in_one_projects_file_says_nothing_about_another_file_of_the_same_content(@TempDir Path other)
            throws IOException {
        Path file = projectFile("{\"mcpServers\": {}}");
        store().approve(file);

        assertThat(store().approves(Files.writeString(other.resolve("mcp.json"), "{\"mcpServers\": {}}"))).isFalse();
    }
}
