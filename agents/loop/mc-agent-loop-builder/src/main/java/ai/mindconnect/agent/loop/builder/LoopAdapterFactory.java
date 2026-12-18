package ai.mindconnect.agent.loop.builder;

import java.util.List;

import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.agent.tools.mcp.McpToolResolver;
import ai.mindconnect.common.assembly.OptionalModule;
import ai.mindconnect.llm.builder.LlmGatewayBuilder;
import ai.mindconnect.llm.gateway.LlmGatewayBundle;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;

/**
 * The loop's adapters from the modules a builder takes only when the program adds them, each
 * asked for after its modules were found: a missing one fails the call at once with the artifact
 * to add, and the classes of a module that is not there are never touched. Public because the
 * session builder of {@code mc-agent-session-builder} makes the same adapters for its sessions;
 * a program uses the builders, not this.
 */
public final class LoopAdapterFactory {

    private static final OptionalModule LOOP_LLM = OptionalModule.ours("mc-agent-loop-llm",
            "ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway");
    private static final OptionalModule LLM_BUILDER = OptionalModule.ours("mc-llm-builder",
            "ai.mindconnect.llm.builder.LlmGatewayBuilder");
    private static final OptionalModule STANDARD_MODEL = OptionalModule.ours("mc-llm-model-standard",
            "ai.mindconnect.llm.model.standard.bundle.StandardLlmModelBundle");
    private static final OptionalModule MCP = OptionalModule.ours("mc-agent-tools-mcp",
            "ai.mindconnect.agent.tools.mcp.McpToolResolver");

    private LoopAdapterFactory() {
    }

    /**
     * The models the configs describe, on an LLM runtime of its own with our models
     * ({@code mc-llm-model-standard}); an agent that names none runs on {@code defaultConfig}.
     * The runtime's gateway bundle is added to {@code closing}, which the caller closes with what it built.
     */
    public static ModelGateway llmModel(List<LlmConfig> configs, String defaultConfig, List<AutoCloseable> closing) {
        requireLlmModel();
        return llmModel(new LlmGatewayBuilder().standardModelBundle().config(configs.toArray(LlmConfig[]::new))
                .build(), configs, defaultConfig, closing);
    }

    /** As {@link #llmModel(List, String, List)}, on a gateway bundle that knows every one of {@code configs}. */
    static ModelGateway llmModel(LlmGatewayBundle bundle, List<LlmConfig> configs, String defaultConfig,
                                 List<AutoCloseable> closing) {
        closing.add(bundle);
        List<LlmConfig> known = List.copyOf(configs);
        return new LlmChatModelGateway(bundle.chatGateway(), defaultConfig, LlmCallTraceListener.NONE,
                name -> known.stream().filter(one -> one.name().equals(name)).findFirst(), MediaReader.none());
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

    /** The tools of the MCP servers, each connected when first asked; closing the resolver ends the connections. */
    public static ToolResolver mcpTool(List<McpServer> servers) {
        MCP.require("mcpServer(McpServer...)");
        return McpToolResolver.of(servers);
    }
}
