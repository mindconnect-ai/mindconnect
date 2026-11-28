package ai.mindconnect.mcp.proxy;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** An endpoint as a string names its headers and env, never their values. */
class McpEndpointSecretTest {

    @Test
    void an_http_endpoint_shows_the_origin_and_the_header_names() {
        McpHttpEndpoint endpoint = new McpHttpEndpoint(URI.create("https://mcp.example.com/mcp?key=s3cret"),
                Map.of("Authorization", "Bearer s3cret"), null, null);

        assertThat(endpoint.toString())
                .startsWith("McpHttpEndpoint[url=https://mcp.example.com, headers={Authorization=***}")
                .doesNotContain("s3cret");
    }

    @Test
    void a_stdio_spawn_shows_the_command_and_the_env_names() {
        McpStdioSpawn spawn = new McpStdioSpawn("npx", List.of("-y", "server"), Map.of("API_KEY", "s3cret"), null, null);

        assertThat(spawn.toString())
                .startsWith("McpStdioSpawn[command=npx, args=[-y, server], env={API_KEY=***}")
                .doesNotContain("s3cret");
    }
}
