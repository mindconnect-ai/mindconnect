package ai.mindconnect.llm.management.plugin;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.env.EnvVarSource;
import ai.mindconnect.llm.management.adapter.memory.CompositeLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmRepositoryFactory;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.secret.EncryptingLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.secret.LlmConfigResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmCostService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.llm.management.service.DefaultLlmCostService;
import ai.mindconnect.llm.management.service.DefaultLlmPriceService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.scope.TenantScope;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The LLM configurations and their prices: the services over the {@link LlmRepositoryFactory} a store
 * plugin provides — on files, in a database, as the {@code PersistenceSetting} of {@value #STORE} says —
 * and kept in memory where none does, in the one namespace {@code local} unless a {@link TenantScope}
 * says otherwise.
 *
 * <p>With {@link #ENCRYPTION_KEY} set, a configuration's credentials are kept encrypted: the store stays
 * plain, the key wraps it. A configuration's {@code ${VAR}} resolves through the sources the plugins
 * contribute ({@link SecretResolver}). With a {@link ReadOnlyLlmConfigRepository} in the registry — the
 * configs an application states in its configuration — the configs read are both, the stored ones first,
 * and the ones written only the stored ones ({@link CompositeLlmConfigRepository}).
 */
public final class LlmConfigPlugin implements Plugin {

    /** The store whose {@code PersistenceSetting} says where the configs and prices are kept. */
    public static final String STORE = "llm-configs";

    /** The key credentials are kept encrypted with; blank keeps them plain. */
    public static final Setting<String> ENCRYPTION_KEY = Setting.text("encryption.secret-key",
            "the key credentials are kept encrypted with, 16, 24 or 32 characters; blank keeps them plain")
            .defaultsTo("").asSecret();

    @Override
    public String name() {
        return STORE;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(ENCRYPTION_KEY);
    }

    @Override
    public void install(PluginRegistry registry) {
        String encryptionKey = blankToNull(registry.setting(ENCRYPTION_KEY));
        SecretCipher encryption = new SecretCipher(encryptionKey);
        if (encryptionKey != null) {
            // Its presence is what makes the store keep credentials encrypted.
            registry.provide(SecretCipher.class, () -> encryption);
        }
        // A resolver of the host's own wins; else the sources the plugins contribute, then the process environment.
        registry.provideDefault(EnvVarResolver.class, () -> contributed(registry));
        registry.provideDefault(SecretResolver.class, () -> new LlmConfigResolver(registry.get(EnvVarResolver.class), encryption));
        registry.provideDefault(TenantScope.class, TenantScope::local);
        registry.provideDefault(LlmRepositoryFactory.class,
                () -> new InMemoryLlmRepositoryFactory(registry.get(TenantScope.class)));
        registry.provide(LlmConfigRepository.class, () -> {
            LlmConfigRepository stored = registry.get(LlmRepositoryFactory.class).llmConfigRepository();
            LlmConfigRepository kept = registry.find(SecretCipher.class)
                    .<LlmConfigRepository>map(key -> new EncryptingLlmConfigRepository(stored, key))
                    .orElse(stored);
            return registry.find(ReadOnlyLlmConfigRepository.class)
                    .<LlmConfigRepository>map(given -> new CompositeLlmConfigRepository(kept, given))
                    .orElse(kept);
        });
        registry.provide(LlmPriceRepository.class,
                () -> registry.get(LlmRepositoryFactory.class).llmPriceRepository());
        registry.provide(LlmConfigService.class, () -> new DefaultLlmConfigService(
                registry.get(LlmConfigRepository.class), registry.get(LlmPriceRepository.class)));
        registry.provide(LlmPriceService.class, () -> new DefaultLlmPriceService(
                registry.get(LlmPriceRepository.class), registry.get(LlmConfigRepository.class)));
        registry.provide(LlmCostService.class, () -> new DefaultLlmCostService(
                registry.get(LlmPriceRepository.class), registry.get(LlmConfigRepository.class)));
    }

    /** The personal sources first, then the shared ones as contributed, the process environment last. */
    private static EnvVarResolver contributed(PluginRegistry registry) {
        List<EnvVarResolver> sources = new ArrayList<>(registry.all(EnvVarSource.class).stream()
                .map(source -> source.resolver().get())
                .sorted(Comparator.comparing(source -> !source.personal()))
                .toList());
        sources.add(EnvVarResolver.system());
        return EnvVarResolver.chain(sources);
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
