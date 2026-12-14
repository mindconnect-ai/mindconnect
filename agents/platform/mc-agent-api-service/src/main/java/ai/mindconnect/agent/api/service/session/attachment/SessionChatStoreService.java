package ai.mindconnect.agent.api.service.session.attachment;

import ai.mindconnect.agent.api.service.vectorstore.VectorStoreUploadSpool;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * What a session's own vector store holds of its attached files: the searchable chunks per file, and taking a detached
 * file off it. An entry is matched to its attached file by id, an older one, indexed as a document named by its path,
 * by name. Without vector stores, or before a session has a store, there is nothing to read or take off.
 */
public class SessionChatStoreService {

    private static final Logger log = LoggerFactory.getLogger(SessionChatStoreService.class);

    private final ManagementRuntime runtime;
    /** Where an older attach spooled a copy for a session without a directory of its own. */
    private final VectorStoreUploadSpool spool;

    public SessionChatStoreService(ManagementRuntime runtime, VectorStoreUploadSpool spool) {
        this.runtime = runtime;
        this.spool = spool;
    }

    /** The searchable chunks of the session's indexed files, by the attached file's id; empty when none is indexed. */
    public Map<String, Long> indexedChunks(ManagedSession session) {
        Optional<VectorStore> store = storeOf(session);
        if (store.isEmpty()) return Map.of();
        try {
            List<SessionAttachment> attached = session.attachments();
            Map<String, Long> chunks = new LinkedHashMap<>();
            for (var entity : store.get().findIndexedMembers()) {
                String fileId = attachedFileOf(entity.ref(), attached).flatMap(SessionAttachment::id)
                        .orElse(entity.ref().id());
                chunks.merge(fileId, entity.chunks(), Long::sum);
            }
            return chunks;
        } catch (RuntimeException e) {
            // Store unreadable — report "no attachments" rather than break the chat,
            // but say so: an empty list alone looks like data that was never there.
            log.warn("Vector store {} is unreadable, listing no attachments: {}", store.get().name(), e.getMessage());
        }
        return Map.of();
    }

    /**
     * Takes the attached file of that name off the session's store. An older copy spooled under the tools base dir
     * carries its directory in the id and goes too; a bare name is a copy in the session's directory, removed with
     * the session's uploads, never a file of that name in the base dir.
     */
    public void remove(ManagedSession session, String fileName) {
        Optional<VectorStore> found = storeOf(session);
        if (found.isEmpty()) return;
        VectorStore store = found.get();
        List<SessionAttachment> attached = session.attachments();
        for (EntityRef ref : store.members()) {
            if (attachedFileOf(ref, attached).filter(file -> file.name().equals(fileName)).isEmpty()) continue;
            store.removeMember(ref);
            spool.spooledFileOf(ref.id()).ifPresent(spooled -> {
                try {
                    Files.deleteIfExists(spooled);
                } catch (IOException ignored) {
                    // The entry is gone; a stale spool file is harmless.
                }
            });
        }
    }

    /** Empty without vector stores and before anything was attached. */
    private Optional<VectorStore> storeOf(ManagedSession session) {
        Optional<VectorStoreService> vectorStoreService = vectorStoreService();
        if (vectorStoreService.isEmpty()) return Optional.empty();
        String storeName = vectorStoreService.get().chatStoreName(session.id());
        if (vectorStoreService.get().findDefinition(storeName).isEmpty()) return Optional.empty();
        return Optional.of(vectorStoreService.get().get(storeName));
    }

    private Optional<VectorStoreService> vectorStoreService() {
        return runtime.find(VectorStoreService.class);
    }

    private static Optional<SessionAttachment> attachedFileOf(EntityRef ref, List<SessionAttachment> attached) {
        return attached.stream()
                .filter(file -> ref.type().equals(EntityType.FILE)
                        ? file.id().filter(ref.id()::equals).isPresent()
                        : file.name().equals(Path.of(ref.id()).getFileName().toString()))
                .findFirst();
    }
}
