package ai.mindconnect.agent.tools.todo;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

import java.util.Optional;

public final class TodoWriteToolFactory implements ToolFactory {

    private TodoListService service;

    @Override public String name() { return TodoWriteTool.NAME; }

    @Override public String group() { return "todo"; }

    /** A runtime without the service is not offered the tool: not an error, most runtimes go without. */
    @Override
    public void bind(ToolEnvironment env) {
        this.service = env.get(TodoListService.class).orElse(null);
    }

    @Override
    public boolean isAvailable() { return service != null; }

    @Override
    public String unavailableBecause() { return "the runtime has no TodoListService; TodoPlugin installs it"; }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new TodoWriteTool(service, caller.flatMap(ToolCallScope::sessionId).orElse(null));
    }
}
