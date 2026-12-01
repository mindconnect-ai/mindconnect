package ai.mindconnect.agent.tools.usermemory;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

import java.util.Optional;

public final class MemoryWriteToolFactory implements ToolFactory {

    private UserMemoryService service;

    @Override public String name() { return MemoryWriteTool.NAME; }

    @Override public String group() { return MemoryReadTool.GROUP; }

    /** A runtime without the service is not offered the tool: not an error, most runtimes go without. */
    @Override
    public void bind(ToolEnvironment env) {
        this.service = env.get(UserMemoryService.class).orElse(null);
    }

    @Override
    public boolean isAvailable() { return service != null; }

    @Override
    public String unavailableBecause() { return "the runtime has no UserMemoryService; UserMemoryPlugin installs it"; }

    /** Which memory the tool works on — the user's own, this agent's, or both; see {@link MemoryReach}. */
    @Override
    public java.util.Map<String, Object> overridesSchema() { return MemoryReach.overridesSchema(); }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new MemoryWriteTool(service, caller.flatMap(ToolCallScope::userId).orElse(null), caller.flatMap(ToolCallScope::agentId).orElse(null), caller.flatMap(ToolCallScope::sessionId).orElse(null), MemoryReach.of(binding));
    }
}
