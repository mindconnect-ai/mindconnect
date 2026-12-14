package ai.mindconnect.agent.api.service.session.attachment;

import ai.mindconnect.agent.api.service.vectorstore.VectorStoreUploadSpool;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.vectorstore.IngestionWorkflowService;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.workflow.execution.WorkflowResult;

/**
 * Takes a file attached to a chat into the chat's vector store, for {@link SessionAttachmentService}. A stored file is
 * one entity whichever chats it is attached to: indexed once, then only listed in the next chat's store. It is cut
 * and embedded directly, as {@code vector_ingest_file} does, or run through the ingestion workflow the store's
 * template names ({@link IngestionWorkflowService}).
 */
public class SessionFileIngestionService {

    private final FileStore fileStore;
    private final IngestionWorkflowService ingestionWorkflowService;
    /** Where a file is spooled for the workflow when the session has no directory of its own. */
    private final VectorStoreUploadSpool spool;

    public SessionFileIngestionService(FileStore fileStore, IngestionWorkflowService ingestionWorkflowService,
                                       VectorStoreUploadSpool spool) {
        this.fileStore = fileStore;
        this.ingestionWorkflowService = ingestionWorkflowService;
        this.spool = spool;
    }

    /**
     * Takes {@code stored} into the chat's {@code store}; where it is in already, it is only listed there.
     *
     * @param copy         the file's copy in the session's own directory, where the session has one
     * @param ownDirectory that directory, empty without a copy
     * @throws IllegalStateException where the workflow engine is missing, the workflow is not stored or its run
     *                               failed; the message says which
     */
    public void ingest(VectorStore store, ManagedSession session, StoredFile stored, Optional<Path> copy,
                       Optional<Path> ownDirectory) throws IOException {
        EntityRef ref = EntityRef.file(stored.id().value());
        Optional<String> ingestionWorkflow = store.definition().ingestionWorkflow();
        if (ingestionWorkflow.isEmpty()) {
            ingestDirectly(store, ref, stored);
        } else if (store.isIndexed(ref)) {
            store.addMember(ref);
        } else {
            runIngestionWorkflow(ingestionWorkflow.get(), store.name(), session, stored, copy, ownDirectory);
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
        WorkflowResult result;
        try {
            result = copy.isPresent() && ownDirectory.isPresent()
                    ? runOnSessionCopy(workflowName, storeName, session, stored, copy.get(), ownDirectory.get())
                    : runOnSpooledCopy(workflowName, storeName, session, stored);
        } catch (NotConfiguredException e) {
            throw new IllegalStateException("the workflow engine is not configured in this application.");
        }
        if (!result.isSuccess()) {
            throw new IllegalStateException("ingestion failed — " + result.failureMessage());
        }
    }

    private WorkflowResult runOnSessionCopy(String workflowName, String storeName, ManagedSession session,
                                            StoredFile stored, Path copy, Path sessionDir) {
        String file = sessionDir.relativize(copy).toString().replace('\\', '/');
        return ingestionWorkflowService.runInSession(workflowName,
                Map.of("file", file, "store", storeName, "file_id", stored.id().value()),
                ToolCallScope.ofSession(session.userId(), session.id(), SessionDirectories.of(sessionDir)));
    }

    /** A session without a directory of its own: the file is spooled under the tools base dir. */
    private WorkflowResult runOnSpooledCopy(String workflowName, String storeName, ManagedSession session,
                                            StoredFile stored) throws IOException {
        Path dir = spool.directoryOf(storeName);
        Files.createDirectories(dir);
        Path target = dir.resolve(stored.name());
        try (InputStream content = fileStore.content(stored.id())) {
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return ingestionWorkflowService.runInSession(workflowName,
                Map.of("file", spool.relativePath(target), "store", storeName,
                        "file_id", stored.id().value()),
                ToolCallScope.ofSession(session.userId(), session.id()));
    }
}
