package ai.mindconnect.user.adapter.file;

import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import ai.mindconnect.filerepo.FileRepoException;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * One installation-wide directory {@code <storageDir>/system/<dir>} of indented JSON documents, one per key,
 * on mc-file-repo {@link DocumentDirectory}. Reading is lenient: an unreadable file is skipped with a warning, so one
 * broken user record does not take every other user down with it.
 */
final class SystemDocumentDirectory<T> {

    private static final Logger log = LoggerFactory.getLogger(SystemDocumentDirectory.class);

    private final FileRepo repo;
    private final String dir;
    private final DocumentDirectory<String, T> directory;

    /** @param dir the directory under {@code system}; a key may hold a sub-directory, as in {@code <user>/<scope>} */
    SystemDocumentDirectory(Path storageDir, String dir, Class<T> type, JsonMapperFactory json) {
        ObjectMapper mapper = json.create()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.repo = FileRepo.open(storageDir, FileRepo.SYSTEM_PARTITION);
        this.dir = dir;
        this.directory = DocumentDirectory.of(type)
                .path((String key) -> dir + "/" + key + ".json")
                .prettyPrint()
                .build(repo, mapper);
    }

    Optional<T> findById(String key) {
        try {
            return directory.findById(key);
        } catch (FileRepoException e) {
            log.warn("Skipping unreadable {}: {}", directory.pathOf(key), e.getMessage());
            return Optional.empty();
        }
    }

    List<T> findAll() {
        return findAll(null);
    }

    /** Every readable document directly in {@code <dir>/<subDir>}, or in {@code <dir>} when {@code subDir} is null. */
    List<T> findAll(String subDir) {
        String prefix = subDir == null ? "" : subDir + "/";
        List<T> found = new ArrayList<>();
        for (Path file : list(repo.resolve(dir + "/" + prefix))) {
            String name = file.getFileName().toString();
            if (name.endsWith(".json") && !name.startsWith(".") && Files.isRegularFile(file)) {
                findById(prefix + name.substring(0, name.length() - ".json".length())).ifPresent(found::add);
            }
        }
        return found;
    }

    void save(String key, T document) {
        directory.save(key, document);
    }

    /** Reads, changes and writes the document under its file's write lock; nothing when there is none. */
    void update(String key, UnaryOperator<T> change) {
        directory.update(key, change);
    }

    void deleteById(String key) {
        directory.deleteById(key);
    }

    private static List<Path> list(Path directory) {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.sorted().toList();
        } catch (NoSuchFileException e) {
            return List.of();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not list " + directory, e);
        }
    }
}
