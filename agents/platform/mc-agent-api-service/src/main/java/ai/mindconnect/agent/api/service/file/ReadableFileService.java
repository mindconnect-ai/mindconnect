package ai.mindconnect.agent.api.service.file;

import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * A stored file the user bound on the thread may read ({@link StoredFile#readableBy}), by its id: the file store
 * checks no access, so this does. Someone else's file and an id that does not exist are alike unknown.
 */
public class ReadableFileService {

    private final FileStore fileStore;
    private final ScopeSupplier scope;

    public ReadableFileService(FileStore fileStore, ScopeSupplier scope) {
        this.fileStore = fileStore;
        this.scope = scope;
    }

    public Optional<StoredFile> find(String id) {
        FileId fileId;
        try {
            fileId = FileId.of(id);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        String user = userValue();
        return fileStore.find(fileId).filter(file -> file.readableBy(user));
    }

    String userValue() {
        UserId user = scope.get().user();
        return user == null ? null : user.value();
    }
}
