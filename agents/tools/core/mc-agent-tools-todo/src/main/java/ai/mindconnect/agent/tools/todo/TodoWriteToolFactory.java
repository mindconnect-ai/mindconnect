package ai.mindconnect.agent.tools.todo;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ServiceToolProvider;

import java.util.Optional;
import java.util.Set;

public final class TodoWriteToolFactory extends ServiceToolProvider<TodoListService> {

    public TodoWriteToolFactory() {
        super(TodoListService.class, "TodoPlugin");
    }

    @Override public Set<String> toolNames() { return Set.of(TodoWriteTool.NAME); }

    @Override public String group() { return "todo"; }

    @Override
    public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new TodoWriteTool(service(), request.caller().flatMap(ToolCallScope::sessionId).orElse(null)));
    }
}
