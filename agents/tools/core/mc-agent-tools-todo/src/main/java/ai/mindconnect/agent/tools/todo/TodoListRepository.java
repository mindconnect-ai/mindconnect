package ai.mindconnect.agent.tools.todo;

import ai.mindconnect.agent.SessionId;
import java.util.Optional;

/**
 * Outbound port for a session's todo list. Replace-only: the model submits the
 * full intended state on every write, so there is no append or patch.
 */
public interface TodoListRepository {

    /** Empty if none has been saved yet. */
    Optional<TodoList> findBySession(SessionId sessionId);

    TodoList save(TodoList list);

    /** Idempotent. */
    void deleteBySession(SessionId sessionId);
}
