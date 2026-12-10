package ai.mindconnect.filerepo;

import ai.mindconnect.common.util.AtomicFiles;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

/** Reads and writes the JSON files of one type, under a path lock, for {@link DocumentDirectory} and {@link RecordLog}. */
final class JsonFiles<V> {

    private final ObjectReader reader;
    private final ObjectWriter writer;
    private final Duration lockTimeout;
    private final String noun;

    JsonFiles(ObjectMapper mapper, Class<V> type, boolean prettyPrint, Duration lockTimeout, String noun) {
        this.reader = mapper.readerFor(type);
        ObjectWriter w = mapper.writerFor(type);
        this.writer = prettyPrint ? w.withDefaultPrettyPrinter() : w;
        this.lockTimeout = lockTimeout;
        this.noun = noun;
    }

    /** A file deleted meanwhile is empty; an unreadable one throws. */
    Optional<V> read(Path file) {
        V value;
        try (InputStream in = Files.newInputStream(file)) {
            value = reader.readValue(in);
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new FileRepoException("Cannot read " + noun + " " + file, e);
        }
        if (value == null) {
            throw new FileRepoException("The " + noun + " " + file + " contains null");
        }
        return Optional.of(value);
    }

    void write(Path file, V value) throws IOException {
        AtomicFiles.write(file, out -> writer.writeValue(out, value));
    }

    <T> T locked(Path path, PathLocks.Action<T> action) {
        try {
            return PathLocks.withLock(path, lockTimeout, action);
        } catch (IOException e) {
            throw new FileRepoException("Cannot write " + noun + " at " + path, e);
        }
    }
}
