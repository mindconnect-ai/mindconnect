package ai.mindconnect.agent.plugin.llm;

import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The model through the LLM gateway: every provider the gateway speaks to, behind the one model port. */
public final class LlmGatewayModelPlugin implements Plugin {

    @Override
    public String name() {
        return "model-llm-gateway";
    }

    @Override
    public Set<Class<?>> requires() {
        return Set.of(LlmChatGateway.class);
    }

    @Override
    public void install(PluginRegistry registry) {
        // Who hears every provider call where one is installed, nobody otherwise; no configuration says more of a model.
        provideModelGateway(registry, registry.supplier(LlmChatGateway.class),
                () -> registry.find(LlmCallTraceListener.class).orElse(LlmCallTraceListener.NONE), name -> Optional.empty());
    }

    /**
     * The loop's model port as the LLM gateway's chat, for this plugin and for {@link LlmPlugin}: the chat
     * and the trace listener asked for when the port is first wanted, the media read by whichever
     * {@link MediaReader} is installed.
     */
    static void provideModelGateway(PluginRegistry registry, Supplier<LlmChatGateway> chat,
                                    Supplier<LlmCallTraceListener> traces,
                                    Function<String, Optional<LlmConfig>> configurations) {
        registry.provide(ModelGateway.class, () -> new LlmChatModelGateway(chat.get(), null, traces.get(),
                configurations, registry.find(MediaReader.class).orElseGet(MediaReader::none)));
    }
}
