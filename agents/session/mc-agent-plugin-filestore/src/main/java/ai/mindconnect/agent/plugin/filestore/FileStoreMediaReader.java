package ai.mindconnect.agent.plugin.filestore;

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
import ai.mindconnect.filestore.port.out.FileStore;

/** The content of a file a message refers to, from the application's file store, as the current user may read it. */
final class FileStoreMediaReader implements MediaReader {

    private static final Logger log = LoggerFactory.getLogger(FileStoreMediaReader.class);

    private final FileStore fileStore;

    FileStoreMediaReader(FileStore fileStore) {
        this.fileStore = fileStore;
    }

    @Override
    public Optional<MediaSource.Inline> read(SessionId sessionId, MediaSource.FileId file) {
        FileId id = FileId.of(file.fileId());
        return fileStore.find(id).flatMap(stored -> {
            try (InputStream content = fileStore.content(id)) {
                return Optional.of(new MediaSource.Inline(
                        Base64.getEncoder().encodeToString(content.readAllBytes()), stored.contentType()));
            } catch (IOException e) {
                log.warn("Could not read file {} ({}): {}", id, stored.name(), e.getMessage());
                return Optional.empty();
            }
        });
    }
}
