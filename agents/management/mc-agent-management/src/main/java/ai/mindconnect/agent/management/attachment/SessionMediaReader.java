package ai.mindconnect.agent.management.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart.MediaSource;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The content of a file a session's message refers to, read through the {@link SessionAttachmentService}: whoever
 * may read the session gets it, whoever owns the file. A file the session does not refer to, and a call outside a
 * session, go to the reader it wraps.
 */
final class SessionMediaReader implements MediaReader {

    private static final Logger log = LoggerFactory.getLogger(SessionMediaReader.class);

    private final MediaReader fileReader;
    private final PluginRegistry registry;

    SessionMediaReader(MediaReader fileReader, PluginRegistry registry) {
        this.fileReader = fileReader;
        this.registry = registry;
    }

    @Override
    public Optional<MediaSource.Inline> read(SessionId sessionId, MediaSource.FileId file) {
        return Optional.ofNullable(sessionId).flatMap(session -> readOf(session, FileId.of(file.fileId())))
                .or(() -> fileReader.read(sessionId, file));
    }

    private Optional<MediaSource.Inline> readOf(SessionId sessionId, FileId fileId) {
        SessionAttachmentService attachmentService = registry.get(SessionAttachmentService.class);
        try {
            Optional<StoredFile> stored = attachmentService.findFile(sessionId, fileId);
            if (stored.isEmpty()) {
                return Optional.empty();
            }
            try (InputStream content = attachmentService.getContent(sessionId, fileId)) {
                return Optional.of(new MediaSource.Inline(
                        Base64.getEncoder().encodeToString(content.readAllBytes()), stored.get().contentType()));
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not read file {} of session {}: {}", fileId, sessionId.value(), e.getMessage());
            return Optional.empty();
        }
    }
}
