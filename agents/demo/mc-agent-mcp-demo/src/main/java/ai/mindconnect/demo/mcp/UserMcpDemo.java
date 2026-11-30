package ai.mindconnect.demo.mcp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.session.api.domain.AgentContext;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.mcp.gateway.local.adapter.file.FileMcpStorePlugin;
import ai.mindconnect.mcp.gateway.local.plugin.McpGatewayPlugin;
import ai.mindconnect.mcp.gateway.port.out.McpRegistryAdmin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.adapter.file.FileUserPlugin;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.plugin.UserPlugin;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * An MCP server registered once and switched on per user: the gateway as a plugin, its registrations and
 * the users' own tools on files. The agent names no MCP tool — a user's row {@code group:mcp/orders}
 * brings the server's tools into that user's sessions, and switching the row off takes them out again.
 * A second runtime over the same directory finds the registration and the row where the first left them.
 *
 * <p>The server is {@link OrderMcpServer}, started with this program's own {@code java}: no network, no
 * {@code npx}. It needs its own JVM with the class path in {@code java.class.path}, so {@code exec:exec}
 * rather than {@code exec:java}; run with {@code OPENAI_API_KEY} set (one paid turn):
 * {@code mvn -q -f agents/demo/mc-agent-mcp-demo/pom.xml compile exec:exec -Dexec.executable=java "-Dexec.args=-cp %classpath ai.mindconnect.demo.mcp.UserMcpDemo"}
 */
public final class UserMcpDemo {

    private UserMcpDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path dataDirectory = Files.createTempDirectory("user-mcp-demo");
        UserId ada = UserId.of("ada");
        UserId bob = UserId.of("bob");
        AgentDefinition assistant = AgentDefinition.of("assistant", "Answers questions about orders.",
                "Look things up with your tools, then answer in one short sentence.");

        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = runtimeOver(dataDirectory, registry)) {
            McpRegistryAdmin servers = registry.get(McpRegistryAdmin.class);
            UserToolService userTools = registry.get(UserToolService.class);

            String[] orderServer = {ProcessHandle.current().info().command().orElse("java"),
                    "-cp", System.getProperty("java.class.path"), OrderMcpServer.class.getName()};
            servers.save(McpServer.process("orders", orderServer).registration());
            // A second server, so the MCP tools split into one set per server: a lone server has no set of its own.
            servers.save(McpServer.process("warehouse", orderServer).registration());
            System.out.println("1. Registered " + servers.all().stream().map(server -> server.id().value()).toList()
                    + " under " + dataDirectory);

            UserTool ordersForAda = userTools.add(ada, null, "group:mcp/orders", null, null, Map.of(), null);
            Session adaSession = runtime.sessionService().open(SessionSpec.of(ada, assistant));
            System.out.println("2. Switched on for ada; her session is offered " + offered(registry, adaSession, assistant));
            String question = "What is the status of order A-1002?";
            System.out.println("   > " + question + "\n   " + runtime.ask(adaSession, question));

            userTools.setEnabled(ada, ordersForAda.id(), false);
            Session adaLater = runtime.sessionService().open(SessionSpec.of(ada, assistant));
            System.out.println("3. Switched off for ada; her new session is offered " + offered(registry, adaLater, assistant));

            Session bobSession = runtime.sessionService().open(SessionSpec.of(bob, assistant));
            System.out.println("4. Bob has no row; his session is offered " + offered(registry, bobSession, assistant));
        }

        System.out.println("--- the runtime is closed; a new one reads " + dataDirectory + " ---");

        registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = runtimeOver(dataDirectory, registry)) {
            System.out.println("5. Registered: " + registry.get(McpRegistryAdmin.class).all().stream()
                    .map(server -> server.id().value()).toList());
            registry.get(UserToolService.class).of(ada).forEach(row ->
                    System.out.println("   ada's row " + row.toolName() + ", switched on: " + row.offered()));
        }
    }

    private static SessionRuntime runtimeOver(Path dataDirectory, PluginRegistry registry) {
        SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                // Kept to hand: the demo asks it for the gateway's admin and the users' tools.
                .registry(registry)
                // The tools of the installation, the MCP servers' among them, and what each user adds to them.
                .plugin(new ToolRegistryPlugin())
                .plugin(new UserPlugin())
                .plugin(new FileUserPlugin())
                .plugin(new McpGatewayPlugin())
                .plugin(new FileMcpStorePlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, dataDirectory)
                .setting(McpGatewayPlugin.ALLOW_PROCESS, true)
                .without(SessionTitleGeneratorPlugin.class)
                .build();
        // Binds the registry's tool providers, the MCP one among them; nothing in a plain program does it otherwise.
        registry.plugin(ToolRegistryPlugin.class).warmUp();
        return runtime;
    }

    /** What a turn of this session would offer the model, put together without asking it. */
    private static List<String> offered(PluginRegistry registry, Session session, AgentDefinition agent) {
        return registry.run(SessionHook.TOOL_OFFER, new AgentContext(session, agent, null), context -> List.<ToolDefinition>of())
                .stream().map(ToolDefinition::name).toList();
    }
}
