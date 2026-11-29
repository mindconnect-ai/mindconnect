package ai.mindconnect.agent.session.builder;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.adapter.file.DirectorySkillResolver;
import ai.mindconnect.agent.loop.builder.LoopAdapterFactory;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.plugin.llm.LlmGatewayModelPlugin;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;

/**
 * The parts {@link SessionRuntimeBuilder} makes from what the program names: the model as a
 * plugin, the readers of directories, and through {@link LoopAdapterFactory} the adapters of the
 * optional modules, which fail at once when their module is missing.
 */
final class SessionAdapterFactory {

    private SessionAdapterFactory() {
    }

    /** Fails at once, naming the artifact, when a module {@code model(LlmConfig...)} needs is missing. */
    static void requireLlmModel() {
        LoopAdapterFactory.requireLlmModel();
    }

    /** The model behind the loop's own port, as the plugin that provides it. */
    static List<Plugin> modelGateway(ModelGateway gateway) {
        return List.of(SessionPluginList.provides("model", registry -> registry.provide(ModelGateway.class, () -> gateway)));
    }

    /** The model through the LLM gateway, with no traces of its calls and the configs the gateway knows. */
    static List<Plugin> llmChat(LlmChatGateway chat) {
        return List.of(SessionPluginList.provides("chat-gateway", registry -> registry.provide(LlmChatGateway.class, () -> chat)),
                new LlmGatewayModelPlugin());
    }

    /** Skills from a directory of {@code SKILL.md} files, as a bare loop reads them. */
    static SkillResolver skillDirectory(Path directory) {
        return new DirectorySkillResolver(directory);
    }

    /** Agents from a directory of agent files, as a bare loop reads them. */
    static AgentResolver agentDirectory(Path directory) {
        return new DirectoryAgentResolver(directory);
    }

    /** Our tool plugins' tools; needs {@code mc-agent-loop-tools}. */
    static ToolResolver pluginTool(Path workingDirectory, Map<String, String> settings, Predicate<String> offered) {
        return LoopAdapterFactory.pluginTool(workingDirectory, settings, offered);
    }

    /** The tools of MCP servers; needs {@code mc-agent-tools-mcp}. */
    static ToolResolver mcpTool(List<McpServer> server) {
        return LoopAdapterFactory.mcpTool(server);
    }
}
