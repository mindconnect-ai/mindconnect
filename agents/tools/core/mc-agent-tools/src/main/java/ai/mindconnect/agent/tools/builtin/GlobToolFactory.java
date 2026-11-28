package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;


public final class GlobToolFactory extends FileRootedToolFactory {
    @Override public String name() { return "glob"; }

    @Override public String group() { return "files"; }

    @Override public Tool create(AgentTool agentTool, ToolCallScope scope) {
        return new GlobTool(files(agentTool, scope));
    }
}
