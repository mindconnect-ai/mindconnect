package ai.mindconnect.agent.starter.session.engine;

import java.util.List;

import ai.mindconnect.llm.adapter.file.FileLlmRepositoryPlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.workflow.persistence.file.FileWorkflowRepositoryPlugin;

/**
 * On files under the data directory, a folder per namespace, beside the runtime's own stores that
 * the runtime builder keeps there: the LLM configurations and the workflows.
 */
final class FilePersistence {

    private FilePersistence() {
    }

    static List<Plugin> plugins() {
        return List.of(new FileLlmRepositoryPlugin(), new FileWorkflowRepositoryPlugin());
    }
}
