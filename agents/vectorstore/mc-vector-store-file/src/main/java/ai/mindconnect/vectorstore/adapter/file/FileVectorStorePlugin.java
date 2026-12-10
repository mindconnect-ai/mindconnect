package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.vectorstore.plugin.EmbeddingIndexProvider;
import ai.mindconnect.vectorstore.plugin.VectorStoreImportSource;
import ai.mindconnect.vectorstore.plugin.VectorStorePersistence;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.service.LegacyStoreSource;

import java.nio.file.Path;
import java.util.Set;

/**
 * The vector stores on files. Under file persistence the records are kept on files; under any persistence
 * but memory the file indexes are there — the built-in indexes of file persistence, a definition of kind
 * {@code file}, the fallback of a pgvector index without its database — and the {@code .jsonl} stores of
 * before 0.9 are imported. Under Postgres persistence the registry files a namespace kept before are copied
 * into the database once.
 */
public final class FileVectorStorePlugin implements Plugin {

    @Override
    public String name() {
        return "vector-stores-file";
    }

    @Override
    public Set<Class<? extends Plugin>> dependsOn() {
        return Set.of(VectorStorePlugin.class);
    }

    @Override
    public void install(PluginRegistry registry) {
        Persistence persistence = VectorStorePlugin.persistence(registry);
        if (persistence == Persistence.MEMORY) {
            return;
        }
        if (persistence == Persistence.FILE) {
            registry.provide(VectorStorePersistence.class, () -> persistence(registry));
        } else {
                registry.contribute(VectorStoreImportSource.class, new VectorStoreImportSource(() -> persistence(registry)));
        }
        Path dataDir = registry.setting(SharedSetting.DATA_DIRECTORY);
        registry.contribute(EmbeddingIndexProvider.class,
                new FileEmbeddingIndexProvider(dataDir, registry.supplier(JsonMapperFactory.class)));
        registry.contribute(LegacyStoreSource.class,
                new JsonlLegacyStoreSource(dataDir, registry.supplier(JsonMapperFactory.class)));
    }

    private static FileVectorStorePersistence persistence(PluginRegistry registry) {
        return new FileVectorStorePersistence(registry.setting(SharedSetting.DATA_DIRECTORY),
                registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local), registry.get(JsonMapperFactory.class));
    }
}
