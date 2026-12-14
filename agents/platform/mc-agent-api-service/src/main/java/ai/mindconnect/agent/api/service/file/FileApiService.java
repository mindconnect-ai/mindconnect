package ai.mindconnect.agent.api.service.file;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;

/**
 * Stored files as the REST API serves them: upload once, reference the id from chats and vector stores.
 *
 * <p>A file belongs to the caller who uploaded it, its {@link StoredFile#creator() creator}: the list holds the
 * caller's own files and nothing else; a file by id answers the creator, and for a file without a creator whoever
 * holds its id ({@link StoredFile#readableBy}), because chats and transcripts reference those by id; only the
 * creator deletes. Anything else — someone else's file, an id that does not exist — comes back empty, the two
 * indistinguishable on purpose.
 */
public class FileApiService {

    private final FileStore fileStore;
    private final ReadableFileService readableFiles;

    public FileApiService(FileStore fileStore, ReadableFileService readableFiles) {
        this.fileStore = fileStore;
        this.readableFiles = readableFiles;
    }

    /** Stores the content as the caller's file. */
    public StoredFile upload(String filename, String contentType, InputStream content, UserId caller)
            throws IOException {
        return fileStore.save(filename, contentType, content, caller.value());
    }

    /** The caller's own files. */
    public List<StoredFile> getFiles(UserId caller) {
        return fileStore.list().stream().filter(file -> file.createdBy(caller.value())).toList();
    }

    /** The file the caller may read; empty for someone else's, a missing one, or a value no file id can have. */
    public Optional<StoredFile> findFile(String id, UserId caller) {
        return readableFiles.find(id, caller);
    }

    /** A file the caller may read, with its content to stream; the caller closes the stream. */
    public record FileContent(StoredFile file, InputStream content) {}

    /** @return empty for an id unknown or unreadable to the caller */
    public Optional<FileContent> content(String id, UserId caller) throws IOException {
        Optional<StoredFile> found = readableFiles.find(id, caller);
        if (found.isEmpty()) return Optional.empty();
        return Optional.of(new FileContent(found.get(), fileStore.content(found.get().id())));
    }

    /**
     * Deletes the caller's file.
     *
     * @return whether the caller had uploaded one of that id; false for a value no file id can have
     */
    public boolean delete(String id, UserId caller) throws IOException {
        Optional<StoredFile> own = readableFiles.find(id, caller).filter(file -> file.createdBy(caller.value()));
        if (own.isEmpty()) {
            return false;
        }
        fileStore.delete(own.get().id());
        return true;
    }
}
