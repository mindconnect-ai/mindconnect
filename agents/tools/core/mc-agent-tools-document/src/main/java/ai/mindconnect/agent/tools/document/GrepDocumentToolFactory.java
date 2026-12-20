package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.service.FileRootedToolProvider;
import ai.mindconnect.agent.loop.port.out.Tool;

import java.util.Optional;
import java.util.Set;


public final class GrepDocumentToolFactory extends FileRootedToolProvider {
    @Override public Set<String> toolNames() { return Set.of(GrepDocumentTool.NAME); }

    @Override public String group() { return "documents"; }

    @Override public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new GrepDocumentTool(files(request),
                SharedDocumentReader.INSTANCE));
    }
}
