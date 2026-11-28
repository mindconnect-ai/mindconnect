package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;

public final class FileEditToolFactory extends FileRootedToolFactory {
    @Override public String name() { return "file_edit"; }
    @Override public String group() { return "files"; }
    @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        return new FileEditTool(files(agentTool, caller));
    }
}
