package ai.mindconnect.agent.api.service.file;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * Stored files as the REST API serves them, for the user bound on the thread: a file belongs to whoever uploaded it,
 * the list holds their own, a file by id is one they may read ({@link ReadableFileService}), only its creator
 * deletes it. The file store checks no access, so this does; anything else comes back empty.
 */
public class FileApiService {

    private final FileStore fileStore;
    private final ReadableFileService readableFileService;

    public FileApiService(FileStore fileStore, ReadableFileService readableFileService) {
        this.fileStore = fileStore;
        this.readableFileService = readableFileService;
    }

    public StoredFile upload(String filename, String contentType, InputStream content) throws IOException {
        return fileStore.save(filename, contentType, content, readableFileService.userValue());
    }

    public List<StoredFile> getFiles() {
        String user = readableFileService.userValue();
        return fileStore.list().stream().filter(file -> file.createdBy(user)).toList();
    }

    public Optional<StoredFile> findFile(String id) {
        return readableFileService.find(id);
    }

    public record FileContent(StoredFile file, InputStream content) {}

    public Optional<FileContent> content(String id) throws IOException {
        Optional<StoredFile> found = readableFileService.find(id);
        if (found.isEmpty()) return Optional.empty();
        return Optional.of(new FileContent(found.get(), fileStore.content(found.get().id())));
    }

    public boolean delete(String id) throws IOException {
        String user = readableFileService.userValue();
        Optional<StoredFile> own = readableFileService.find(id).filter(file -> file.createdBy(user));
        if (own.isEmpty()) {
            return false;
        }
        fileStore.delete(own.get().id());
        return true;
    }
}
