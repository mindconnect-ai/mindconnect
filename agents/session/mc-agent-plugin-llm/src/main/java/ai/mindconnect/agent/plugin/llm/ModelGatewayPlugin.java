package ai.mindconnect.agent.plugin.llm;

import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The loop's model port over the LLM gateway's chat, so every provider the gateway speaks to sits behind
 * the one model port. Without stored configurations the gateway knows a model by its name alone. The port is a
 * default: a plugin that provides its own {@link ModelGateway}, such as a scripted model, replaces it.
 */
public final class ModelGatewayPlugin implements Plugin {

    @Override
    public String name() {
        return "model-gateway";
    }

    @Override
    public Set<Class<?>> requires() {
        return Set.of(LlmChatGateway.class);
    }

    @Override
    public void install(PluginRegistry registry) {
        // Decided when the port is first wanted, once every plugin is installed: whether there are
        // configurations to resolve a model by, who hears the calls, who reads the files.
        registry.provideDefault(ModelGateway.class, () -> {
            Optional<LlmConfigRepository> configs = registry.find(LlmConfigRepository.class);
            return new LlmChatModelGateway(registry.get(LlmChatGateway.class), null,
                    registry.find(LlmCallTraceListener.class).orElse(LlmCallTraceListener.NONE),
                    model -> configs.flatMap(stored -> stored.findResolvedByName(model)),
                    registry.find(MediaReader.class).orElseGet(MediaReader::none));
        });
    }
}
