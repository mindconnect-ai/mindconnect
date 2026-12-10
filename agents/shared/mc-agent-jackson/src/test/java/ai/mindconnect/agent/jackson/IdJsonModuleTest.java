package ai.mindconnect.agent.jackson;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerInfo;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import org.junit.jupiter.api.Test;

/**
 * The module as a mapper of a runtime gets it: contributed by IdJsonPlugin.
 * How each id stands in JSON is held by the format tests of
 * mc-agent-management; this checks that the module is what makes it so.
 */
class IdJsonModuleTest {

    private final ObjectMapper json = runtime().get(JsonMapperFactory.class).create();

    /** The factory as a runtime has it: from the modules its plugins contribute. */
    private static PluginRegistry runtime() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.install(new JacksonPlugin());
        registry.install(new IdJsonPlugin());
        registry.start();
        return registry;
    }

    record Holder(SessionId session, AgentId agent, UserId user) { }

    /** Moved here from mc-agent-domain's EntityIdTest, unchanged but for the mapper: the ids carry no Jackson now. */
    @Test
    void inJsonAnIdIsItsValue() throws Exception {
        ObjectMapper mapper = json;
        Holder holder = new Holder(SessionId.of("s-1"), AgentId.of("web-researcher"), UserId.of("David"));

        String json = mapper.writeValueAsString(holder);

        assertThat(json).isEqualTo("{\"session\":\"s-1\",\"agent\":\"web-researcher\",\"user\":\"David\"}");
        assertThat(mapper.readValue(json, Holder.class)).isEqualTo(holder);
    }

    @Test
    void a_mapper_of_the_runtimes_factory_has_the_module() {
        assertThat(json.getRegisteredModuleIds()).contains("mindconnect-ids");
    }

    @Test
    void an_id_is_its_plain_value_also_as_a_key() throws Exception {
        assertThat(json.writeValueAsString(Map.of(SessionId.of("s1"), AgentId.of("a1"))))
                .isEqualTo("{\"s1\":\"a1\"}");
        assertThat(json.readValue("{\"s1\":\"a1\"}", new TypeReference<Map<SessionId, AgentId>>() { }))
                .isEqualTo(Map.of(SessionId.of("s1"), AgentId.of("a1")));
    }

    /** The factory's convention module would read an AgentId from a string only: this module's registration wins. */
    @Test
    void an_agent_id_is_still_read_from_its_old_wrapped_form() throws Exception {
        assertThat(json.readValue("{\"value\":\"web-researcher\"}", AgentId.class))
                .isEqualTo(AgentId.of("web-researcher"));
    }

    @Test
    void a_refused_value_fails_as_a_mapping_error() {
        assertThatThrownBy(() -> json.readValue("\"Not An Id\"", SessionId.class))
                .isInstanceOf(JsonMappingException.class).hasMessageContaining("not a valid id");
        assertThatThrownBy(() -> json.readValue("{\"Not An Id\":1}", new TypeReference<Map<SessionId, Integer>>() { }))
                .isInstanceOf(JsonMappingException.class);
        assertThatThrownBy(() -> json.readValue("{\"value\":\"acme\"}", Namespace.class))
                .isInstanceOf(MismatchedInputException.class);
    }

    /**
     * Stored registrations and REST clients hold an MCP server id as its plain string, and the record
     * knows no Jackson: this module is what reads such a document and writes it again byte for byte.
     */
    @Test
    void an_mcp_server_id_stays_the_plain_string_it_was_stored_as() throws Exception {
        String stored = "{\"id\":\"github-official\",\"displayName\":\"GitHub\","
                + "\"description\":\"Issues and pull requests\",\"toolNamePrefix\":\"github\"}";

        McpServerInfo read = json.readValue(stored, McpServerInfo.class);

        assertThat(read.id()).isEqualTo(McpServerId.of("github-official"));
        assertThat(json.writeValueAsString(read)).isEqualTo(stored);
        assertThat(json.writeValueAsString(Map.of(McpServerId.of("gmail"), 1))).isEqualTo("{\"gmail\":1}");
        assertThatThrownBy(() -> json.readValue("\"GitHub\"", McpServerId.class))
                .isInstanceOf(JsonMappingException.class).hasMessageContaining("not a valid id");
    }
}
