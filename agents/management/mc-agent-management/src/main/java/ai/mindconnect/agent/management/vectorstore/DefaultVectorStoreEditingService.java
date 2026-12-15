package ai.mindconnect.agent.management.vectorstore;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * The {@link VectorStoreEditingService} over the registry's vector store service and file store, as the access
 * plugin decorates them where it is installed; the files are taken in by a {@link StoredFileIngestion}.
 */
final class DefaultVectorStoreEditingService implements VectorStoreEditingService {

    private final PluginRegistry registry;
    private final StoredFileIngestion ingestion;

    DefaultVectorStoreEditingService(PluginRegistry registry) {
        this.registry = registry;
        this.ingestion = new StoredFileIngestion(registry);
    }

    @Override
    public List<IndexView> findIndexes() {
        return vectorStoreService().findIndexes().stream().map(DefaultVectorStoreEditingService::withoutPassword)
                .toList();
    }

    @Override
    public Optional<IndexView> findIndex(String name) {
        return vectorStoreService().findIndex(name).map(DefaultVectorStoreEditingService::withoutPassword);
    }

    @Override
    public IndexView saveIndex(IndexDefinition index) {
        VectorStoreService vectorStoreService = vectorStoreService();
        IndexDefinition saved = index;
        if (index.url().isEmpty()) {
            saved = index.withPassword(null);
        } else if (index.password().isEmpty() || index.password().get().equals(MASKED_PASSWORD)) {
            saved = index.withPassword(vectorStoreService.findIndex(index.name()).filter(stored -> !stored.builtIn())
                    .flatMap(stored -> stored.definition().password()).orElse(null));
        }
        return withoutPassword(vectorStoreService.saveIndex(saved));
    }

    @Override
    public String ingest(String storeName, String fileId) throws IOException {
        return ingestion.ingest(vectorStoreService(), storeName, fileId);
    }

    @Override
    public String ingest(String storeName, String fileName, String contentType, InputStream content)
            throws IOException {
        VectorStoreService vectorStoreService = vectorStoreService();
        // Refused before anything is stored for a caller who may not write into the store.
        vectorStoreService.getOrCreate(storeName, VectorStoreSpec.of());
        UserId uploader = registry.get(ScopeSupplier.class).get().user();
        StoredFile stored = registry.get(FileStore.class).save(fileName, contentType, content,
                uploader == null ? null : uploader.value());
        return ingestion.ingest(vectorStoreService, storeName, stored.id().value());
    }

    @Override
    public int removeMember(String storeName, String entityId) {
        VectorStore store = vectorStoreService().get(storeName);
        int removed = 0;
        for (EntityRef member : store.members()) {
            if (member.id().equals(entityId)) {
                store.removeMember(member);
                removed++;
            }
        }
        return removed;
    }

    private static IndexView withoutPassword(IndexView view) {
        IndexDefinition definition = view.definition();
        return new IndexView(definition.withPassword(definition.password().map(password -> MASKED_PASSWORD)
                .orElse(null)), view.builtIn(), view.location());
    }

    private VectorStoreService vectorStoreService() {
        return registry.find(VectorStoreService.class)
                .orElseThrow(() -> new IllegalStateException("Vector stores are not installed in this runtime"));
    }
}
