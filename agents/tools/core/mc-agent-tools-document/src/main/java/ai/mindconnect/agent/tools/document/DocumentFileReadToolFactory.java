package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;


public final class DocumentFileReadToolFactory extends DocBaseDirs.FileRooted {
    @Override public String name() { return "document_file_read"; }

    @Override public String group() { return "documents"; }

    @Override public Tool create(AgentTool agentTool, ToolCallScope scope) {
        return new DocumentFileReadTool(files(agentTool, scope));
    }
}
