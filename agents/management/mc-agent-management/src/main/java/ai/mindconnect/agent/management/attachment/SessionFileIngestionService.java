package ai.mindconnect.agent.management.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Takes a file attached to a chat into the chat's vector store, for {@link DefaultSessionAttachmentService}. A stored file is
 * one entity whichever chats it is attached to: indexed once, then only listed in the next chat's store. It is cut
 * and embedded directly, as {@code vector_ingest_file} does, or run through the ingestion workflow the store's
 * template names ({@link IngestionWorkflow}, where the host has a workflow engine).
 */
final class SessionFileIngestionService {

    /** Why a document whose ingestion found nothing to index is not in the index. */
    static final String NO_TEXT = "no text was found in it — a scanned PDF has no text to index.";

    private final FileStore fileStore;
    private final PluginRegistry registry;
    /** Where a file is spooled for the workflow when the session has no directory of its own. */
    private final VectorStoreUploadSpool spool;

    SessionFileIngestionService(FileStore fileStore, PluginRegistry registry, VectorStoreUploadSpool spool) {
        this.fileStore = fileStore;
        this.registry = registry;
        this.spool = spool;
    }

    /**
     * Takes {@code stored} into the chat's {@code store}; where it is in already, it is only listed there.
     *
     * @param copy         the file's copy in the session's own directory, where the session has one
     * @param ownDirectory that directory, empty without a copy
     * @throws IllegalStateException where the workflow engine is missing, the workflow is not stored, its run
     *                               failed or found no text to index; the message says which
     */
    void ingest(VectorStore store, ManagedSession session, StoredFile stored, Optional<Path> copy,
                       Optional<Path> ownDirectory) throws IOException {
        EntityRef ref = EntityRef.file(stored.id().value());
        Optional<String> ingestionWorkflow = store.definition().ingestionWorkflow();
        if (ingestionWorkflow.isEmpty()) {
            ingestDirectly(store, ref, stored);
        } else if (store.isIndexed(ref)) {
            store.addMember(ref);
        } else {
            runIngestionWorkflow(ingestionWorkflow.get(), store.name(), session, stored, copy, ownDirectory);
            // The workflow indexes only the text it finds: a run that indexed nothing found none.
            if (!store.isIndexed(ref)) {
                throw new IllegalStateException(NO_TEXT);
            }
        }
    }

    /** Chunked as {@code vector_ingest_file} chunks; a stored file never changes, so it is cut again only when the chunker changes. */
    private void ingestDirectly(VectorStore store, EntityRef ref, StoredFile stored) throws IOException {
        if (store.isIngested(ref)) {
            store.addMember(ref);
            return;
        }
        String text;
        try (InputStream content = fileStore.content(stored.id())) {
            text = new String(content.readAllBytes(), StandardCharsets.UTF_8);
        }
        store.ingest(ref, stored.name(), text);
    }

    /**
     * The store's template is the authority: its workflow is read whoever uploads. The tool steps run on behalf of
     * this chat's user and session, the calls its upload store accepts, with paths relative to the session's
     * directory, so {@code uploads/<name>} also holds on an environment server.
     */
    private void runIngestionWorkflow(String workflowName, String storeName, ManagedSession session,
                                      StoredFile stored, Optional<Path> copy, Optional<Path> ownDirectory)
            throws IOException {
        IngestionWorkflow workflow = registry.find(IngestionWorkflow.class).orElseThrow(() ->
                new IllegalStateException("the workflow engine is not configured in this application."));
        if (copy.isPresent() && ownDirectory.isPresent()) {
            String file = ownDirectory.get().relativize(copy.get()).toString().replace('\\', '/');
            workflow.runInSession(workflowName, params(file, storeName, stored),
                    ToolCallScope.ofSession(session.userId(), session.id(), SessionDirectories.of(ownDirectory.get())));
        } else {
            workflow.runInSession(workflowName, params(spool.relativePath(spooled(storeName, stored)), storeName, stored),
                    ToolCallScope.ofSession(session.userId(), session.id()));
        }
    }

    /** A session without a directory of its own: the file is spooled under the tools base dir. */
    private Path spooled(String storeName, StoredFile stored) throws IOException {
        Path dir = spool.directoryOf(storeName);
        Files.createDirectories(dir);
        Path target = dir.resolve(stored.name());
        try (InputStream content = fileStore.content(stored.id())) {
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    private static Map<String, Object> params(String file, String storeName, StoredFile stored) {
        return Map.of("file", file, "store", storeName, "file_id", stored.id().value());
    }
}
