package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.service.FileRootedToolFactory;
import ai.mindconnect.agent.loop.port.out.Tool;

import java.util.Optional;
import java.util.Set;


public final class FileWriteToolFactory extends FileRootedToolFactory {
    @Override public Set<String> toolNames() { return Set.of(FileWriteTool.NAME); }

    @Override public String group() { return "files"; }

    @Override public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new FileWriteTool(files(request)));
    }
}
