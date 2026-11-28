package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;


public final class FileReadToolFactory extends FileRootedToolFactory {
    @Override public String name() { return "file_read"; }

    @Override public String group() { return "files"; }

    @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        return new FileReadTool(files(agentTool, caller));
    }
}
