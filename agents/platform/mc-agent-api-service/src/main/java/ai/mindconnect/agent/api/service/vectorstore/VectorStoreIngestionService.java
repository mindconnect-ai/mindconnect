package ai.mindconnect.agent.api.service.vectorstore;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tools.vector.FileTextReader;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * Takes documents into a vector store, made on first use: an upload or a file of the {@link FileStore}, spooled under
 * the tools' base directory and then ingested through the template's ingestion workflow where it names one
 * ({@link IngestionWorkflowService}), else read and chunked directly. Each answers a human-readable summary.
 *
 * <p>Vector stores are optional in a host application: without them the methods throw
 * {@link NotConfiguredException}.
 */
public class VectorStoreIngestionService {

    private final ManagementRuntime runtime;
    private final FileStore fileStore;
    private final VectorStoreUploadSpool spool;
    /** How an upload becomes the text that is ingested, as {@code vector_ingest_file} reads a file. */
    private final FileTextReader fileText;
    private final IngestionWorkflowService ingestionWorkflow;

    /**
     * @param documentReader the application's own reader of documents, if it has one: it is asked before the ones on
     *                       the class path, Tika's where mc-agent-tools-document is there, plain text otherwise
     */
    public VectorStoreIngestionService(ManagementRuntime runtime, FileStore fileStore, VectorStoreUploadSpool spool,
                                       Optional<DocumentTextReader> documentReader,
                                       IngestionWorkflowService ingestionWorkflow) {
        this.runtime = runtime;
        this.fileStore = fileStore;
        this.spool = spool;
        this.fileText = FileTextReader.chained(documentReader);
        this.ingestionWorkflow = ingestionWorkflow;
    }

    /**
     * The upload is kept in the file store first, as {@code uploader}'s file, and enters the store as that stored
     * file ({@link #ingestStoredFile}) — listed under Files, indexed once, attachable to chats.
     *
     * @param contentType the upload's media type, if it has one; {@code null} otherwise
     */
    public String ingestUpload(String storeName, String fileName, String contentType, InputStream content,
                               UserId uploader) throws IOException {
        StoredFile stored = fileStore.save(fileName, contentType, content, uploader.value());
        return ingestStoredFile(storeName, stored.id().value(), uploader);
    }

    /**
     * A file {@code reader} may read ({@link StoredFile#readableBy}), indexed once under its id and only listed where
     * it is indexed already. Anyone else's file is reported like a missing one: ingesting it would put its content
     * into a store the reader can search.
     *
     * @throws IllegalArgumentException for no such file, or one the reader may not read
     * @throws NotConfiguredException   without vector stores
     */
    public String ingestStoredFile(String storeName, String fileId, UserId reader) throws IOException {
        StoredFile stored = fileStore.find(FileId.of(fileId)).filter(file -> file.readableBy(reader.value()))
                .orElseThrow(() -> new IllegalArgumentException("No such file: " + fileId));
        Path target = spoolPath(storeName, Optional.ofNullable(stored.name()).orElse("upload.bin"));
        try (InputStream content = fileStore.content(stored.id())) {
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        }
        VectorStore store = vectorStoreService().getOrCreate(storeName, VectorStoreSpec.of());
        EntityRef ref = EntityRef.file(stored.id().value());
        if (store.isIndexed(ref)) {
            store.addMember(ref);
            return target.getFileName() + ": already indexed, now listed in '" + storeName + "'.";
        }
        return ingestSpooled(store, storeName, target, ref, Map.of("file_id", stored.id().value()));
    }

    /** Under a name no path can be smuggled in by; the directory is made. */
    private Path spoolPath(String storeName, String fileName) throws IOException {
        String safeName = Path.of(fileName).getFileName().toString().replaceAll("[^A-Za-z0-9._ -]", "_");
        Path dir = spool.directoryOf(storeName);
        Files.createDirectories(dir);
        return dir.resolve(safeName);
    }

    /**
     * Through the template's ingestion workflow, which is also given {@code workflowParams}, where it names one; else
     * read and ingested directly, embedded again only when its text or the chunker changes.
     */
    private String ingestSpooled(VectorStore store, String storeName, Path spooled, EntityRef ref,
                                 Map<String, Object> workflowParams) throws IOException {
        String safeName = spooled.getFileName().toString();
        Optional<String> workflowName = store.definition().ingestionWorkflow();
        if (workflowName.isPresent()) {
            Map<String, Object> params = new HashMap<>(workflowParams);
            params.put("file", spool.relativePath(spooled));
            params.put("store", storeName);
            return safeName + ": " + ingestionWorkflow.run(workflowName.get(), params);
        }
        return store.ingest(ref, safeName, fileText.read(spooled));
    }

    private VectorStoreService vectorStoreService() {
        return runtime.find(VectorStoreService.class).orElseThrow(() -> new NotConfiguredException("Vector stores"));
    }
}
