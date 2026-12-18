package ai.mindconnect.namespace.access.check;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;

/**
 * A session's attached files as whoever the current work runs for may reach them: attaching and detaching need
 * {@link AccessAction#WRITE} on the session, asked before anything is stored, copied, ingested or deleted; reading
 * what it holds, the files it refers to included, needs {@link AccessAction#READ}. A session the current work may not read does not exist to it. The
 * access plugin decorates the registry's one with it ({@link AccessCheck}).
 */
final class AccessCheckedSessionAttachmentService implements SessionAttachmentService {

    private final SessionAttachmentService attachmentService;
    private final SessionGuard sessionGuard;

    AccessCheckedSessionAttachmentService(SessionAttachmentService attachmentService, SessionGuard sessionGuard) {
        this.attachmentService = attachmentService;
        this.sessionGuard = sessionGuard;
    }

    @Override
    public AttachResult upload(SessionId sessionId, String name, String contentType, InputStream content,
                               Indexing indexing) throws IOException {
        sessionGuard.require(sessionId, AccessAction.WRITE);
        return attachmentService.upload(sessionId, name, contentType, content, indexing);
    }

    @Override
    public Optional<AttachResult> attach(SessionId sessionId, FileId fileId, Indexing indexing) {
        sessionGuard.require(sessionId, AccessAction.WRITE);
        return attachmentService.attach(sessionId, fileId, indexing);
    }

    @Override
    public void detach(SessionId sessionId, String name) {
        sessionGuard.require(sessionId, AccessAction.WRITE);
        attachmentService.detach(sessionId, name);
    }

    @Override
    public Map<String, Long> getIndexedChunks(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return attachmentService.getIndexedChunks(sessionId);
    }

    @Override
    public Optional<StoredFile> findFile(SessionId sessionId, FileId fileId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return attachmentService.findFile(sessionId, fileId);
    }

    @Override
    public InputStream getContent(SessionId sessionId, FileId fileId) throws IOException {
        sessionGuard.require(sessionId, AccessAction.READ);
        return attachmentService.getContent(sessionId, fileId);
    }
}
