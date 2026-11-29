package ai.mindconnect.agent.plugin.llm;

import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The loop's model port over the LLM gateway's chat in the registry: every provider the gateway speaks
 * to, behind the one model port. Every provider call goes to the trace listener where one is installed,
 * a file a message refers to is read by the {@link MediaReader} where one is installed, and a model an
 * agent names is resolved to its stored configuration — what it reads, how much it holds — where the
 * registry keeps configurations; without them the gateway knows the model by its name alone.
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
        registry.provide(ModelGateway.class, () -> {
            Optional<LlmConfigRepository> configs = registry.find(LlmConfigRepository.class);
            return new LlmChatModelGateway(registry.get(LlmChatGateway.class), null,
                    registry.find(LlmCallTraceListener.class).orElse(LlmCallTraceListener.NONE),
                    model -> configs.flatMap(stored -> stored.findResolvedByName(model)),
                    registry.find(MediaReader.class).orElseGet(MediaReader::none));
        });
    }
}
