package ai.mindconnect.agent.api.service.session;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.api.service.file.FileApiService;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.AttachResult;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;

/**
 * The files of a chat session in the REST API, one runtime call per endpoint for whoever is bound on the thread; the
 * runtime checks the session's rights before it stores, copies, indexes or deletes anything, and a session the
 * caller may not see is refused as not found.
 */
public class SessionFileApiService {

    private final ManagementRuntime runtime;

    public SessionFileApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public AttachResult uploadAndAttach(SessionId sessionId, String name, String contentType, InputStream content,
                                        Indexing indexing) throws IOException {
        requireSession(sessionId);
        return attachmentService().upload(sessionId, name, contentType, content, indexing);
    }

    public Optional<AttachResult> attachExisting(SessionId sessionId, String fileId, Indexing indexing) {
        requireSession(sessionId);
        return FileApiService.fileIdOf(fileId).flatMap(id -> attachmentService().attach(sessionId, id, indexing));
    }

    public List<AttachedFile> listAttachments(SessionId sessionId) {
        ManagedSession attachedTo = requireSession(sessionId);
        Map<String, Long> chunksByFile = attachmentService().getIndexedChunks(sessionId);
        return attachedTo.attachments().stream().map(file -> AttachedFile.of(file, chunksByFile)).toList();
    }

    public void detach(SessionId sessionId, String name) {
        requireSession(sessionId);
        attachmentService().detach(sessionId, name);
    }

    private ManagedSession requireSession(SessionId sessionId) {
        return runtime.sessionManagement().findSession(sessionId).orElseThrow(RequestRefusedException::noSuchSession);
    }

    private SessionAttachmentService attachmentService() {
        return runtime.find(SessionAttachmentService.class)
                .orElseThrow(() -> new NotConfiguredException("Session attachments"));
    }
}
