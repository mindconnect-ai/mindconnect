package ai.mindconnect.agent.api.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** The server's JSON as the runtime's mapper writes it with the server's customizer: indented, dates as ISO text. */
class ServerJsonTest {

    @Test
    void the_server_writes_indented_json_with_dates_as_iso_text() throws Exception {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.contribute(JsonMapperCustomizer.class, new AgentApplication().jsonMapperCustomizer());
        registry.add(new JacksonPlugin());
        registry.start();

        assertThat(registry.get(ObjectMapper.class).writeValueAsString(Map.of("at", Instant.parse("2026-12-15T10:15:30Z"))))
                .isEqualTo("{\n  \"at\" : \"2026-12-15T10:15:30Z\"\n}");
    }
}
