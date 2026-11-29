package ai.mindconnect.llm.gateway;

import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.adapter.env.EncryptingLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmRepositoryFactory;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.api.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.api.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The LLM configurations and their prices, from the {@link LlmRepositoryFactory}
 * a store plugin provides — on files, in a database — and kept in memory where
 * none does, in the one namespace {@code local} unless an {@link LlmScopeSupplier}
 * says otherwise. With an {@link EncryptionHelper} in the registry, a
 * configuration's credentials are kept encrypted: the store stays plain, the key
 * wraps it.
 */
public final class LlmRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "llm-repository";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(LlmScopeSupplier.class, LlmScopeSupplier::local);
        registry.provideDefault(LlmRepositoryFactory.class,
                () -> new InMemoryLlmRepositoryFactory(registry.get(LlmScopeSupplier.class)));
        registry.provide(LlmConfigRepository.class, () -> {
            LlmConfigRepository stored = registry.get(LlmRepositoryFactory.class).llmConfigRepository();
            return registry.find(EncryptionHelper.class)
                    .<LlmConfigRepository>map(key -> new EncryptingLlmConfigRepository(stored, key))
                    .orElse(stored);
        });
        registry.provide(LlmPriceRepository.class,
                () -> registry.get(LlmRepositoryFactory.class).llmPriceRepository());
    }
}
