package ai.mindconnect.agent.tools.usermemory;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;
import java.util.Set;

public final class MemoryWriteToolFactory extends MemoryToolFactory {

    @Override public Set<String> toolNames() { return Set.of(MemoryWriteTool.NAME); }

    @Override
    public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new MemoryWriteTool(service(), request.caller().flatMap(ToolCallScope::userId).orElse(null), request.caller().flatMap(ToolCallScope::agentId).orElse(null), request.caller().flatMap(ToolCallScope::sessionId).orElse(null), MemoryReach.of(request.binding())));
    }
}
