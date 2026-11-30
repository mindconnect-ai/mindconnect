package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;


public final class DocumentFileReadToolFactory extends DocBaseDirs.FileRooted {
    @Override public String name() { return "document_file_read"; }

    @Override public String group() { return "documents"; }

    @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new DocumentFileReadTool(files(binding, caller));
    }
}
