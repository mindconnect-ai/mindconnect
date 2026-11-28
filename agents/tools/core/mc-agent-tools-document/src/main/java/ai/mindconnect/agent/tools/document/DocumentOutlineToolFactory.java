package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;


public final class DocumentOutlineToolFactory extends DocBaseDirs.FileRooted {
    @Override public String name() { return "document_outline"; }

    @Override public String group() { return "documents"; }

    @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        return new DocumentOutlineTool(files(agentTool, caller),
                SharedDocumentReader.INSTANCE);
    }
}
