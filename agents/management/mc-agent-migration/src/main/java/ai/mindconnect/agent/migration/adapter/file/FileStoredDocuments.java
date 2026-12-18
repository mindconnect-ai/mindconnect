package ai.mindconnect.agent.migration.adapter.file;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.file.AtomicFiles;
import ai.mindconnect.filerepo.FileRepo;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The stored sessions, messages, steering, managed agents and workflows on files, in the namespace's folder
 * under the data directory: {@code sessions/{id}/runtime-session.json},
 * {@code sessions/{id}/messages/*.json} (the message under the file's {@code message}),
 * {@code sessions/{id}/steering.json}, {@code managed-agents/{id}.json}, {@code system/skills/{id}.json} and
 * {@code workflows/{id}.json}; the tasks of the installation in {@code task-queue/tasks/{id}.json} beside the
 * namespaces, and the tools users keep in {@code system/user-tools/{id}.json}. Written as
 * their stores write them: compact, a workflow and a task indented.
 *
 * <p>The task store reads every task when it opens and holds the folder's {@code .lock} from then on: the
 * tasks are rewritten under that lock, and not at all while the store has it, which would write over
 * them again with what it read; tasks that name none of the keys need no lock.
 */
public final class FileStoredDocuments implements StoredDocuments {

    /** Where the task store keeps the tasks, under the data directory. */
    static final String TASKS = "task-queue/tasks";

    /** Where the user tool store keeps the tools users keep, in the installation's system folder. */
    static final String USER_TOOLS = "user-tools";

    private final Path base;
    private final ObjectMapper json;
    /** Reads a number such as a time stamp in seconds as it stands, so it is written back unchanged. */
    private final ObjectReader exact;
    private final ScopeSupplier scope;

    public FileStoredDocuments(Path base, ObjectMapper json, ScopeSupplier scope) {
        this.base = base;
        this.json = json;
        this.exact = json.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .with(JsonNodeFactory.withExactBigDecimals(true));
        this.scope = scope;
    }

    @Override
    public int rewrite(Kind kind, Set<String> keys, Change change) {
        if (kind == Kind.USER_TOOL) {
            Path tools = FileRepo.open(base, FileRepo.SYSTEM_PARTITION).root().resolve(USER_TOOLS);
            return rewrite(kind, list(tools).stream().filter(FileStoredDocuments::isDocument).toList(), keys, change);
        }
        if (kind != Kind.TASK) {
            return rewrite(kind, files(kind), keys, change);
        }
        Path tasks = base.resolve(TASKS);
        List<Path> named = list(tasks).stream().filter(FileStoredDocuments::isDocument)
                .filter(file -> names(file, keys)).toList();
        if (named.isEmpty()) {
            return 0;
        }
        try (FileChannel lock = FileChannel.open(tasks.resolve(".lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE); FileLock held = lock.tryLock()) {
            if (held == null) {
                throw new IllegalStateException("The tasks in " + tasks + " are open in another process");
            }
            return rewrite(kind, named, keys, change);
        } catch (OverlappingFileLockException e) {
            throw new IllegalStateException("The task store opened " + tasks + " before its tasks were migrated", e);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot lock " + tasks, e);
        }
    }

    private static boolean names(Path file, Set<String> keys) {
        try {
            String text = Files.readString(file);
            return keys.stream().anyMatch(key -> text.contains("\"" + key + "\""));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    private int rewrite(Kind kind, List<Path> files, Set<String> keys, Change change) {
        int written = 0;
        for (Path file : files) {
            try {
                String text = Files.readString(file);
                if (keys.stream().noneMatch(key -> text.contains("\"" + key + "\""))) {
                    continue;
                }
                JsonNode document = exact.readTree(text);
                JsonNode changed = kind == Kind.MESSAGE ? document.get("message") : document;
                if (changed instanceof ObjectNode object && change.apply(object)) {
                    AtomicFiles.writeString(file, kind == Kind.WORKFLOW || kind == Kind.TASK
                            ? json.writerWithDefaultPrettyPrinter().writeValueAsString(document)
                            : json.writeValueAsString(document));
                    written++;
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot migrate " + file, e);
            }
        }
        return written;
    }

    private List<Path> files(Kind kind) {
        Path namespace = FileRepo.open(base, scope.namespace().value()).root();
        return switch (kind) {
            case SESSION -> {
                List<Path> found = new ArrayList<>();
                for (Path session : list(namespace.resolve("sessions"))) {
                    Path file = session.resolve("runtime-session.json");
                    if (Files.isRegularFile(file)) found.add(file);
                }
                yield found;
            }
            case STEERING -> {
                List<Path> found = new ArrayList<>();
                for (Path session : list(namespace.resolve("sessions"))) {
                    Path file = session.resolve("steering.json");
                    if (Files.isRegularFile(file)) found.add(file);
                }
                yield found;
            }
            case MESSAGE -> {
                List<Path> found = new ArrayList<>();
                for (Path session : list(namespace.resolve("sessions"))) {
                    list(session.resolve("messages")).stream().filter(FileStoredDocuments::isDocument).forEach(found::add);
                }
                yield found;
            }
            case MANAGED_AGENT -> list(namespace.resolve("managed-agents")).stream()
                    .filter(FileStoredDocuments::isDocument).toList();
            case WORKFLOW -> list(namespace.resolve("workflows")).stream()
                    .filter(FileStoredDocuments::isDocument).toList();
            case SKILL -> list(namespace.resolve("system/skills")).stream()
                    .filter(FileStoredDocuments::isDocument).toList();
            case TASK, USER_TOOL -> throw new IllegalArgumentException(kind + " is no namespace's");
        };
    }

    private static List<Path> list(Path directory) {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(directory)) {
            return children.sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list " + directory, e);
        }
    }

    private static boolean isDocument(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".json") && !name.startsWith(".") && Files.isRegularFile(file)
                && !AtomicFiles.isTemporary(file);
    }
}
