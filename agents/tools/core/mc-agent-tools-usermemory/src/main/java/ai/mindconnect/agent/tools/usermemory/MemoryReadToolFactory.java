package ai.mindconnect.agent.tools.usermemory;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;

public final class MemoryReadToolFactory extends MemoryToolFactory {

    @Override public String name() { return MemoryReadTool.NAME; }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new MemoryReadTool(service(), caller.flatMap(ToolCallScope::userId).orElse(null), caller.flatMap(ToolCallScope::agentId).orElse(null), MemoryReach.of(binding));
    }
}
