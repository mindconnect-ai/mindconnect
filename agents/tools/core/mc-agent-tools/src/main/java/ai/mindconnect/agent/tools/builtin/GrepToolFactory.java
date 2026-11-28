package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

public final class GrepToolFactory extends FileRootedToolFactory {
    @Override public String name() { return "grep"; }
    @Override public String group() { return "files"; }
    @Override public Tool create(AgentTool agentTool, ToolCallScope scope) {
        return new GrepTool(files(agentTool, scope));
    }
}
