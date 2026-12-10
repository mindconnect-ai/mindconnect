package ai.mindconnect.demo.mcp;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.mcp.gateway.domain.McpCaller;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.local.adapter.file.FileMcpStorePlugin;
import ai.mindconnect.mcp.gateway.local.plugin.McpGatewayPlugin;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/** UserMcpDemo's wiring without a model: the offer is put together, no turn is run. */
class UserMcpToolsTest {

    private static final UserId ADA = UserId.of("ada");
    private static final UserId BOB = UserId.of("bob");
    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Answers questions about orders.")
            .withInstructions("Look things up with your tools.");

    @TempDir
    Path data;

    @Test
    void a_server_registered_after_the_runtime_is_built_is_a_tool_of_the_registry_and_answers() {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = runtimeOver(registry)) {
            register(registry.get(McpRegistryAdmin.class));

            assertThat(registry.get(ToolRegistry.class).toolNamesByGroup().get("mcp"))
                    .containsExactly("orders_order_status");
            McpCaller caller = new McpCaller(null, "test");
            assertThat(registry.get(McpGateway.class).call(caller, McpServerId.of("orders"), "order_status",
                    Map.of("order", "A-1002")).asString()).contains("packed");
            registry.get(McpGateway.class).release(caller);
        }
    }

    @Test
    void a_user_row_brings_the_server_s_tools_into_that_user_s_sessions_only_while_it_is_on() {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = runtimeOver(registry)) {
            register(registry.get(McpRegistryAdmin.class));
            UserToolService userTools = registry.get(UserToolService.class);

            UserTool row = userTools.create(ADA, NewUserTool.of("group:mcp/orders"));
            assertThat(offered(registry, runtime.sessionService().createSession(SessionSpec.of(ADA, ASSISTANT))))
                    .contains("orders_order_status");
            assertThat(offered(registry, runtime.sessionService().createSession(SessionSpec.of(BOB, ASSISTANT))))
                    .noneMatch(name -> name.endsWith("_order_status"));

            userTools.setEnabled(ADA, row.id(), false);
            assertThat(offered(registry, runtime.sessionService().createSession(SessionSpec.of(ADA, ASSISTANT))))
                    .noneMatch(name -> name.endsWith("_order_status"));
        }
    }

    @Test
    void the_registration_and_the_user_row_survive_a_new_runtime_on_the_same_directory() {
        PluginRegistry first = new DefaultPluginRegistry();
        try (SessionRuntime runtime = runtimeOver(first)) {
            register(first.get(McpRegistryAdmin.class));
            first.get(UserToolService.class).create(ADA, NewUserTool.of("group:mcp/orders"));
        }

        PluginRegistry second = new DefaultPluginRegistry();
        try (SessionRuntime runtime = runtimeOver(second)) {
            assertThat(second.get(McpRegistryAdmin.class).all()).extracting(server -> server.id().value())
                    .containsExactly("orders");
            assertThat(second.get(UserToolService.class).getUserTools(ADA)).extracting(UserTool::toolName)
                    .containsExactly("group:mcp/orders");
            assertThat(offered(second, runtime.sessionService().createSession(SessionSpec.of(ADA, ASSISTANT))))
                    .contains("orders_order_status");
        }
    }

    private static void register(McpRegistryAdmin servers) {
        String[] orderServer = {ProcessHandle.current().info().command().orElse("java"),
                "-cp", System.getProperty("java.class.path"), OrderMcpServer.class.getName()};
        servers.save(McpServer.process("orders", orderServer).registration());
    }

    /** Built as a plain program builds it: nobody warms the tools up by hand. */
    private SessionRuntime runtimeOver(PluginRegistry registry) {
        return new SessionRuntimeBuilder()
                .modelGateway(new UnusedModel())
                .registry(registry)
                .plugin(new ToolRegistryPlugin())
                .plugin(new UserPlugin())
                // Users add only the tools the program lets them; here every one, the MCP server's included.
                .plugin(Plugin.of("users-add-any-tool", installed -> installed.provide(UserToolPolicy.class, () -> toolName -> true)))
                .plugin(new FileUserPlugin())
                .plugin(new McpGatewayPlugin())
                .plugin(new FileMcpStorePlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, data)
                .setting(McpGatewayPlugin.ALLOW_PROCESS, true)
                .without(SessionTitleGeneratorPlugin.class)
                .build();
    }

    private static List<String> offered(PluginRegistry registry, Session session) {
        AgentDefinition turnAgent = registry.run(SessionHook.TURN_AGENT, session, ignored -> ASSISTANT);
        List<ToolDefinition> named = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class))
                .forSession(turnAgent, session).toolDefinitions();
        return registry.run(SessionHook.TOOL_OFFER, new AgentContext(session, turnAgent, null),
                context -> named).stream().map(ToolDefinition::name).toList();
    }

    /** No turn runs here; a model that is asked fails the test. */
    private static final class UnusedModel implements ModelGateway {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            throw new AssertionError("the model was asked");
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }
}
