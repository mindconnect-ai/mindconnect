package ai.mindconnect.llm.gateway;

import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.adapter.composite.CompositeLlmConfigRepository;
import ai.mindconnect.llm.adapter.env.EncryptingLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmRepositoryFactory;
import ai.mindconnect.llm.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The LLM configurations and their prices, from the {@link LlmRepositoryFactory}
 * a store plugin provides — on files, in a database — and kept in memory where
 * none does, in the one namespace {@code local} unless an {@link LlmScopeSupplier}
 * says otherwise. With an {@link EncryptionHelper} in the registry, a
 * configuration's credentials are kept encrypted: the store stays plain, the key
 * wraps it. With a {@link ReadOnlyLlmConfigRepository} in the registry — the configs an
 * application states in its configuration — the configs read are both, the stored ones
 * first, and the ones written only the stored ones ({@link CompositeLlmConfigRepository}).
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
            LlmConfigRepository kept = registry.find(EncryptionHelper.class)
                    .<LlmConfigRepository>map(key -> new EncryptingLlmConfigRepository(stored, key))
                    .orElse(stored);
            return registry.find(ReadOnlyLlmConfigRepository.class)
                    .<LlmConfigRepository>map(given -> new CompositeLlmConfigRepository(kept, given))
                    .orElse(kept);
        });
        registry.provide(LlmPriceRepository.class,
                () -> registry.get(LlmRepositoryFactory.class).llmPriceRepository());
    }
}
