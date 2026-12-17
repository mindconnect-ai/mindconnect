package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.service.FileRootedToolProvider;
import ai.mindconnect.agent.loop.port.out.Tool;

import java.util.Optional;
import java.util.Set;


public final class FileListToolFactory extends FileRootedToolProvider {
    @Override public Set<String> toolNames() { return Set.of(FileListTool.NAME); }

    @Override public String group() { return "files"; }

    @Override public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new FileListTool(files(request)));
    }
}
