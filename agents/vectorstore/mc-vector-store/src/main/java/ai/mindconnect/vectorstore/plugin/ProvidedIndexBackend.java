package ai.mindconnect.vectorstore.plugin;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexKind;
import ai.mindconnect.vectorstore.port.out.EntryStore;
import ai.mindconnect.vectorstore.service.IndexBackend;
import ai.mindconnect.vectorstore.service.IndexOpening;
import ai.mindconnect.vectorstore.service.MemoryEmbeddingIndex;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Opens an index with the {@link EmbeddingIndexProvider} of its kind. A pgvector definition that cannot
 * be opened — no database, no extension, no pgvector module — falls back to files and says why, unless it
 * names a database of its own: no quiet fallback then, which would split the index. Without a file provider
 * (memory persistence) an index lives on the heap, one per namespace and definition.
 */
public final class ProvidedIndexBackend implements IndexBackend {

    private final List<EmbeddingIndexProvider> providers;
    private final Optional<String> fileReason;
    private final Map<String, MemoryEmbeddingIndex> onHeap = new ConcurrentHashMap<>();

    /**
     * @param providers  what the store plugins contributed
     * @param fileReason why the built-in indexes are files, added to the location of every file index
     */
    public ProvidedIndexBackend(List<EmbeddingIndexProvider> providers, Optional<String> fileReason) {
        this.providers = List.copyOf(providers);
        this.fileReason = fileReason;
    }

    @Override
    public IndexOpening open(Namespace namespace, IndexDefinition definition) {
        Optional<String> reason = fileReason;
        if (definition.isPgvector()) {
            IndexOpening pgvector = provider(IndexKind.PGVECTOR)
                    .map(provider -> provider.open(namespace, definition))
                    .orElseGet(() -> IndexOpening.refused("the pgvector module (mc-vector-store-pgvector) is not installed"));
            if (pgvector.isOpen()) {
                return pgvector;
            }
            if (definition.url().isPresent()) {
                throw new IllegalStateException("Index '" + definition.name() + "': " + pgvector.text());
            }
            reason = Optional.of(pgvector.text());
        }
        Optional<EmbeddingIndexProvider> files = provider(IndexKind.FILE);
        if (files.isPresent()) {
            return files.get().open(namespace, definition).because(reason);
        }
        return IndexOpening.opened(onHeap.computeIfAbsent(key(namespace, definition),
                        k -> new MemoryEmbeddingIndex(EntryStore.NONE)), "In memory, kept until restart")
                .because(reason);
    }

    @Override
    public Optional<String> systemDatabase() {
        return provider(IndexKind.PGVECTOR).flatMap(EmbeddingIndexProvider::systemDatabase);
    }

    @Override
    public void purge(Namespace namespace, IndexDefinition definition) {
        provider(definition.kind()).ifPresent(provider -> provider.purge(namespace, definition));
    }

    @Override
    public void forget(Namespace namespace, IndexDefinition definition) {
        // A pgvector definition may have fallen back to files: every provider forgets what it holds.
        providers.forEach(provider -> provider.forget(namespace, definition));
        onHeap.remove(key(namespace, definition));
    }

    private Optional<EmbeddingIndexProvider> provider(IndexKind kind) {
        return providers.stream().filter(provider -> provider.kind() == kind).findFirst();
    }

    private static String key(Namespace namespace, IndexDefinition definition) {
        return namespace.value() + "\u001f" + definition.name();
    }
}
