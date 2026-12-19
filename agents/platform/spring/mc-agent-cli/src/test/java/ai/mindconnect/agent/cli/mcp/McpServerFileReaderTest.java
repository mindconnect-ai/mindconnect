package ai.mindconnect.agent.cli.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class McpServerFileReaderTest {

    @TempDir
    Path dir;

    private final McpServerFileReader reader = new McpServerFileReader(new ObjectMapper(),
            name -> name.equals("GITHUB_TOKEN") ? "secret" : null);

    private List<McpServerRegistration> read(String json) throws IOException {
        Path file = dir.resolve("mcp.json");
        Files.writeString(file, json);
        return reader.read(file);
    }

    @Test
    void a_command_and_a_url_become_a_process_and_an_http_server_named_as_in_the_file() throws IOException {
        List<McpServerRegistration> servers = read("""
                {"mcpServers": {
                  "fs": {"command": "npx", "args": ["-y", "@modelcontextprotocol/server-filesystem", "/tmp"], "env": {"A": "b"}},
                  "github": {"url": "https://api.example.com/mcp", "headers": {"Authorization": "Bearer ${GITHUB_TOKEN}"}}
                }}""");

        assertThat(servers).extracting(server -> server.id().value()).containsExactly("fs", "github");
        assertThat(servers).allSatisfy(server -> {
            assertThat(server.toolNamePrefix()).isEqualTo(server.id().value());
            assertThat(server.description()).isEqualTo(McpServerFileReader.FROM_FILE);
        });
        assertThat(servers.get(0).target()).isEqualTo(new McpTarget.Process(
                List.of("npx", "-y", "@modelcontextprotocol/server-filesystem", "/tmp"), Map.of("A", "b")));
        assertThat(servers.get(1).target()).isEqualTo(new McpTarget.Http(
                URI.create("https://api.example.com/mcp"), Map.of("Authorization", "Bearer secret")));
    }

    @Test
    void no_file_names_no_server() throws IOException {
        assertThat(reader.read(dir.resolve("missing.json"))).isEmpty();
    }

    @Test
    void a_variable_that_is_not_set_is_named_with_its_server() {
        assertThatThrownBy(() -> read("{\"mcpServers\": {\"x\": {\"command\": \"run\", \"env\": {\"T\": \"${NOT_SET}\"}}}}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("server 'x'").hasMessageContaining("NOT_SET");
    }

    @Test
    void a_server_with_neither_command_nor_url_is_refused_by_name() {
        assertThatThrownBy(() -> read("{\"mcpServers\": {\"y\": {\"args\": [\"a\"]}}}"))
                .hasMessageContaining("server 'y'").hasMessageContaining("command");
    }
}
