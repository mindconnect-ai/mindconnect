package ai.mindconnect.agent.starter.mcp;

import ai.mindconnect.mcp.gateway.service.McpStartPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.AbstractEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class McpStartPolicyTest {

    @Test
    void unset_neither_kind_of_server_starts_with_or_without_sign_in() {
        assertThat(McpStartPolicyReader.read(environment(Map.of())))
                .isEqualTo(new McpStartPolicy(false, false));
        assertThat(McpStartPolicyReader.read(environment(Map.of("mindconnect.auth.enabled", "false"))))
                .isEqualTo(new McpStartPolicy(false, false));
        assertThat(McpStartPolicyReader.read(environment(Map.of("mindconnect.auth.enabled", "true"))))
                .isEqualTo(new McpStartPolicy(false, false));
    }

    @Test
    void each_kind_starts_once_an_operator_allows_it() {
        assertThat(McpStartPolicyReader.read(environment(Map.of("mindconnect.mcp.allow-process", "true"))))
                .isEqualTo(new McpStartPolicy(true, false));
        assertThat(McpStartPolicyReader.read(environment(Map.of("mindconnect.mcp.allow-docker", "true"))))
                .isEqualTo(new McpStartPolicy(false, true));
    }

    /** Only the given properties — not the environment of whoever runs the test. */
    private static Environment environment(Map<String, Object> properties) {
        AbstractEnvironment environment = new AbstractEnvironment() { };
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        return environment;
    }
}
