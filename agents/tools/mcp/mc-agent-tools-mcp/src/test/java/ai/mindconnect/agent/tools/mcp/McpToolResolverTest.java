package ai.mindconnect.agent.tools.mcp;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.mcp.gateway.domain.McpCaller;
import ai.mindconnect.mcp.gateway.domain.McpResult;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerInfo;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.domain.McpTool;
import ai.mindconnect.mcp.gateway.port.out.McpGateway;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The MCP servers of a bare agent loop: their tools, one connection, ended by closing. */
class McpToolResolverTest {

    @Test
    void the_servers_tools_are_offered_and_run_on_one_connection() {
        FakeGateway gateway = new FakeGateway();
        McpToolResolver tool = McpToolResolver.over(gateway, ScopeSupplier.local(), List.of());

        assertThat(tool.toolDefinitions()).extracting(ToolDefinition::name).containsExactly("fs_read_file");
        ToolOutput output = tool.resolve("fs_read_file").orElseThrow()
                .execute(new ToolCall("c1", "fs_read_file", Map.of("path", "a.txt")));

        assertThat(output).isEqualTo(ToolOutput.ok("read a.txt"));
        assertThat(gateway.caller).singleElement().satisfies(caller -> assertThat(caller.userId()).isNull());
        assertThat(tool.resolve("bash")).isEmpty();
    }

    @Test
    void closing_releases_the_connection_then_closes_what_it_built() {
        FakeGateway gateway = new FakeGateway();
        List<String> closed = new ArrayList<>();
        McpToolResolver tool = McpToolResolver.over(gateway, ScopeSupplier.local(),
                List.of(() -> closed.add("gateway"), () -> closed.add("connections")));
        tool.resolve("fs_read_file").orElseThrow().execute(new ToolCall("c1", "fs_read_file", Map.of()));

        tool.close();

        assertThat(gateway.released).containsExactly(gateway.caller.get(0).connectionKey());
        assertThat(closed).containsExactly("gateway", "connections");
    }

    @Test
    void a_part_that_fails_to_close_does_not_keep_the_others_open() {
        List<String> closed = new ArrayList<>();
        McpToolResolver tool = McpToolResolver.over(new FakeGateway(), ScopeSupplier.local(),
                List.of(() -> { throw new IllegalStateException("gateway broke"); }, () -> closed.add("connections")));

        assertThatThrownBy(tool::close).hasRootCauseMessage("gateway broke");
        assertThat(closed).containsExactly("connections");
    }

    @Test
    void a_server_named_in_code_is_a_registration_whose_id_heads_its_tools() {
        McpServer server = McpServer.process("fs", "npx", "-y", "@modelcontextprotocol/server-filesystem", "/tmp")
                .withEnvironment("NODE_ENV", "production");

        assertThat(server.registration().id()).isEqualTo(McpServerId.of("fs"));
        assertThat(server.registration().toolNamePrefix()).isEqualTo("fs");
        assertThat(server.registration().enabled()).isTrue();
        assertThat(server.registration().target()).isEqualTo(new McpTarget.Process(
                List.of("npx", "-y", "@modelcontextprotocol/server-filesystem", "/tmp"), Map.of("NODE_ENV", "production")));
    }

    @Test
    void a_remote_server_carries_its_url_and_the_headers_given() {
        McpServer server = McpServer.http("docs", "https://mcp.example.com/mcp")
                .withHeader("Authorization", "Bearer x").withHeader("X-Team", "core");

        assertThat(server.registration().target()).isEqualTo(new McpTarget.Http(
                java.net.URI.create("https://mcp.example.com/mcp"), Map.of("Authorization", "Bearer x", "X-Team", "core")));
        assertThatThrownBy(() -> McpServer.http("docs", "http://example.com/mcp"))
                .as("plain http only on localhost").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> server.withEnvironment("A", "b")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_server_as_a_string_hides_its_token() {
        McpServer server = McpServer.http("docs", "https://mcp.example.com/mcp").withHeader("Authorization", "Bearer s3cret");

        assertThat(server.toString()).contains("headers={Authorization=***}").doesNotContain("s3cret");
    }

    /** One server, {@code fs}, with one tool; remembers who called and what was released. */
    private static final class FakeGateway implements McpGateway {
        final List<McpCaller> caller = new ArrayList<>();
        final List<String> released = new ArrayList<>();

        @Override public List<McpServerInfo> servers() {
            return List.of(new McpServerInfo(McpServerId.of("fs"), "fs", null, "fs"));
        }

        @Override public List<McpTool> tools(McpServerId server) {
            return List.of(new McpTool("read_file", "Reads a file.", Map.of("type", "object")));
        }

        @Override public long catalogVersion() {
            return 1;
        }

        @Override
        public McpResult call(McpCaller caller, McpServerId server, String toolName, Map<String, Object> arguments) {
            this.caller.add(caller);
            return new McpResult(false, List.of("read " + arguments.get("path")));
        }

        @Override public void release(McpCaller caller) {
            released.add(caller.connectionKey());
        }
    }
}
