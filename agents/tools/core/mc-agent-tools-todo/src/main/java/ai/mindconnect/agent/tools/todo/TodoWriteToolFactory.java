package ai.mindconnect.agent.tools.todo;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

public final class TodoWriteToolFactory implements ToolFactory {

    private TodoListService service;

    @Override public String name() { return TodoWriteTool.NAME; }

    @Override public String group() { return "todo"; }

    @Override
    public void bind(ToolEnvironment env) {
        this.service = env.require(TodoListService.class);
    }

    @Override
    public boolean isAvailable() { return service != null; }

    @Override
    public Tool create(AgentTool agentTool, ToolCallScope scope) {
        return new TodoWriteTool(service, scope.sessionId());
    }
}
