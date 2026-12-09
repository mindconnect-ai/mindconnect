package ai.mindconnect.agent.tools.usermemory;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;

public final class MemoryWriteToolFactory extends MemoryToolFactory {

    @Override public String name() { return MemoryWriteTool.NAME; }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new MemoryWriteTool(service(), caller.flatMap(ToolCallScope::userId).orElse(null), caller.flatMap(ToolCallScope::agentId).orElse(null), caller.flatMap(ToolCallScope::sessionId).orElse(null), MemoryReach.of(binding));
    }
}
