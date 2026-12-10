package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.service.FileRootedToolFactory;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;


public final class FileReadToolFactory extends FileRootedToolFactory {
    @Override public String name() { return FileReadTool.NAME; }

    @Override public String group() { return "files"; }

    @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new FileReadTool(files(binding, caller));
    }
}
