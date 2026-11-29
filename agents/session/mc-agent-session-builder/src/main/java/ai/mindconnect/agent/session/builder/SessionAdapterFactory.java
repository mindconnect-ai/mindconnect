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
import ai.mindconnect.agent.plugin.llm.ModelGatewayPlugin;
import ai.mindconnect.common.assembly.OptionalModule;
import ai.mindconnect.llm.gateway.LlmGatewayPlugin;
import ai.mindconnect.llm.gateway.LlmRepositoryPlugin;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.api.port.out.LlmModelBundle;
import ai.mindconnect.plugin.PluginRegistry;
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

    /** Our models, which {@code model(LlmConfig...)} speaks to the providers with. */
    private static final OptionalModule STANDARD_MODEL = OptionalModule.ours("mc-llm-model-standard",
            "ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle");

    /**
     * Fails at once, naming the artifact, when the module {@code model(LlmConfig...)} needs is missing —
     * unless the program's registry brings a model bundle of its own.
     */
    static void requireLlmModel(PluginRegistry registry) {
        if (registry == null || !registry.provides(LlmModelBundle.class)) {
            STANDARD_MODEL.require("model(LlmConfig...)");
        }
    }

    /**
     * The models the configs describe, as the plugins a server installs: the configurations in the
     * store the LLM area keeps in memory, the gateways over them on our models — unless a plugin of the
     * program brings a model bundle of its own — and the loop's model port over the gateway. Closing
     * the runtime closes the bundle.
     */
    static List<Plugin> llmGateway(List<LlmConfig> configs) {
        List<LlmConfig> given = List.copyOf(configs);
        Plugin configured = new Plugin() {
            @Override
            public String name() {
                return "llm-configs";
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.provideDefault(LlmModelBundle.class, StandardModels::create);
                installedIn = registry;
            }

            private PluginRegistry installedIn;

            @Override
            public void start() {
                LlmConfigRepository stored = installedIn.get(LlmConfigRepository.class);
                given.forEach(stored::save);
            }
        };
        return List.of(new LlmRepositoryPlugin(), configured, new LlmGatewayPlugin(), new ModelGatewayPlugin());
    }

    /** Our models, found by name: the module is optional, and its classes are touched only when it is there. */
    private static final class StandardModels {

        private StandardModels() {
        }

        static LlmModelBundle create() {
            STANDARD_MODEL.require("model(LlmConfig...)");
            try {
                return (LlmModelBundle) Class.forName(STANDARD_MODEL.probe()).getMethod("create").invoke(null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Our models could not be made from " + STANDARD_MODEL.artifact(), e);
            }
        }
    }

    /** The model behind the loop's own port, as the plugin that provides it. */
    static List<Plugin> modelGateway(ModelGateway gateway) {
        return List.of(SessionPluginList.provides("model", registry -> registry.provide(ModelGateway.class, () -> gateway)));
    }

    /** The model through the LLM gateway, with no traces of its calls and the configs the gateway knows. */
    static List<Plugin> llmChat(LlmChatGateway chat) {
        return List.of(SessionPluginList.provides("chat-gateway", registry -> registry.provide(LlmChatGateway.class, () -> chat)),
                new ModelGatewayPlugin());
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
