package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.service.FileRootedToolProvider;
import ai.mindconnect.agent.loop.port.out.Tool;

import java.util.Optional;
import java.util.Set;


public final class FileWriteToolFactory extends FileRootedToolProvider {
    @Override public Set<String> toolNames() { return Set.of(FileWriteTool.NAME); }

    @Override public String group() { return "files"; }

    @Override public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new FileWriteTool(files(request)));
    }
}
