package ai.mindconnect.agent.api.service.todo;

import java.time.Instant;
import java.util.List;

import ai.mindconnect.agent.tools.todo.TodoItem;
import ai.mindconnect.agent.tools.todo.TodoList;

/** The todo list an agent keeps for a session: its items in order, and when it last changed. */
public record TodoListView(List<TodoItem> items, Instant updatedAt) {

    static TodoListView of(TodoList todoList) {
        return new TodoListView(todoList.items(), todoList.updatedAt());
    }
}
