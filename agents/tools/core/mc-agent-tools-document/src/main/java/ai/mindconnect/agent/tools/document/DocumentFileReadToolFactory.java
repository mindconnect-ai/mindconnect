package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.service.FileRootedToolFactory;
import ai.mindconnect.agent.loop.port.out.Tool;

import java.util.Optional;
import java.util.Set;


public final class DocumentFileReadToolFactory extends FileRootedToolFactory {
    @Override public Set<String> toolNames() { return Set.of(DocumentFileReadTool.NAME); }

    @Override public String group() { return "documents"; }

    @Override public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new DocumentFileReadTool(files(request)));
    }
}
