package ai.mindconnect.demo.loop.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.adapter.tool.AgentLoopPluginToolResolver;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.agent.tool.service.SpiToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.local.FileMcpDiscoveryStore;
import ai.mindconnect.mcp.gateway.local.FileMcpServerRepository;
import ai.mindconnect.mcp.gateway.local.LocalMcpGateway;
import ai.mindconnect.mcp.gateway.local.McpStartPolicy;
import ai.mindconnect.mcp.gateway.port.out.McpGateway;
import ai.mindconnect.mcp.proxy.McpProxy;
import ai.mindconnect.mcp.proxy.McpSessionRegistry;
import ai.mindconnect.mcp.proxy.SdkMcpProxy;

/**
 * An agent loop whose tools come from an MCP server: the reference filesystem
 * server, started on this machine through {@code npx}, working in a fresh
 * temporary directory. The server is registered with the gateway, the gateway
 * goes into the tool environment, and the MCP plugin offers the server's tools
 * as {@code fs_*}. Closing the tool resolver releases the server's connection.
 *
 * <p>Needs {@code npx} on the path; makes paid calls to OpenAI, the key comes
 * from the environment or the repository's {@code mc.env} ({@code OPENAI_API_KEY}).
 */
public final class McpAgentLoopDemo {

    private static final String DEFAULT_TASK = "List the files in your directory, read todo.txt, and write "
            + "a file done.txt that holds the first item of todo.txt. Then list the directory again.";

    private McpAgentLoopDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("mcp-loop-demo").toRealPath();
        Files.writeString(workspace.resolve("todo.txt"), "water the plants\nanswer the mail\n");
        Path data = Files.createTempDirectory("mcp-loop-demo-data");
        System.out.println("workspace: " + workspace);

        JsonMapperFactory json = new JsonMapperFactory(List.of());
        ScopeSupplier scope = ScopeSupplier.local();
        FileMcpServerRepository servers = new FileMcpServerRepository(data.resolve("servers"), scope, json);
        servers.save(new McpServerRegistration(McpServerId.of("files"), "Files", "The demo's directory", true, "fs",
                new McpTarget.Process(List.of("npx", "-y", "@modelcontextprotocol/server-filesystem",
                        workspace.toString()), Map.of()), null));
        McpProxy proxy = new SdkMcpProxy();

        try (McpSessionRegistry connections = new McpSessionRegistry(proxy);
             LocalMcpGateway gateway = new LocalMcpGateway(servers, proxy, connections,
                     new FileMcpDiscoveryStore(data.resolve("discoveries"), scope, json), scope, "none",
                     new McpStartPolicy(true, false));
             LlmRuntime llm = OpenAi.llmRuntime();
             AgentLoopPluginToolResolver tools = new AgentLoopPluginToolResolver(
                     new SpiToolRegistry(MapToolEnvironment.builder()
                             .service(JsonMapperFactory.class, json)
                             .service(McpGateway.class, gateway)
                             .service(ScopeSupplier.class, scope)
                             .build()),
                     name -> name.startsWith("fs_"))) {

            System.out.println("tools: " + tools.toolDefinition().stream().map(d -> d.name()).toList());
            AgentLoop loop = DefaultAgentLoop.of(LlmChatModelGateway.of(llm.chat(), OpenAi.CONFIG),
                    "You are a helpful assistant working in the directory " + workspace
                            + ". Use the fs tools with absolute paths.", tools);

            TurnOutcome outcome = loop.start(
                    TurnContext.of(new InMemoryTurnJournal(), Console::print),
                    TurnMessage.user(args.length > 0 ? String.join(" ", args) : DEFAULT_TASK));

            System.out.println("\n[" + outcome + "]");
        }
    }
}
