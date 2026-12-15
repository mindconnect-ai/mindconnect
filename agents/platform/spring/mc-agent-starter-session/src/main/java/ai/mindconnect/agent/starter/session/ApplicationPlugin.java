package ai.mindconnect.agent.starter.session;

import java.util.List;
import java.util.Optional;

import org.springframework.context.ApplicationContext;

import ai.mindconnect.agent.plugin.toolregistry.HostServiceSource;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.model.assemblyai.AssemblyAiModelBundle;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.standard.bundle.StandardLlmModelBundle;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * What the application hands the runtime before the runtime's own plugins: its beans that take the place of
 * the runtime's ({@link HostBean}), the customizers of Spring's mapper, which is the runtime's, the LLM configs
 * of its properties beside the stored ones, our model bundles with its own beside them, and its beans for a tool
 * that asks for a type the runtime has none of — asked once the context is up, when the tools bind.
 */
final class ApplicationPlugin implements Plugin {

    private final ApplicationContext context;
    private final List<LlmConfig> configured;
    private final List<JsonMapperCustomizer> json;
    private final List<HostBean<?>> hostBeans;

    ApplicationPlugin(ApplicationContext context, List<LlmConfig> configured, List<JsonMapperCustomizer> json,
                      List<HostBean<?>> hostBeans) {
        this.context = context;
        this.configured = configured;
        this.json = json;
        this.hostBeans = hostBeans;
    }

    @Override
    public String name() {
        return "application";
    }

    @Override
    public void install(PluginRegistry registry) {
        hostBeans.forEach(host -> host.provideIn(registry));
        json.forEach(customizer -> registry.contribute(JsonMapperCustomizer.class, customizer));
        if (!configured.isEmpty()) {
            registry.provide(ReadOnlyLlmConfigRepository.class, () -> new ReadOnlyLlmConfigRepository(configured));
        }
        registry.provide(LlmModelBundle.class, () -> new ApplicationModelBundle(
                List.of(StandardLlmModelBundle.create(), AssemblyAiModelBundle.create()),
                context.getBeanProvider(LlmModelBundle.class).orderedStream().toList()));
        registry.provide(HostServiceSource.class, () -> type -> Optional.ofNullable(context.getBeanProvider(type).getIfUnique()));
    }
}
