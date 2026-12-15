package ai.mindconnect.agent.starter.session;

import java.util.List;
import java.util.Optional;

import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;

import ai.mindconnect.agent.plugin.toolregistry.HostServiceSource;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.model.assemblyai.AssemblyAiModelBundle;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.standard.bundle.StandardLlmModelBundle;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;

/**
 * What the application hands the runtime before the runtime's own plugins: the customizers of Spring's mapper,
 * which is the runtime's; the LLM configs of its properties beside the stored ones, which may name a provider a
 * plugin contributes as an {@link LlmModelProvider}; our model bundles, with the ones plugins contribute as
 * {@link LlmModelBundle} beside them; and its beans for a tool that asks for a type the runtime has none of —
 * asked when the tools bind, once the context is up. Everything else of the application's own — a
 * {@code DataSource}, an {@code EnvVarResolver} — comes through a {@link Plugin} bean.
 */
final class ApplicationPlugin implements Plugin {

    private final Environment environment;
    private final ApplicationContext context;
    private final List<JsonMapperCustomizer> customizers;
    private PluginRegistry registry;
    private List<LlmConfig> configured;

    ApplicationPlugin(Environment environment, ApplicationContext context, List<JsonMapperCustomizer> customizers) {
        this.environment = environment;
        this.context = context;
        this.customizers = customizers;
    }

    @Override
    public String name() {
        return "application";
    }

    @Override
    public void install(PluginRegistry registry) {
        this.registry = registry;
        registry.before(RegistryHook.START, RegistryHook.preparing(this::prepare));
        customizers.forEach(customizer -> registry.contribute(JsonMapperCustomizer.class, customizer));
        if (!LlmConfigPropertyReader.names(environment).isEmpty()) {
            registry.provide(ReadOnlyLlmConfigRepository.class, () -> new ReadOnlyLlmConfigRepository(configured()));
        }
        registry.provide(LlmModelBundle.class, () -> new ApplicationModelBundle(
                List.of(StandardLlmModelBundle.create(), AssemblyAiModelBundle.create()),
                () -> registry.all(LlmModelBundle.class)));
        registry.provide(HostServiceSource.class, () -> type -> Optional.ofNullable(context.getBeanProvider(type).getIfUnique()));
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
