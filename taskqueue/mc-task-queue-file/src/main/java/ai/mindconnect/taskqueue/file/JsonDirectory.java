package ai.mindconnect.taskqueue.file;

import ai.mindconnect.common.util.AtomicFiles;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.TaskQueueException;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * A directory of JSON documents, one file per id, that one process holds at a time.
 *
 * <p>A document is written to a temporary file beside it and moved over the old one, so a crash
 * in the middle of a write leaves the previous version whole and a stray temporary file, which
 * reading skips. The stores keep their state in memory and write through, which is only right
 * while nobody else writes the directory: {@code .lock} is held with a file lock from opening to
 * {@link #close}, and a second process — or a second store in this one — is refused.
 *
 * <p>File names are the ids percent-encoded, every character outside {@code a-z 0-9 _ -} escaped,
 * so an id is a valid name on every file system and two ids that differ only in case stay two
 * files on one that ignores case.
 */
final class JsonDirectory implements AutoCloseable {

    private static final String LOCK_FILE = ".lock";
    private static final String SUFFIX = ".json";

    private final Path directory;
    private final ObjectMapper mapper;
    private final FileChannel lockChannel;

    JsonDirectory(Path directory, JsonMapperFactory json) {
        this.directory = directory;
        // Unknown properties are ignored: a document a newer version wrote is still read by this one.
        this.mapper = json.builder()
                .addModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        this.lockChannel = lock(directory);
    }

    /** Every document in the directory, read as {@code type}; temporary files of a crashed write are skipped. */
    <T> List<T> readAll(Class<T> type) {
        List<T> documents = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.filter(JsonDirectory::isDocument).sorted().toList()) {
                documents.add(mapper.readValue(file.toFile(), type));
            }
        } catch (IOException e) {
            throw new TaskQueueException("Cannot read the documents in " + directory + ": " + e.getMessage());
        }
        return documents;
    }

    void write(String id, Object document) {
        try {
            AtomicFiles.write(file(id), out -> mapper.writerWithDefaultPrettyPrinter().writeValue(out, document));
        } catch (IOException e) {
            throw new TaskQueueException("Cannot write " + file(id) + ": " + e.getMessage());
        }
    }

    void delete(String id) {
        try {
            Files.deleteIfExists(file(id));
        } catch (IOException e) {
            throw new TaskQueueException("Cannot delete " + file(id) + ": " + e.getMessage());
        }
    }

    /** Lets go of the directory: another process, or a new store in this one, may open it now. */
    @Override
    public void close() {
        try {
            lockChannel.close();
        } catch (IOException e) {
            throw new TaskQueueException("Cannot release " + directory.resolve(LOCK_FILE) + ": " + e.getMessage());
        }
    }

    private Path file(String id) {
        return directory.resolve(fileName(id));
    }

    static String fileName(String id) {
        StringBuilder name = new StringBuilder();
        for (byte b : id.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xff);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-') {
                name.append(c);
            } else {
                name.append('%').append(String.format("%02X", b & 0xff));
            }
        }
        return name.append(SUFFIX).toString();
    }

    private static boolean isDocument(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(SUFFIX) && !name.startsWith(".");
    }

    private static FileChannel lock(Path directory) {
        Path lockFile = directory.resolve(LOCK_FILE);
        FileChannel channel = null;
        try {
            Files.createDirectories(directory);
            channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock lock = channel.tryLock();
            if (lock == null) {
                throw new TaskQueueException(inUse(directory));
            }
            return channel;
        } catch (OverlappingFileLockException e) {
            closeQuietly(channel);
            throw new TaskQueueException(inUse(directory));
        } catch (IOException | TaskQueueException e) {
            closeQuietly(channel);
            throw e instanceof TaskQueueException queueException ? queueException
                    : new TaskQueueException("Cannot lock " + lockFile + ": " + e.getMessage());
        }
    }

    private static String inUse(Path directory) {
        return "The task directory " + directory + " is in use (" + LOCK_FILE + " is locked). "
                + "One process keeps its tasks on files; stop the other one, or give each its own data directory.";
    }

    private static void closeQuietly(FileChannel channel) {
        if (channel == null) return;
        try {
            channel.close();
        } catch (IOException ignored) {
            // Already failing with the reason that matters.
        }
    }
}
