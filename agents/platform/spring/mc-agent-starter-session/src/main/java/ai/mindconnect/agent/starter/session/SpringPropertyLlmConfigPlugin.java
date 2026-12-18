package ai.mindconnect.agent.starter.session;

import java.util.List;

import org.springframework.core.env.Environment;

import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;

/**
 * The LLM configs of the application's properties, {@code mindconnect.llm.configs.*}, beside the stored ones; one
 * may name a provider a plugin contributes as an {@link LlmModelProvider}. Read before the start, so a wrong one
 * stops it and names its property.
 */
final class SpringPropertyLlmConfigPlugin implements Plugin {

    private final Environment environment;
    private PluginRegistry registry;
    private List<LlmConfig> configured;

    SpringPropertyLlmConfigPlugin(Environment environment) {
        this.environment = environment;
    }

    @Override
    public String name() {
        return "llm-configs-spring-properties";
    }

    @Override
    public void install(PluginRegistry registry) {
        this.registry = registry;
        registry.before(RegistryHook.START, RegistryHook.preparing(this::prepare));
        if (!LlmConfigPropertyReader.names(environment).isEmpty()) {
            registry.provide(ReadOnlyLlmConfigRepository.class, () -> new ReadOnlyLlmConfigRepository(configured()));
        }
    }

    /** Reads the configs of the properties now, once every plugin has contributed its providers: a wrong one stops the start. */
    private void prepare() {
        configured();
    }

    private synchronized List<LlmConfig> configured() {
        if (configured == null) {
            configured = LlmConfigPropertyReader.read(environment,
                    registry.all(LlmModelProvider.class).toArray(LlmModelProvider[]::new));
        }
        return configured;
    }
}
