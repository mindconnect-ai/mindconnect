package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.file.AtomicFiles;
import ai.mindconnect.filerepo.PathLocks;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * One kind of vector-store record as JSON files of the namespace the current call works in:
 * {@code <dataDir>/<namespace>/vector-stores/<kind>/<key>.json}, the key from the record's name.
 *
 * <p>Several runtimes work on the same files — the app, each tool binding, an upload. Writes take the
 * file's JVM-wide lock ({@link PathLocks}), which lets a caller decide and write as one step
 * ({@link #locked}).
 */
final class JsonDirectory<T> {

    private static final Logger log = LoggerFactory.getLogger(JsonDirectory.class);

    private final Path dataDir;
    private final String kind;
    private final ScopeSupplier scope;
    private final ObjectMapper json;
    private final JavaType type;

    JsonDirectory(Path dataDir, String kind, ScopeSupplier scope, ObjectMapper json, JavaType type) {
        this.dataDir = dataDir;
        this.kind = kind;
        this.scope = scope;
        this.json = json;
        this.type = type;
    }

    /** The directory of the namespace the current call works in. */
    Path directory() {
        return dataDir.resolve(scope.namespace().value()).resolve("vector-stores").resolve(kind);
    }

    Path fileOf(String name) {
        return directory().resolve(VectorStoreDefinition.keyOf(name) + ".json");
    }

    List<T> findAll() {
        Path dir = directory();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<T> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                read(file).ifPresent(out::add);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    /** The names (keys) of the records there. */
    List<String> keys() {
        Path dir = directory();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".json")).sorted()
                    .map(f -> f.substring(0, f.length() - ".json".length())).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Optional<T> findById(String name) {
        return read(fileOf(name));
    }

    Optional<T> read(Path file) {
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(json.readValue(file.toFile(), type));
        } catch (IOException e) {
            log.warn("Skipping unreadable {}: {}", file, e.getMessage());
            return Optional.empty();
        }
    }

    void save(String name, T value) {
        Path file = fileOf(name);
        locked(file, () -> {
            write(file, value);
            return null;
        });
    }

    void deleteById(String name) {
        Path file = fileOf(name);
        locked(file, () -> Files.deleteIfExists(file));
    }

    void write(Path file, T value) throws IOException {
        AtomicFiles.write(file, out -> json.writerWithDefaultPrettyPrinter().writeValue(out, value));
    }

    static <R> R locked(Path file, PathLocks.Action<R> action) {
        try {
            return PathLocks.withLock(file, PathLocks.DEFAULT_TIMEOUT, action);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write " + file, e);
        }
    }
}
