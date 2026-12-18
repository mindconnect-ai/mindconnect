package ai.mindconnect.namespace.access.check;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * The stored files as whoever the current work runs for may reach them: a file belongs to the user who stored it.
 * A user finds and reads what {@link StoredFile#readableBy} allows them, lists and deletes their own, and stores
 * files for themselves or for nobody; the system reaches every file. A file the current work may not read does
 * not exist to it: it is not found, its content is refused as for an unknown id, and deleting it changes nothing.
 * Storing a file for another user is refused with {@link IllegalArgumentException}. The access plugin decorates
 * the registry's file store with it ({@link AccessCheck}).
 */
final class AccessCheckedFileStore implements FileStore {

    private final FileStore fileStore;
    private final ScopeSupplier scope;

    AccessCheckedFileStore(FileStore fileStore, ScopeSupplier scope) {
        this.fileStore = fileStore;
        this.scope = scope;
    }

    @Override
    public StoredFile save(String name, String contentType, InputStream content, String creator) throws IOException {
        Scope current = scope.get();
        if (creator != null && !current.isSystem() && !creator.equals(userOf(current))) {
            throw new IllegalArgumentException("A file can only be stored for the user storing it");
        }
        return fileStore.save(name, contentType, content, creator);
    }

    @Override
    public Optional<StoredFile> find(FileId id) {
        Scope current = scope.get();
        return fileStore.find(id).filter(file -> current.isSystem() || file.readableBy(userOf(current)));
    }

    @Override
    public InputStream content(FileId id) throws IOException {
        if (find(id).isEmpty()) {
            throw new IOException("No stored file with id '" + id + "'");
        }
        return fileStore.content(id);
    }

    @Override
    public List<StoredFile> list() {
        Scope current = scope.get();
        if (current.isSystem()) {
            return fileStore.list();
        }
        String user = userOf(current);
        return user == null ? List.of() : fileStore.list().stream().filter(file -> file.createdBy(user)).toList();
    }

    @Override
    public void delete(FileId id) throws IOException {
        Scope current = scope.get();
        if (current.isSystem() || fileStore.find(id).filter(file -> file.createdBy(userOf(current))).isPresent()) {
            fileStore.delete(id);
        }
    }

    private static String userOf(Scope current) {
        UserId user = current.user();
        return user == null ? null : user.value();
    }
}
