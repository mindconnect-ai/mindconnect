package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.service.FileRootedToolProvider;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.jackson.JsonMapperFactory;

import java.util.Optional;
import java.util.Set;


public final class DocumentSectionsToolFactory extends FileRootedToolProvider {
    @Override public Set<String> toolNames() { return Set.of(DocumentSectionsTool.NAME); }

    @Override public String group() { return "documents"; }

    private JsonMapperFactory json;

    @Override public void bind(ToolEnvironment env) {
        super.bind(env);
        this.json = env.get(JsonMapperFactory.class);
    }

    @Override public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new DocumentSectionsTool(files(request),
                SharedDocumentReader.INSTANCE, json));
    }
}
