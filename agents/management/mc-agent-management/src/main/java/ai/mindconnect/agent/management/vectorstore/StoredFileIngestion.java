package ai.mindconnect.agent.management.vectorstore;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.management.attachment.IngestionWorkflow;
import ai.mindconnect.agent.management.attachment.VectorStoreUploadSpool;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tools.vector.FileTextReader;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * Takes a stored file into a store, for {@link DefaultVectorStoreEditingService}: spooled under the tools' base
 * directory ({@link VectorStoreUploadSpool}), then run through the ingestion workflow the store's template names
 * ({@link IngestionWorkflow}, where the host has a workflow engine), else read as {@code vector_ingest_file} reads a
 * file ({@link FileTextReader}) and chunked directly.
 */
final class StoredFileIngestion {

    private final PluginRegistry registry;
    /** The runtime's own document reader first, where it has one, then those on the class path. */
    private final FileTextReader fileText;

    StoredFileIngestion(PluginRegistry registry) {
        this.registry = registry;
        this.fileText = FileTextReader.chained(registry.find(DocumentTextReader.class));
    }

    /** @throws NotFoundException for no such file, or one the caller may not read */
    String ingest(VectorStoreService vectorStoreService, String storeName, String fileId) throws IOException {
        FileStore fileStore = registry.get(FileStore.class);
        StoredFile stored = fileStore.find(FileId.of(fileId))
                .orElseThrow(() -> NotFoundException.of("File", fileId));
        // Refused before anything is spooled for a caller who may not write into the store.
        VectorStore store = vectorStoreService.getOrCreate(storeName, VectorStoreSpec.of());
        VectorStoreUploadSpool spool = VectorStoreUploadSpool.of(registry);
        Path target = spoolPath(spool, storeName, Optional.ofNullable(stored.name()).orElse("upload.bin"));
        try (InputStream content = fileStore.content(stored.id())) {
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        }
        EntityRef ref = EntityRef.file(stored.id().value());
        if (store.isIndexed(ref)) {
            store.addMember(ref);
            return target.getFileName() + ": already indexed, now listed in '" + storeName + "'.";
        }
        String safeName = target.getFileName().toString();
        Optional<String> workflowName = store.definition().ingestionWorkflow();
        if (workflowName.isPresent()) {
            Map<String, Object> params = new HashMap<>();
            params.put("file_id", stored.id().value());
            params.put("file", spool.relativePath(target));
            params.put("store", storeName);
            return safeName + ": " + ingestionWorkflow().run(workflowName.get(), params);
        }
        return store.ingest(ref, safeName, fileText.read(target));
    }

    /** Under a name no path can be smuggled in by; the directory is made. */
    private static Path spoolPath(VectorStoreUploadSpool spool, String storeName, String fileName) throws IOException {
        String safeName = Path.of(fileName).getFileName().toString().replaceAll("[^A-Za-z0-9._ -]", "_");
        Path dir = spool.directoryOf(storeName);
        Files.createDirectories(dir);
        return dir.resolve(safeName);
    }

    private IngestionWorkflow ingestionWorkflow() {
        return registry.find(IngestionWorkflow.class).orElseThrow(() ->
                new IllegalStateException("the workflow engine is not configured in this application."));
    }
}
