package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexKind;
import ai.mindconnect.vectorstore.plugin.EmbeddingIndexProvider;
import ai.mindconnect.vectorstore.service.IndexOpening;

import java.nio.file.Path;
import java.util.function.Supplier;

/** Indexes as files, in {@code <dataDir>/<namespace>/<directory of the definition>}. */
public final class FileEmbeddingIndexProvider implements EmbeddingIndexProvider {

    private final Path dataDir;
    private final Supplier<JsonMapperFactory> jsonMapperFactory;

    public FileEmbeddingIndexProvider(Path dataDir, Supplier<JsonMapperFactory> jsonMapperFactory) {
        this.dataDir = dataDir;
        this.jsonMapperFactory = jsonMapperFactory;
    }

    @Override
    public IndexKind kind() {
        return IndexKind.FILE;
    }

    @Override
    public IndexOpening open(Namespace namespace, IndexDefinition definition) {
        Path dir = directory(namespace, definition);
        return IndexOpening.opened(FileEntryStore.index(dir, jsonMapperFactory.get()), "Files in " + dir);
    }

    @Override
    public void forget(Namespace namespace, IndexDefinition definition) {
        FileEntryStore.forget(directory(namespace, definition));
    }

    private Path directory(Namespace namespace, IndexDefinition definition) {
        return dataDir.resolve(namespace.value()).resolve(definition.effectiveDirectory());
    }
}
