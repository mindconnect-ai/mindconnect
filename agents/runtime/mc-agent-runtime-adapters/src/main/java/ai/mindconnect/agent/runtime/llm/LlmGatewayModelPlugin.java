package ai.mindconnect.agent.runtime.llm;

import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.runtime.api.port.in.LlmChatService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The model through the LLM gateway: every provider the gateway speaks to, behind the one model port. */
public final class LlmGatewayModelPlugin implements Plugin {

    private final LlmChatService chat;
    private final LlmCallTraceListener traces;
    private final Function<String, Optional<LlmConfig>> configurations;

    /**
     * @param traces         who hears every provider call; {@link LlmCallTraceListener#NONE} for nobody
     * @param configurations what the LLM configuration says of a model by its name — its context window,
     *                       the kinds of media it reads; empty where the model is not known
     */
    public LlmGatewayModelPlugin(LlmChatService chat, LlmCallTraceListener traces,
                                 Function<String, Optional<LlmConfig>> configurations) {
        this.chat = chat;
        this.traces = traces;
        this.configurations = configurations;
    }

    @Override
    public String name() {
        return "model-llm-gateway";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(ModelGateway.class, () -> new LlmChatModelGateway(chat, null, traces,
                configurations, registry.find(MediaReader.class).orElseGet(MediaReader::none)));
    }
}
