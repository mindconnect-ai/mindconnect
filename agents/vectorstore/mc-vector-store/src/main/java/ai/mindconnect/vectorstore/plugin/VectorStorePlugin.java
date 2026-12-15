package ai.mindconnect.vectorstore.plugin;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

import java.util.List;

/**
 * The vector stores of an installation: provides the {@link VectorStoreService}, its records in the
 * {@link VectorStorePersistence} a store plugin provides — in memory where none does — and its indexes
 * opened by the {@link EmbeddingIndexProvider}s the store plugins contribute.
 *
 * <p>Where the records live is decided once, at install, by the {@link PersistenceSetting} of
 * {@value #STORE}: {@code persistence.vector-store.kind}, else {@code persistence.kind}.
 */
public final class VectorStorePlugin implements Plugin {

    /** The store whose {@link PersistenceSetting} says where the vector stores keep their records. */
    public static final String STORE = "vector-store";

    public static final Setting<String> URL = Setting.text("vector-store.url", "where the vector store is")
            .defaultsTo("");

    public static final Setting<String> USER = Setting.text("vector-store.user", "who the vector store is opened as")
            .defaultsTo("");

    public static final Setting<String> PASSWORD = Setting.text("vector-store.password",
            "the vector store's password").defaultsTo("").asSecret();

    public static final Setting<String> EMBEDDING_CONFIG = Setting.text("vector-store.embedding-config",
            "the LLM configuration that embeds for the vector stores").defaultsTo("embeddings");

    @Override
    public String name() {
        return "vector-stores";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(URL, USER, PASSWORD, EMBEDDING_CONFIG, SharedSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        Persistence persistence = persistence(registry);
        registry.provideDefault(VectorStorePersistence.class, () -> VectorStorePersistence.inMemory(
                registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local)));
        registry.provide(VectorStoreService.class, () -> new VectorStoreServiceFactory(registry).create(
                BuiltInIndexSet.of(persistence, registry.getSetting(URL), registry.getSetting(USER),
                        registry.getSetting(PASSWORD)),
                registry.getSetting(EMBEDDING_CONFIG)));
    }

    /** Where the vector stores keep their records: {@code persistence.vector-store.kind}, else {@code persistence.kind}. */
    public static Persistence persistence(PluginRegistry registry) {
        return setting(registry).kind();
    }

    /** The vector stores' {@link PersistenceSetting}, with the data source it names. */
    public static PersistenceSetting setting(PluginRegistry registry) {
        return registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
    }
}
