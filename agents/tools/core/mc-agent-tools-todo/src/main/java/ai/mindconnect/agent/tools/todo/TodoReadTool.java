package ai.mindconnect.agent.tools.todo;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.SessionId;

import java.util.Map;

/**
 * The session's todo list without changing it, in the {@link TodoFormatter}
 * shape the instructions show it in.
 */
public class TodoReadTool implements Tool {

    public static final String NAME = "todo_read";

    private final TodoListService service;
    private final SessionId sessionId;

    public TodoReadTool(TodoListService service, SessionId sessionId) {
        this.service = service;
        this.sessionId = sessionId;
    }

    private Map<String, Object> parametersSchema() {
        return Map.of("type", "object", "properties", Map.of());
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, """
                Return the current session's todo list.

                Use this to check what's still open or what you've already done
                before deciding the next step. Has no side effects — it doesn't
                modify anything. If you want to mark a step done or refine the
                plan, call `todo_write` with the new full list afterwards.
                """, parametersSchema());
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(execute(call.arguments()));
    }

    public String execute(Map<String, Object> arguments) {
        TodoList list = service.load(sessionId);
        if (list == null || list.isEmpty()) {
            return "(no todos)";
        }
        long open = list.countByStatus(TodoStatus.PENDING)
                + list.countByStatus(TodoStatus.IN_PROGRESS);
        long done = list.countByStatus(TodoStatus.COMPLETED);
        return "Todo list (" + list.items().size()
                + " items: " + open + " open · " + done + " done):\n"
                + TodoFormatter.render(list);
    }
}
