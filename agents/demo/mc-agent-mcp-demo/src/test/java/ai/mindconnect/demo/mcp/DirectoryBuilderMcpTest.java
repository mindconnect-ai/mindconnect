package ai.mindconnect.demo.mcp;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.directory.builder.DirectorySessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.agent.tools.mcp.McpToolResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tools of an MCP server in a runtime set up from directories: {@code toolResolver(McpToolResolver.of(...))}
 * with {@code mc-agent-tools-mcp} on the class path. The server is {@link OrderMcpServer} over stdio,
 * started with this JVM's {@code java}; the model is scripted, so nothing goes over the network.
 */
@Timeout(60)
class DirectoryBuilderMcpTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.builder()
            .name("assistant")
            .description("Answers questions about orders.")
            .instructions("Look things up with your tools.")
            .model("any")
            .toolBindings(ToolBinding.allOf("orders_order_status"))
            .maxRounds(5)
            .build();

    @TempDir
    Path home;
    @TempDir
    Path project;

    @Test
    void the_servers_tool_is_offered_and_its_answer_reaches_the_model() {
        ScriptedModel model = new ScriptedModel()
                .callTool("orders_order_status", Map.of("order", "A-1002"))
                .answer("A-1002 is packed.");
        String[] orderServer = {ProcessHandle.current().info().command().orElse("java"),
                "-cp", System.getProperty("java.class.path"), OrderMcpServer.class.getName()};

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
                .home(home)
                .modelGateway(model)
                .toolResolver(McpToolResolver.of(McpServer.process("orders", orderServer)))
                .permissionRule(PermissionRule.allow("orders_order_status"))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT).inDirectory(project));

            assertThat(runtime.turnService().ask(session.id(), "How is A-1002?")).isEqualTo("A-1002 is packed.");
        }
        assertThat(model.requests().getFirst().toolNames()).contains("orders_order_status");
        assertThat(model.requests().get(1).messages().getLast().text()).contains("packed, ships tomorrow");
    }
}
