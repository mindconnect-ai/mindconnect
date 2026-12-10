package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.service.FileRootedToolFactory;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.jackson.JsonMapperFactory;

import java.util.Optional;


public final class DocumentSectionsToolFactory extends FileRootedToolFactory {
    @Override public String name() { return DocumentSectionsTool.NAME; }

    @Override public String group() { return "documents"; }

    private JsonMapperFactory json;

    @Override public void bind(ToolEnvironment env) {
        super.bind(env);
        this.json = env.require(JsonMapperFactory.class);
    }

    @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new DocumentSectionsTool(files(binding, caller),
                SharedDocumentReader.INSTANCE, json);
    }
}
