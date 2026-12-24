package ai.mindconnect.agent.api.service.file;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * Stored files as the REST API serves them, for the user bound on the thread: an upload is theirs, and the runtime's
 * file store answers only with what they may reach; a value no file id can have is unknown.
 */
public class FileApiService {

    private final FileStore fileStore;
    private final ManagementRuntime runtime;

    public FileApiService(FileStore fileStore, ManagementRuntime runtime) {
        this.fileStore = fileStore;
        this.runtime = runtime;
    }

    public StoredFile upload(String filename, String contentType, InputStream content) throws IOException {
        UserId user = runtime.scope().user();
        return fileStore.save(filename, contentType, content, user == null ? null : user.value());
    }

    public List<StoredFile> getFiles() {
        return fileStore.list();
    }

    public Optional<StoredFile> findFile(String id) {
        return fileIdOf(id).flatMap(fileStore::find);
    }

    /** Where the caller's file is used; empty for a file the caller cannot read. */
    public Optional<FileUsageView> usage(String id) {
        return findFile(id).map(file -> FileUsageView.of(file.id().value(),
                new FileUsageService(runtime).of(runtime.scope().user())));
    }

    public record FileContent(StoredFile file, InputStream content) {}

    public Optional<FileContent> content(String id) throws IOException {
        Optional<StoredFile> found = findFile(id);
        if (found.isEmpty()) return Optional.empty();
        return Optional.of(new FileContent(found.get(), fileStore.content(found.get().id())));
    }

    /** @return false where the file is unknown to the caller or stays, as one they may read but did not store */
    public boolean delete(String id) throws IOException {
        Optional<StoredFile> found = findFile(id);
        if (found.isEmpty()) {
            return false;
        }
        fileStore.delete(found.get().id());
        return fileStore.find(found.get().id()).isEmpty();
    }

    /** Empty for a value no file id can have. */
    public static Optional<FileId> fileIdOf(String id) {
        try {
            return Optional.of(FileId.of(id));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
