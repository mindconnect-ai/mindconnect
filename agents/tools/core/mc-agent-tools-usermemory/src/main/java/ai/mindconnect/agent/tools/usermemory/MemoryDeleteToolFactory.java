package ai.mindconnect.agent.tools.usermemory;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

public final class MemoryDeleteToolFactory implements ToolFactory {

    private UserMemoryService service;

    @Override public String name() { return MemoryDeleteTool.NAME; }

    @Override public String group() { return MemoryReadTool.GROUP; }

    @Override
    public void bind(ToolEnvironment env) {
        this.service = env.require(UserMemoryService.class);
    }

    @Override
    public boolean isAvailable() { return service != null; }

    /** Which memory the tool works on — the user's own, this agent's, or both; see {@link MemoryReach}. */
    @Override
    public java.util.Map<String, Object> overridesSchema() { return MemoryReach.overridesSchema(); }

    @Override
    public Tool create(AgentTool agentTool, ToolCallScope scope) {
        return new MemoryDeleteTool(service, scope.userId(), scope.agentId(), MemoryReach.of(agentTool));
    }
}
