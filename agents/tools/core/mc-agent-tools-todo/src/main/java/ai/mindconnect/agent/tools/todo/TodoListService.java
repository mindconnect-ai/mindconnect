package ai.mindconnect.agent.tools.todo;

import ai.mindconnect.agent.SessionId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Keeps at most one item {@link TodoStatus#IN_PROGRESS} and numbers the items
 * itself, so the model does not have to. Stateless and thread-safe.
 */
public class TodoListService {

    private static final Logger log = LoggerFactory.getLogger(TodoListService.class);

    private final TodoListRepository repository;

    public TodoListService(TodoListRepository repository) {
        this.repository = repository;
    }

    /** An empty list if none has been saved yet. */
    public TodoList load(SessionId sessionId) {
        return repository.findBySession(sessionId).orElseGet(() -> TodoList.empty(sessionId));
    }

    public TodoList replace(SessionId sessionId, List<TodoItem> items) {
        if (sessionId == null) throw new IllegalArgumentException("sessionId is required");
        if (items == null) throw new IllegalArgumentException("items is required");

        long inProgress = items.stream().filter(i -> i.status() == TodoStatus.IN_PROGRESS).count();
        if (inProgress > 1) {
            throw new IllegalArgumentException(
                    "At most one item may be IN_PROGRESS at a time, found " + inProgress);
        }

        List<TodoItem> renumbered = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            TodoItem in = items.get(i);
            UUID id = in.id() != null ? in.id() : UUID.randomUUID();
            renumbered.add(new TodoItem(id, in.content(), in.activeForm(), in.status(), i));
        }
        TodoList saved = repository.save(new TodoList(sessionId, renumbered, Instant.now()));
        log.debug("Updated todo list for session {} ({} items, {} open)",
                sessionId, saved.items().size(),
                saved.items().size() - saved.countByStatus(TodoStatus.COMPLETED));
        return saved;
    }

    /** Idempotent. */
    public void clear(SessionId sessionId) {
        repository.deleteBySession(sessionId);
    }
}
