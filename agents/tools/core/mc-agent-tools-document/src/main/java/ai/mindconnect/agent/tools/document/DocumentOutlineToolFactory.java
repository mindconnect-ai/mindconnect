package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.service.FileRootedToolFactory;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;


public final class DocumentOutlineToolFactory extends FileRootedToolFactory {
    @Override public String name() { return DocumentOutlineTool.NAME; }

    @Override public String group() { return "documents"; }

    @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new DocumentOutlineTool(files(binding, caller),
                SharedDocumentReader.INSTANCE);
    }
}
