package ai.mindconnect.agent.api.service.file;

import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * Finding a stored file a caller may read ({@link StoredFile#readableBy}) by its id, for the file endpoints
 * ({@link FileApiService}), the files a message carries and the files a chat attaches alike. Anything else
 * — someone else's file, an id that does not exist — is unknown, the two indistinguishable on purpose.
 */
public class ReadableFileService {

    private final FileStore fileStore;

    public ReadableFileService(FileStore fileStore) {
        this.fileStore = fileStore;
    }

    /** Empty for someone else's file, a missing one, or a value no file id can have. */
    public Optional<StoredFile> find(String id, UserId caller) {
        FileId fileId;
        try {
            fileId = FileId.of(id);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        return fileStore.find(fileId).filter(file -> file.readableBy(caller.value()));
    }
}
