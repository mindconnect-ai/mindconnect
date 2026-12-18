package ai.mindconnect.llm.builder;

import ai.mindconnect.llm.builder.pg.DataSources;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.scope.TenantScope;

import javax.sql.DataSource;
import java.util.List;
import java.util.function.Consumer;

/**
 * What the program gave the builder, provided as the services the plugins ask for: the models, the
 * scope, a secret resolver of its own, a data source, and stores of its own — the configs given in
 * memory among them. What the program left out the plugins' defaults fill in.
 *
 * @param secretResolver  {@code null}: the {@code llm-configs} plugin's
 * @param dataSource      {@code null}: none, the configs are not in Postgres
 * @param configRepository {@code null}: the store the persistence names
 * @param priceRepository {@code null}: the store the persistence names
 */
record GivenParts(LlmModelBundle modelBundle, TenantScope scope, SecretResolver secretResolver, DataSource dataSource,
                  LlmConfigRepository configRepository, LlmPriceRepository priceRepository, List<LlmConfig> configs)
        implements Consumer<PluginRegistry> {

    @Override
    public void accept(PluginRegistry registry) {
        registry.provide(LlmModelBundle.class, () -> modelBundle);
        registry.provide(TenantScope.class, () -> scope);
        if (secretResolver != null) {
            registry.provide(SecretResolver.class, () -> secretResolver);
        }
        if (dataSource != null) {
            DataSources.provide(registry, dataSource);
        }
        LlmConfigRepository givenConfigRepository = configs.isEmpty() ? configRepository : inMemory();
        if (givenConfigRepository != null || priceRepository != null) {
            LlmConfigRepository configStore = givenConfigRepository != null ? givenConfigRepository : new InMemoryLlmConfigRepository(scope);
            LlmPriceRepository priceStore = priceRepository != null ? priceRepository : new InMemoryLlmPriceRepository(scope);
            registry.provide(LlmRepositoryFactory.class, () -> new LlmRepositoryFactory() {
                @Override
                public LlmConfigRepository llmConfigRepository() {
                    return configStore;
                }

                @Override
                public LlmPriceRepository llmPriceRepository() {
                    return priceStore;
                }
            });
        }
    }

    private LlmConfigRepository inMemory() {
        InMemoryLlmConfigRepository memory = new InMemoryLlmConfigRepository(scope);
        configs.forEach(memory::save);
        return memory;
    }
}
