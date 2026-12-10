package ai.mindconnect.agent.tools.todo.adapter.file;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.file.AtomicFiles;

import ai.mindconnect.agent.tools.todo.TodoList;
import ai.mindconnect.agent.tools.todo.TodoListRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Persists the todo list of each session as:
 *   {base}/{namespace}/sessions/{sessionId}/todos.json
 *
 * <p>One file per session, atomic full-replace on save.
 */
public class FileTodoListRepository implements TodoListRepository {

    private static final Logger log = LoggerFactory.getLogger(FileTodoListRepository.class);
    private static final String FILE_NAME = "todos.json";

    private final Path dataDir;
    private final ScopeSupplier scope;
    private final ObjectMapper mapper;

    public FileTodoListRepository(Path dataDir, ObjectMapper mapper, ScopeSupplier scope) {
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.mapper = mapper;
        this.scope = scope;
    }

    @Override
    public Optional<TodoList> findBySession(SessionId sessionId) {
        Path file = fileFor(sessionId);
        if (!Files.exists(file)) return Optional.empty();
        try {
            return Optional.of(mapper.readerFor(TodoList.class)
                    .readValue(file.toFile()));
        } catch (IOException e) {
            log.warn("Failed to read todo list for session {}: {}", sessionId, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public TodoList save(TodoList list) {
        Path file = fileFor(list.sessionId());
        try {
            Files.createDirectories(file.getParent());
            AtomicFiles.write(file, out -> mapper.writerWithDefaultPrettyPrinter().writeValue(out, list));
            log.debug("Saved todo list for session {} ({} items)", list.sessionId(), list.items().size());
            return list;
        } catch (IOException e) {
            log.warn("Failed to save todo list for session {}: {}", list.sessionId(), e.getMessage());
            throw new RuntimeException("Failed to persist todo list", e);
        }
    }

    @Override
    public void deleteBySession(SessionId sessionId) {
        Path file = fileFor(sessionId);
        try {
            Files.deleteIfExists(file);
            // The session's folder is shared; the last one out takes it.
            Files.deleteIfExists(file.getParent());
        } catch (DirectoryNotEmptyException kept) {
            // Something else of the session is still in it.
        } catch (IOException e) {
            log.warn("Failed to delete todo list for session {}: {}", sessionId, e.getMessage());
        }
    }

    private Path fileFor(SessionId sessionId) {
        return namespaceDir()
                .resolve("sessions")
                .resolve(sessionId.value())
                .resolve(FILE_NAME);
    }

    /** The directory of the namespace the current call works in. */
    private Path namespaceDir() {
        return dataDir.resolve(scope.namespace().value());
    }
}
