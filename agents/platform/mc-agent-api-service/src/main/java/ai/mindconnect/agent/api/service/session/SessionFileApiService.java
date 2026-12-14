package ai.mindconnect.agent.api.service.session;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService.AttachResult;
import ai.mindconnect.agent.api.service.session.attachment.SessionChatStoreService;
import ai.mindconnect.agent.api.service.file.ReadableFileService;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;

/**
 * The files of a chat session in the REST API, one method per endpoint: each opens the session for the caller first
 * ({@link SessionAccess#openOrRefuse}), refusing as that does, and then attaches ({@link SessionAttachmentService}), lists
 * or detaches.
 */
public class SessionFileApiService {

    private final SessionAccess sessionAccess;
    private final SessionAttachmentService attachments;
    private final SessionChatStoreService chatStore;
    private final ReadableFileService readableFiles;

    public SessionFileApiService(SessionAccess sessionAccess, SessionAttachmentService attachments,
                                 SessionChatStoreService chatStore, ReadableFileService readableFiles) {
        this.sessionAccess = sessionAccess;
        this.attachments = attachments;
        this.chatStore = chatStore;
        this.readableFiles = readableFiles;
    }

    /** Stored as the caller's file first. */
    public AttachResult uploadAndAttach(SessionId sessionId, String name, String contentType, InputStream content,
                                        UserId caller) throws IOException {
        ManagedSessionHandle session = sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE);
        return attachments.upload(session, name, contentType, content, caller);
    }

    /**
     * The file must be one the caller may read: attaching puts its content in front of the caller's model.
     *
     * @return empty for an id unknown or unreadable to the caller, or one no file can have
     */
    public Optional<AttachResult> attachExisting(SessionId sessionId, String fileId, UserId caller) {
        ManagedSessionHandle session = sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE);
        return readableFiles.find(fileId, caller).map(stored -> attachments.attach(session, stored));
    }

    /** In attach order, images included, each with its searchable chunks. */
    public List<AttachedFile> listAttachments(SessionId sessionId, UserId caller) {
        ManagedSessionHandle session = sessionAccess.openOrRefuse(sessionId, caller, AccessAction.READ);
        ManagedSession attachedTo = session.getManagedSession();
        Map<String, Long> chunksByFile = chatStore.indexedChunks(attachedTo);
        return attachedTo.attachments().stream()
                .map(file -> AttachedFile.of(file, chunksByFile)).toList();
    }

    public void detach(SessionId sessionId, String name, UserId caller) {
        attachments.detach(sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE), name);
    }
}
