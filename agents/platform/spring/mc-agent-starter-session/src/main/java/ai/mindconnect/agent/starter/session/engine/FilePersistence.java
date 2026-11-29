package ai.mindconnect.agent.starter.session.engine;

import java.util.List;

import ai.mindconnect.agent.management.adapter.file.FileAgentRepositoryPlugin;
import ai.mindconnect.agent.migration.plugin.FileMigrationPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.skill.adapter.file.FileSkillRepositoryPlugin;
import ai.mindconnect.agent.tool.adapter.file.FileToolRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.adapter.file.FileTodoListRepositoryPlugin;
import ai.mindconnect.agent.tools.usermemory.adapter.file.FileUserMemoryRepositoryPlugin;
import ai.mindconnect.agent.trace.adapter.file.FileLlmCallTraceRepositoryPlugin;
import ai.mindconnect.llm.adapter.file.FileLlmStorePlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.workflow.persistence.file.FileWorkflowRepositoryPlugin;

/**
 * Everything on files under the data directory, a folder per namespace — the only place that also
 * keeps the operator's tool settings, and the migration log beside the data.
 */
final class FilePersistence {

    private FilePersistence() {
    }

    static List<Plugin> plugins() {
        return List.of(new FileLlmStorePlugin(), new FileSessionRepositoryPlugin(), new FileAgentRepositoryPlugin(),
                new FileSkillRepositoryPlugin(), new FileLlmCallTraceRepositoryPlugin(),
                new FileTodoListRepositoryPlugin(), new FileUserMemoryRepositoryPlugin(),
                new FileWorkflowRepositoryPlugin(), new FileToolRepositoryPlugin(), new FileMigrationPlugin());
    }
}
