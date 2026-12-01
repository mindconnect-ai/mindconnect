package ai.mindconnect.agent.management.builder;

import java.util.List;

import ai.mindconnect.agent.management.adapter.file.FileAgentRepositoryPlugin;
import ai.mindconnect.agent.migration.adapter.file.FileMigrationPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;
import ai.mindconnect.agent.skill.adapter.file.FileSkillRepositoryPlugin;
import ai.mindconnect.agent.tool.adapter.file.FileToolRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.adapter.file.FileTodoListRepositoryPlugin;
import ai.mindconnect.agent.tools.usermemory.adapter.file.FileUserMemoryRepositoryPlugin;
import ai.mindconnect.agent.trace.adapter.file.FileLlmCallTraceRepositoryPlugin;
import ai.mindconnect.plugin.Plugin;

/**
 * The installation's stores on files under the data directory, where the program gave no others:
 * the sessions with the turns' task queue, so that a turn waiting for an answer outlives the
 * process, and the agents, skills, traces, todo lists, user memories, tool settings and the
 * migration log.
 */
final class FilePersistence {

    private FilePersistence() {
    }

    static List<Plugin> plugins() {
        return List.of(new FileSessionRepositoryPlugin(), new FileTaskQueuePlugin(), new FileAgentRepositoryPlugin(),
                new FileSkillRepositoryPlugin(), new FileLlmCallTraceRepositoryPlugin(),
                new FileTodoListRepositoryPlugin(), new FileUserMemoryRepositoryPlugin(),
                new FileToolRepositoryPlugin(), new FileMigrationPlugin());
    }
}
