package ai.mindconnect.mcp.gateway.domain;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A target as a string names its headers and env, never their values — a token sits there. */
class McpTargetSecretTest {

    @Test
    void an_http_target_shows_the_header_names_and_hides_values_query_and_user_info() {
        McpTarget.Http http = new McpTarget.Http(URI.create("https://me:pw@mcp.example.com:8443/mcp?key=s3cret"),
                Map.of("Authorization", "Bearer s3cret"));

        assertThat(http.toString())
                .isEqualTo("Http[url=https://mcp.example.com:8443/mcp?***, headers={Authorization=***}]")
                .doesNotContain("s3cret").doesNotContain("pw");
    }

    @Test
    void a_process_target_shows_the_command_and_hides_env_values() {
        McpTarget.Process process = new McpTarget.Process(List.of("npx", "-y", "server"), Map.of("API_KEY", "s3cret"));

        assertThat(process.toString()).isEqualTo("Process[command=[npx, -y, server], env={API_KEY=***}]");
    }

    @Test
    void a_docker_target_hides_env_values() {
        McpTarget.Docker docker = new McpTarget.Docker("mcp/gmail:latest", List.of(),
                Map.of("TOKEN", "s3cret"), List.of(), List.of());

        assertThat(docker.toString()).contains("image=mcp/gmail:latest", "env={TOKEN=***}").doesNotContain("s3cret");
    }

    @Test
    void a_registration_shows_its_target_masked() {
        McpServerRegistration registration = new McpServerRegistration(McpServerId.of("docs"), "Docs", null, true,
                "docs", new McpTarget.Http(URI.create("https://mcp.example.com/mcp"), Map.of("Authorization", "Bearer s3cret")),
                null);

        assertThat(registration.toString()).contains("headers={Authorization=***}").doesNotContain("s3cret");
    }
}
