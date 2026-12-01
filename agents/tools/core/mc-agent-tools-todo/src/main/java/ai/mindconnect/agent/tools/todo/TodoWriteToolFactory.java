package ai.mindconnect.agent.tools.todo;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ServiceToolFactory;

import java.util.Optional;

public final class TodoWriteToolFactory extends ServiceToolFactory<TodoListService> {

    public TodoWriteToolFactory() {
        super(TodoListService.class, "TodoPlugin");
    }

    @Override public String name() { return TodoWriteTool.NAME; }

    @Override public String group() { return "todo"; }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new TodoWriteTool(service(), caller.flatMap(ToolCallScope::sessionId).orElse(null));
    }
}
