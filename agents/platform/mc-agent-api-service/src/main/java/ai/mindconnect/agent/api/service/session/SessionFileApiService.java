package ai.mindconnect.agent.api.service.session;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.api.service.file.FileApiService;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService.AttachResult;
import ai.mindconnect.agent.api.service.session.attachment.SessionChatStoreService;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * The files of a chat session in the REST API, one method per endpoint, on a handle the runtime opens for the
 * caller. Attaching and detaching copy, index and delete before the session records it, so the runtime's access
 * guard is asked for {@code WRITE} first; a session the runtime does not show is refused as not found.
 */
public class SessionFileApiService {

    private final ManagementRuntime runtime;
    private final ScopeSupplier scope;
    private final SessionAttachmentService attachmentService;
    private final SessionChatStoreService chatStore;
    private final FileStore fileStore;

    public SessionFileApiService(ManagementRuntime runtime, ScopeSupplier scope,
                                 SessionAttachmentService attachmentService, SessionChatStoreService chatStore,
                                 FileStore fileStore) {
        this.runtime = runtime;
        this.scope = scope;
        this.attachmentService = attachmentService;
        this.chatStore = chatStore;
        this.fileStore = fileStore;
    }

    public AttachResult uploadAndAttach(SessionId sessionId, String name, String contentType, InputStream content)
            throws IOException {
        return attachmentService.upload(openForWriting(sessionId), name, contentType, content, scope.get().user());
    }

    public Optional<AttachResult> attachExisting(SessionId sessionId, String fileId) {
        ManagedSessionHandle session = openForWriting(sessionId);
        return FileApiService.fileIdOf(fileId).flatMap(fileStore::find).map(stored -> attachmentService.attach(session, stored));
    }

    public List<AttachedFile> listAttachments(SessionId sessionId) {
        ManagedSession attachedTo = open(sessionId).getManagedSession();
        Map<String, Long> chunksByFile = chatStore.indexedChunks(attachedTo);
        return attachedTo.attachments().stream().map(file -> AttachedFile.of(file, chunksByFile)).toList();
    }

    public void detach(SessionId sessionId, String name) {
        attachmentService.detach(openForWriting(sessionId), name);
    }

    private ManagedSessionHandle openForWriting(SessionId sessionId) {
        ManagedSessionHandle session = open(sessionId);
        ManagedSession found = session.getManagedSession();
        runtime.accessGuard().require(AccessAction.WRITE, AccessResource.Session.of(found.id(), found.userId()));
        return session;
    }

    private ManagedSessionHandle open(SessionId sessionId) {
        return runtime.openExistingSession(sessionId).orElseThrow(RequestRefusedException::noSuchSession);
    }
}
