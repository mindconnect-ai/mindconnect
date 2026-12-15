package ai.mindconnect.agent.management.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ContentPart.MediaSource;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.in.SessionWorkspaceManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * {@link SessionAttachmentService} on the registry's file store and sessions, for whoever the current work runs for.
 * Attaching a stored file is a copy into the session's own directory ({@link SessionUploadCopyService}), where chosen
 * ingestion into the session's vector store ({@link SessionFileIngestionService}), and the tools to reach it switched
 * on ({@link AttachmentToolActivationService}); what the store holds is read with {@link SessionChatStoreService}. A
 * file the session refers to is read as the system, once the reference is found.
 */
final class DefaultSessionAttachmentService implements SessionAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(DefaultSessionAttachmentService.class);

    private final FileStore fileStore;
    private final PluginRegistry registry;
    private final SessionFileIngestionService ingestion;
    private final SessionChatStoreService chatStore;
    private final SessionUploadCopyService uploadCopy;
    private final AttachmentToolActivationService toolActivation;
    private final AttachmentRecordingService recorder;

    DefaultSessionAttachmentService(FileStore fileStore, PluginRegistry registry, VectorStoreUploadSpool spool) {
        this.fileStore = fileStore;
        this.registry = registry;
        this.ingestion = new SessionFileIngestionService(fileStore, registry, spool);
        this.chatStore = new SessionChatStoreService(registry, spool);
        this.uploadCopy = new SessionUploadCopyService(fileStore, registry);
        this.toolActivation = new AttachmentToolActivationService(registry);
        this.recorder = new AttachmentRecordingService();
    }

    @Override
    public AttachResult upload(SessionId sessionId, String name, String contentType, InputStream content,
                               Indexing indexing) throws IOException {
        sessionManagement().getSession(sessionId);
        UserId owner = scope().get().user();
        StoredFile stored = fileStore.save(name, contentType, content, owner == null ? null : owner.value());
        return attach(sessionId, stored, indexing);
    }

    @Override
    public Optional<AttachResult> attach(SessionId sessionId, FileId fileId, Indexing indexing) {
        sessionManagement().getSession(sessionId);
        return fileStore.find(fileId).map(stored -> attach(sessionId, stored, indexing));
    }

    @Override
    public void detach(SessionId sessionId, String name) {
        String fileName = Path.of(name).getFileName().toString();
        ManagedSession attachedTo = sessionManagement().getSession(sessionId);
        chatStore.remove(attachedTo, fileName);
        uploadCopy.delete(attachedTo, fileName);
        sessionManagement().detachFile(sessionId, fileName);
    }

    @Override
    public Map<String, Long> getIndexedChunks(SessionId sessionId) {
        return chatStore.indexedChunks(sessionManagement().getSession(sessionId));
    }

    @Override
    public Optional<StoredFile> findFile(SessionId sessionId, FileId fileId) {
        return refersTo(sessionId, fileId) ? scope().callAsSystem(() -> fileStore.find(fileId)) : Optional.empty();
    }

    @Override
    public InputStream getContent(SessionId sessionId, FileId fileId) throws IOException {
        if (!refersTo(sessionId, fileId)) {
            throw new NoSuchFileException(fileId.value());
        }
        try {
            return scope().callAsSystem(() -> {
                try {
                    return fileStore.content(fileId);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private boolean refersTo(SessionId sessionId, FileId fileId) {
        ManagedSession session = sessionManagement().getSession(sessionId);
        String id = fileId.value();
        if (session.attachments().stream().anyMatch(attached -> attached.id().filter(id::equals).isPresent())) {
            return true;
        }
        return sessionManagement().getMessages(sessionId).stream()
                .flatMap(message -> message.message().content().stream())
                .map(part -> part instanceof ContentPart.Image image ? image.source()
                        : part instanceof ContentPart.Document document ? document.source() : null)
                .anyMatch(source -> source instanceof MediaSource.FileId file && id.equals(file.fileId()));
    }

    /** A failure is logged as well: the chat shows it as a toast, which is gone once it fades. */
    private AttachResult attach(SessionId sessionId, StoredFile stored, Indexing indexing) {
        AttachResult result = attachOrSayWhyNot(sessionId, stored, indexing);
        if (!result.success()) {
            log.warn("Attaching '{}' to session {} failed: {}", stored.name(), sessionId.value(), result.message());
        }
        return result;
    }

    private AttachResult attachOrSayWhyNot(SessionId sessionId, StoredFile stored, Indexing indexing) {
        SessionAttachment attached = new SessionAttachment(Optional.of(stored.id().value()), stored.name(),
                Optional.ofNullable(stored.contentType()), stored.size(), Optional.empty(), false);
        Optional<ManagedSession> session = sessionManagement().findSession(sessionId);
        if (session.isEmpty()) {
            return unknownSession(sessionId, stored);
        }
        if (attached.isImage()) {
            return attachImage(session.get(), stored, attached);
        }
        return attachDocument(session.get(), stored, attached,
                indexing == Indexing.AS_AGENT ? indexingOfAgent(session.get()) : indexing);
    }

    /**
     * An image is not indexed: it goes to the model with the next message. It is still copied, so the file tools can
     * reach it by path; a failed copy costs the path, not the attachment.
     */
    private AttachResult attachImage(ManagedSession session, StoredFile stored, SessionAttachment attached) {
        Optional<Path> copy = Optional.empty();
        try {
            copy = uploadCopy.copy(session, stored);
        } catch (Exception e) {
            log.warn("Copying image '{}' into the directory of session {} failed, attaching it without a path: {}",
                    stored.name(), session.id().value(), e.getMessage());
        }
        SessionAttachment image = copy.map(path -> attached.withPath(path.toString())).orElse(attached);
        if (!recorder.record(sessionManagement(), session.id(), image, ownDirectoryOf(session.id(), copy))) {
            return unknownSession(session.id(), stored);
        }
        toolActivation.switchOn(session.id(), image, copy);
        return new AttachResult(stored, null, true,
                stored.name() + " attached — it goes to the model with your next message.");
    }

    /**
     * A document is copied, and with {@link Indexing#SEARCH_INDEX} ingested into the session's store, which is the
     * chat's user's: the vector tools reach it only on that user's behalf. An ingestion that fails costs the index,
     * not the attachment: the agent still reads the copy, and the result says why search does not find it. A copy
     * this attach puts down goes again when the attach itself fails: the chat lists no file then, so nothing would
     * ever take the copy away.
     */
    private AttachResult attachDocument(ManagedSession session, StoredFile stored, SessionAttachment attached,
                                        Indexing indexing) {
        boolean copiedBefore = uploadCopy.exists(session, stored.name());
        Optional<Path> copy = Optional.empty();
        try {
            copy = uploadCopy.copy(session, stored);
            SessionAttachment document = copy.map(path -> attached.withPath(path.toString())).orElse(attached);
            Optional<Path> ownDirectory = ownDirectoryOf(session.id(), copy);
            String store = null;
            String notIndexedBecause = null;
            if (indexing == Indexing.SEARCH_INDEX) {
                try {
                    store = index(session, stored, copy, ownDirectory);
                    document = document.withIndexed(true);
                } catch (Exception e) {
                    log.warn("Indexing '{}' for session {} failed, attaching it unindexed: {}", stored.name(),
                            session.id().value(), e.getMessage());
                    log.debug("Indexing '{}' threw", stored.name(), e);
                    notIndexedBecause = e.getMessage();
                }
            }
            if (!recorder.record(sessionManagement(), session.id(), document, ownDirectory)) {
                if (!copiedBefore) uploadCopy.discard(copy);
                return unknownSession(session.id(), stored);
            }
            toolActivation.switchOn(session.id(), document, copy);
            return new AttachResult(stored, store, true, attachedMessage(stored, document, notIndexedBecause));
        } catch (Exception e) {
            log.debug("Attaching '{}' to session {} threw", stored.name(), session.id().value(), e);
            if (!copiedBefore) uploadCopy.discard(copy);
            return new AttachResult(stored, null, false, stored.name() + ": " + e.getMessage());
        }
    }

    /** Ingests the document into the session's store and names the store. */
    private String index(ManagedSession session, StoredFile stored, Optional<Path> copy, Optional<Path> ownDirectory)
            throws IOException {
        VectorStoreService vectorStoreService = vectorStoreService().orElseThrow(() ->
                new IllegalStateException("vector stores are not configured in this application."));
        VectorStore store = vectorStoreService.getOrCreateChatStore(session.id(), Optional.ofNullable(session.userId()));
        ingestion.ingest(store, session, stored, copy, ownDirectory);
        return store.name();
    }

    private static String attachedMessage(StoredFile stored, SessionAttachment document, String notIndexedBecause) {
        if (document.indexed()) {
            return stored.name() + " attached — the agent can now search it.";
        }
        if (notIndexedBecause != null) {
            return stored.name() + " attached — the agent can read it, but it is not in the search index: "
                    + notIndexedBecause;
        }
        return stored.name() + " attached — the agent can read it.";
    }

    /** What the session's stored agent says for the uploads to its chats; read as the system, as it is a setting. */
    private Indexing indexingOfAgent(ManagedSession session) {
        return session.agentId()
                .flatMap(agentId -> scope().callAsSystem(() -> agentManagement().findAgentById(agentId)))
                .map(agent -> Indexing.ofAgent(agent.definition().metadata()))
                .orElse(Indexing.NONE);
    }

    /** The session's own directory, where the copy lies: only a session with a copy needs it. */
    private Optional<Path> ownDirectoryOf(SessionId sessionId, Optional<Path> copy) {
        return copy.isEmpty() ? Optional.empty()
                : registry.get(SessionWorkspaceManagement.class).getOwnDirectory(sessionId).map(Path::of);
    }

    private static AttachResult unknownSession(SessionId sessionId, StoredFile stored) {
        return new AttachResult(stored, null, false, stored.name() + ": unknown session " + sessionId);
    }

    private SessionManagement sessionManagement() {
        return registry.get(SessionManagement.class);
    }

    private AgentManagement agentManagement() {
        return registry.get(AgentManagement.class);
    }

    private ScopeSupplier scope() {
        return registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local);
    }

    private Optional<VectorStoreService> vectorStoreService() {
        return registry.find(VectorStoreService.class);
    }
}
