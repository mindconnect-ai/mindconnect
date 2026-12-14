package ai.mindconnect.agent.chat.ui.file;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/** Chat UI: a stored file the caller's own chat holds as an attachment or shows in a message, none otherwise. */
public final class ChatFileAccess {

    private final FileStore fileStore;
    private final SessionManagement sessionManagement;
    private final SessionOwnership ownership;

    public ChatFileAccess(FileStore fileStore, SessionManagement sessionManagement, SessionOwnership ownership) {
        this.fileStore = fileStore;
        this.sessionManagement = sessionManagement;
        this.ownership = ownership;
    }

    public Optional<StoredFile> find(SessionId sessionId, UserId user, String fileId) {
        return referencedBySession(sessionId, user, fileId) ? fileStore.find(FileId.of(fileId)) : Optional.empty();
    }

    public InputStream content(StoredFile file) throws IOException {
        return fileStore.content(file.id());
    }

    private boolean referencedBySession(SessionId sessionId, UserId user, String fileId) {
        var session = ownership.findForWriting(sessionId, user).orElse(null);
        if (session == null) return false;
        if (session.attachments().stream().anyMatch(f -> f.id().filter(fileId::equals).isPresent())) return true;
        return sessionManagement.getMessages(sessionId).stream()
                .flatMap(m -> m.message().content().stream())
                .map(part -> part instanceof ContentPart.Image image ? image.source()
                        : part instanceof ContentPart.Document document ? document.source() : null)
                .anyMatch(source -> source instanceof ContentPart.MediaSource.FileId file
                        && fileId.equals(file.fileId()));
    }
}
