package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;


public final class GrepDocumentToolFactory extends DocBaseDirs.FileRooted {
    @Override public String name() { return "grep_document"; }

    @Override public String group() { return "documents"; }

    @Override public Tool create(AgentTool agentTool, ToolCallScope scope) {
        return new GrepDocumentTool(files(agentTool, scope),
                SharedDocumentReader.INSTANCE);
    }
}
