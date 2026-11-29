package ai.mindconnect.agent.loop.builder;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.adapter.llm.LlmModel;
import ai.mindconnect.agent.loop.adapter.tool.ToolRegistryResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.agent.tools.mcp.McpToolResolver;
import ai.mindconnect.common.assembly.OptionalModule;
import ai.mindconnect.llm.builder.LlmGatewayBuilder;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;

/**
 * The loop's adapters from the modules a builder takes only when the program adds them, each
 * asked for after its modules were found: a missing one fails the call at once with the artifact
 * to add, and the classes of a module that is not there are never touched. Public because the
 * session builder of {@code mc-agent-session-builder} makes the same adapters for its sessions;
 * a program uses the builders, not this.
 */
public final class LoopAdapterFactory {

    private static final OptionalModule LOOP_LLM = OptionalModule.ours("mc-agent-loop-llm",
            "ai.mindconnect.agent.loop.adapter.llm.LlmModel");
    private static final OptionalModule LLM_BUILDER = OptionalModule.ours("mc-llm-builder",
            "ai.mindconnect.llm.builder.LlmGatewayBuilder");
    private static final OptionalModule STANDARD_MODEL = OptionalModule.ours("mc-llm-model-standard",
            "ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle");
    private static final OptionalModule LOOP_TOOLS = OptionalModule.ours("mc-agent-loop-tools",
            "ai.mindconnect.agent.loop.adapter.tool.ToolRegistryResolver");
    private static final OptionalModule MCP = OptionalModule.ours("mc-agent-tools-mcp",
            "ai.mindconnect.agent.tools.mcp.McpToolResolver");

    private LoopAdapterFactory() {
    }

    /**
     * The models the configs describe, on an LLM runtime of its own with our models
     * ({@code mc-llm-model-standard}); an agent that names none runs on {@code defaultConfig}.
     * Closing the model closes the runtime.
     */
    public static LlmModel llmModel(List<LlmConfig> config, String defaultConfig) {
        requireLlmModel();
        return new LlmModel(new LlmGatewayBuilder().standardModelBundle().config(config.toArray(LlmConfig[]::new))
                .build(), config, defaultConfig);
    }

    /**
     * Fails at once, naming the artifact, when a module {@code model(LlmConfig...)} needs is missing:
     * the builders ask when the method is called, though the model is made at {@code build()}.
     */
    public static void requireLlmModel() {
        LOOP_LLM.require("model(LlmConfig...)");
        LLM_BUILDER.require("model(LlmConfig...)");
        STANDARD_MODEL.require("model(LlmConfig...)");
    }

    /** Fails at once, naming the artifact, when the module {@code chatGateway(LlmChatGateway)} needs is missing. */
    public static void requireChatGateway() {
        LOOP_LLM.require("chatGateway(LlmChatGateway)");
    }

    /** The model through an LLM chat gateway built elsewhere; an agent that names none runs on {@code defaultConfig}. */
    public static ModelGateway chatGateway(LlmChatGateway gateway, String defaultConfig) {
        requireChatGateway();
        return LlmChatModelGateway.of(gateway, defaultConfig);
    }

    /**
     * Our tool plugins' tools that {@code offered} lets through, working below {@code workingDirectory};
     * {@code settings} are what the plugins read by key, such as {@code tavilyApiKey}. Closing the
     * resolver closes the plugin registry.
     */
    public static ToolResolver pluginTool(Path workingDirectory, Map<String, String> settings,
                                          Predicate<String> offered) {
        LOOP_TOOLS.require("toolPlugin(Path, Map, Predicate)");
        return ToolRegistryResolver.load(workingDirectory, settings, offered);
    }

    /** The tools of the MCP servers, each connected when first asked; closing the resolver ends the connections. */
    public static ToolResolver mcpTool(List<McpServer> server) {
        MCP.require("mcpServer(McpServer...)");
        return McpToolResolver.of(server);
    }
}
