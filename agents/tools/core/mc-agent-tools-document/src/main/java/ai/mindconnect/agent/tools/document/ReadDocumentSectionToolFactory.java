package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.service.FileRootedToolFactory;
import ai.mindconnect.agent.loop.port.out.Tool;

import java.util.Optional;
import java.util.Set;


public final class ReadDocumentSectionToolFactory extends FileRootedToolFactory {
    @Override public Set<String> toolNames() { return Set.of(ReadDocumentSectionTool.NAME); }

    @Override public String group() { return "documents"; }

    @Override public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new ReadDocumentSectionTool(files(request),
                SharedDocumentReader.INSTANCE));
    }
}
