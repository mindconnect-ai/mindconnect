package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;


public final class ReadDocumentSectionToolFactory extends DocBaseDirs.FileRooted {
    @Override public String name() { return "read_document_section"; }

    @Override public String group() { return "documents"; }

    @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        return new ReadDocumentSectionTool(files(agentTool, caller),
                SharedDocumentReader.INSTANCE);
    }
}
