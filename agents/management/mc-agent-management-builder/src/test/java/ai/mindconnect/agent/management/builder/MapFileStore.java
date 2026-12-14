package ai.mindconnect.agent.management.builder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

/** A file store in memory, checking nothing itself. */
final class MapFileStore implements FileStore {

    private final Map<FileId, StoredFile> stored = new ConcurrentHashMap<>();
    private final Map<FileId, byte[]> contents = new ConcurrentHashMap<>();

    @Override
    public StoredFile save(String name, String contentType, InputStream content, String creator)
            throws IOException {
        FileId id = FileId.of("file-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        byte[] bytes = content.readAllBytes();
        StoredFile file = new StoredFile(id, name, contentType, bytes.length, Instant.now(), creator);
        stored.put(id, file);
        contents.put(id, bytes);
        return file;
    }

    @Override
    public Optional<StoredFile> find(FileId id) {
        return Optional.ofNullable(stored.get(id));
    }

    @Override
    public InputStream content(FileId id) throws IOException {
        byte[] bytes = contents.get(id);
        if (bytes == null) throw new IOException("No stored file with id '" + id + "'");
        return new ByteArrayInputStream(bytes);
    }

    @Override
    public List<StoredFile> list() {
        return new ArrayList<>(stored.values());
    }

    @Override
    public void delete(FileId id) {
        stored.remove(id);
        contents.remove(id);
    }
}
