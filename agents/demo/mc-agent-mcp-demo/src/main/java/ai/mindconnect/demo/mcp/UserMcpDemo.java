package ai.mindconnect.demo.mcp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.TurnAgentContext;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.mcp.gateway.adapter.file.FileMcpStorePlugin;
import ai.mindconnect.mcp.gateway.plugin.McpGatewayPlugin;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.adapter.file.FileUserPlugin;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.plugin.UserPlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.agent.tool.service.UserToolPolicy;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * An MCP server registered once and switched on per user: the gateway as a plugin, its registrations and
 * the users' own tools on files. The agent names no MCP tool — a user's row {@code group:mcp/orders}
 * brings the server's tools into that user's sessions, and switching the row off takes them out again.
 * A second runtime over the same directory finds the registration and the row where the first left them.
 *
 * <p>The users' own variables are kept encrypted, as in every program that stores users: the key is the
 * setting {@code LlmConfigPlugin.ENCRYPTION_KEY}, taken from where a real program keeps its secrets —
 * here {@code MINDCONNECT_ENCRYPTION_SECRET_KEY}, the Admin UI's variable — and never from the data
 * directory. Without it the demo makes one for this run, since its data lives in a temporary
 * directory that is gone with it; a program whose data outlives it must keep the same key.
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
        AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
                .withDescription("Answers questions about orders.")
                .withInstructions("Look things up with your tools, then answer in one short sentence.");

        String encryptionKey = encryptionKey();

        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = runtimeOver(dataDirectory, encryptionKey, registry)) {
            McpRegistryAdmin mcpRegistryAdmin = runtime.get(McpRegistryAdmin.class);
            UserToolService userToolService = runtime.get(UserToolService.class);

            String[] orderServer = {ProcessHandle.current().info().command().orElse("java"),
                    "-cp", System.getProperty("java.class.path"), OrderMcpServer.class.getName()};
            mcpRegistryAdmin.save(McpServer.process("orders", orderServer).registration());
            System.out.println("1. Registered " + mcpRegistryAdmin.all().stream().map(server -> server.id().value()).toList()
                    + " under " + dataDirectory);

            UserTool ordersForAda = userToolService.create(ada, NewUserTool.of("group:mcp/orders"));
            try (SessionHandle adaSession = runtime.openSession(SessionSpec.of(ada, assistant))) {
                System.out.println("2. Switched on for ada; her session is offered "
                        + offered(registry, adaSession.getSession(), assistant));
                String question = "What is the status of order A-1002?";
                System.out.println("   > " + question + "\n   " + adaSession.ask(question));
            }

            userToolService.setEnabled(ada, ordersForAda.id(), false);
            Session adaLater = runtime.sessionService().createSession(SessionSpec.of(ada, assistant));
            System.out.println("3. Switched off for ada; her new session is offered " + offered(registry, adaLater, assistant));

            Session bobSession = runtime.sessionService().createSession(SessionSpec.of(bob, assistant));
            System.out.println("4. Bob has no row; his session is offered " + offered(registry, bobSession, assistant));
        }

        System.out.println("--- the runtime is closed; a new one reads " + dataDirectory + " ---");

        registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = runtimeOver(dataDirectory, encryptionKey, registry)) {
            System.out.println("5. Registered: " + runtime.get(McpRegistryAdmin.class).all().stream()
                    .map(server -> server.id().value()).toList());
            runtime.get(UserToolService.class).getUserTools(ada).forEach(row ->
                    System.out.println("   ada's row " + row.toolName() + ", switched on: " + row.offered()));
        }
    }

    /** The program's key: from its environment, else one for this run (32 characters, an AES-256 key). */
    private static String encryptionKey() {
        String configured = System.getenv("MINDCONNECT_ENCRYPTION_SECRET_KEY");
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        byte[] random = new byte[24];
        new SecureRandom().nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    private static SessionRuntime runtimeOver(Path dataDirectory, String encryptionKey, PluginRegistry registry) {
        return new SessionRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                // Kept to hand: the demo asks its hooks what a turn would offer the model.
                .registry(registry)
                // The tools of the installation, the MCP servers' among them, and what each user adds to them.
                .plugin(new ToolRegistryPlugin())
                .plugin(new UserPlugin())
                // Users add only the tools the program lets them; here every one, the MCP server's included.
                .plugin(Plugin.of("users-add-any-tool", installed -> installed.provide(UserToolPolicy.class, () -> toolName -> true)))
                .plugin(new FileUserPlugin())
                .plugin(new McpGatewayPlugin())
                .plugin(new FileMcpStorePlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, dataDirectory)
                // The users' own variables and the configs' credentials are stored encrypted with it.
                .setting(LlmConfigPlugin.ENCRYPTION_KEY, encryptionKey)
                .setting(McpGatewayPlugin.ALLOW_PROCESS, true)
                // An MCP tool asks before it runs; the order server only reads, and this program allows it.
                .permissionRule(PermissionRule.allow("orders_order_status"))
                .without(SessionTitleGeneratorPlugin.class)
                .build();
    }

    /** What a turn of this session would offer the model, put together without asking it. */
    private static List<String> offered(PluginRegistry registry, Session session, AgentDefinition agent) {
        // The agent a turn runs as: the session's, with the user's own tools.
        AgentDefinition turnAgent = registry.run(SessionHook.TURN_AGENT, TurnAgentContext.of(session), ignored -> agent);
        List<ToolDefinition> named = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class))
                .forSession(turnAgent, session).toolDefinitions();
        return registry.run(SessionHook.TOOL_OFFER, new AgentContext(session, turnAgent, null), context -> named)
                .stream().map(ToolDefinition::name).toList();
    }
}
