package ai.mindconnect.agent.api.service.session.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * Attaching files to a chat session and detaching them, for the REST API and the chat UI alike; what the session's
 * store holds of them is read with {@link SessionChatStoreService}. Attaching a stored file is a copy into the session's own
 * directory ({@link SessionUploadCopyService}), ingestion into the session's vector store ({@link SessionFileIngestionService}), and
 * the tools to reach both switched on ({@link AttachmentToolActivationService}). What a deleted session's attachments leave behind goes with
 * {@link SessionFileCleanup}. Each session is worked on in the scope of the handle opened on it.
 *
 * <p>Vector stores are optional in a host application: attaching a document then reports a failed
 * {@link AttachResult}.
 */
public class SessionAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(SessionAttachmentService.class);

    public record AttachResult(StoredFile file, String store, boolean success, String message) {}

    private final FileStore fileStore;
    private final ManagementRuntime runtime;
    private final SessionFileIngestionService ingestion;
    private final SessionChatStoreService chatStore;
    private final SessionUploadCopyService uploadCopy;
    private final AttachmentToolActivationService tools;
    private final AttachmentRecordingService recorder;

    public SessionAttachmentService(FileStore fileStore, ManagementRuntime runtime, SessionFileIngestionService ingestion,
                                    SessionChatStoreService chatStore) {
        this.fileStore = fileStore;
        this.runtime = runtime;
        this.ingestion = ingestion;
        this.chatStore = chatStore;
        this.uploadCopy = new SessionUploadCopyService(fileStore, runtime);
        this.tools = new AttachmentToolActivationService(runtime);
        this.recorder = new AttachmentRecordingService(runtime);
    }

    /**
     * Stores the content as {@code owner}'s file and attaches it to the session ({@link #attach}): an upload of the
     * chat and of the REST API alike.
     */
    public AttachResult upload(ManagedSessionHandle session, String name, String contentType, InputStream content,
                               UserId owner) throws IOException {
        return attach(session, fileStore.save(name, contentType, content, owner.value()));
    }

    /**
     * Attaches a stored file to the session; it must be one the caller may read, since attaching puts its content in
     * front of the caller's model. Every file is copied into the session's directory, and everything but
     * an image is also ingested into its vector store. A failure comes back as the result — the chat shows it as a
     * toast — and is logged, since the toast is gone once it fades.
     */
    public AttachResult attach(ManagedSessionHandle session, StoredFile stored) {
        AttachResult result = attachOrSayWhyNot(session, stored);
        if (!result.success()) {
            log.warn("Attaching '{}' to session {} failed: {}", stored.name(), session.sessionId().value(),
                    result.message());
        }
        return result;
    }

    /**
     * Detaches the file of that name, the one a session holds under it; a file only named has no id. The chunks of a
     * stored file stay in the index for the other chats and stores that list it; the original in the file store is
     * untouched.
     */
    public void detach(ManagedSessionHandle session, String name) {
        String fileName = Path.of(name).getFileName().toString();
        ManagedSession attachedTo = session.getManagedSession();
        chatStore.remove(attachedTo, fileName);
        uploadCopy.delete(attachedTo, fileName);
        session.detachFile(fileName);
    }

    private AttachResult attachOrSayWhyNot(ManagedSessionHandle handle, StoredFile stored) {
        SessionAttachment attached = new SessionAttachment(Optional.of(stored.id().value()), stored.name(),
                Optional.ofNullable(stored.contentType()), stored.size(), Optional.empty());
        ManagedSession session;
        try {
            session = handle.getManagedSession();
        } catch (IllegalStateException gone) {
            return unknownSession(handle, stored);
        }
        if (attached.isImage()) {
            return attachImage(handle, session, stored, attached);
        }
        return vectorStoreService().map(stores -> attachDocument(handle, session, stored, attached, stores))
                .orElseGet(() -> new AttachResult(stored, null, false,
                        stored.name() + ": vector stores are not configured in this application."));
    }

    /**
     * An image is not indexed: it goes to the model with the next message. It is still copied, so the file tools can
     * reach it by path; a failed copy costs the path, not the attachment.
     */
    private AttachResult attachImage(ManagedSessionHandle handle, ManagedSession session, StoredFile stored,
                                     SessionAttachment attached) {
        Optional<Path> copy = Optional.empty();
        try {
            copy = uploadCopy.copy(session, stored);
        } catch (Exception e) {
            log.warn("Copying image '{}' into the directory of session {} failed, attaching it without a path: {}",
                    stored.name(), session.id().value(), e.getMessage());
        }
        SessionAttachment image = copy.map(path -> attached.withPath(path.toString())).orElse(attached);
        if (!recorder.record(handle, image, ownDirectoryOf(handle, copy))) {
            return unknownSession(handle, stored);
        }
        tools.switchOn(handle, image, copy);
        return new AttachResult(stored, null, true,
                stored.name() + " attached — it goes to the model with your next message.");
    }

    /**
     * A document is copied and ingested into the session's store, which is the chat's user's: the vector tools reach
     * it only on that user's behalf. A copy this attach puts down goes again when the attach fails: the chat lists
     * no file then, so nothing would ever take the copy away.
     */
    private AttachResult attachDocument(ManagedSessionHandle handle, ManagedSession session, StoredFile stored,
                                        SessionAttachment attached, VectorStoreService vectorStoreService) {
        VectorStore store = vectorStoreService.getOrCreateChatStore(session.id(), Optional.ofNullable(session.userId()));
        boolean copiedBefore = uploadCopy.exists(session, stored.name());
        Optional<Path> copy = Optional.empty();
        try {
            copy = uploadCopy.copy(session, stored);
            SessionAttachment document = copy.map(path -> attached.withPath(path.toString())).orElse(attached);
            Optional<Path> ownDirectory = ownDirectoryOf(handle, copy);
            ingestion.ingest(store, session, stored, copy, ownDirectory);
            if (!recorder.record(handle, document, ownDirectory)) {
                if (!copiedBefore) uploadCopy.discard(copy);
                return unknownSession(handle, stored);
            }
            tools.switchOn(handle, document, copy);
            return new AttachResult(stored, store.name(), true, stored.name() + " attached — the agent can now search it.");
        } catch (Exception e) {
            log.debug("Attaching '{}' to session {} threw", stored.name(), session.id().value(), e);
            if (!copiedBefore) uploadCopy.discard(copy);
            return new AttachResult(stored, store.name(), false, stored.name() + ": " + e.getMessage());
        }
    }

    /** The session's own directory, where the copy lies: only a session with a copy needs it. */
    private static Optional<Path> ownDirectoryOf(ManagedSessionHandle handle, Optional<Path> copy) {
        return copy.isEmpty() ? Optional.empty() : handle.getOwnDirectory().map(Path::of);
    }

    private static AttachResult unknownSession(ManagedSessionHandle session, StoredFile stored) {
        return new AttachResult(stored, null, false, stored.name() + ": unknown session " + session.sessionId());
    }

    private Optional<VectorStoreService> vectorStoreService() {
        return runtime.find(VectorStoreService.class);
    }
}
