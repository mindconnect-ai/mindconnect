package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;


public final class GrepDocumentToolFactory extends DocBaseDirs.FileRooted {
    @Override public String name() { return "grep_document"; }

    @Override public String group() { return "documents"; }

    @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        return new GrepDocumentTool(files(agentTool, caller),
                SharedDocumentReader.INSTANCE);
    }
}
