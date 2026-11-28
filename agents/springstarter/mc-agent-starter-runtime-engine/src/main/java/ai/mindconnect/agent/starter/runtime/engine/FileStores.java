package ai.mindconnect.agent.starter.runtime.engine;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.management.adapter.file.FileAgentRepositoryPlugin;
import ai.mindconnect.agent.runtime.store.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.skill.adapter.FileSkillRepositoryPlugin;
import ai.mindconnect.agent.tool.adapter.file.FileToolRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.adapter.FileTodoListRepositoryPlugin;
import ai.mindconnect.agent.tools.usermemory.adapter.FileUserMemoryRepositoryPlugin;
import ai.mindconnect.agent.trace.adapter.FileLlmCallTraceRepositoryPlugin;
import ai.mindconnect.llm.adapter.file.FileLlmStorePlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.workflow.persistence.file.FileWorkflowRepositoryPlugin;

/**
 * Everything on files under one data directory, a folder per namespace — the
 * only place that also keeps the operator's tool settings.
 */
final class FileStores {

    private FileStores() {
    }

    /** @param namespace the namespace of the call, for the areas that know no agent scope */
    static List<Plugin> of(Path dataDir, int maxTracesPerSession, Supplier<String> namespace) {
        return List.of(new FileLlmStorePlugin(dataDir, namespace::get), new FileSessionRepositoryPlugin(dataDir),
                new FileAgentRepositoryPlugin(dataDir), new FileSkillRepositoryPlugin(dataDir),
                new FileLlmCallTraceRepositoryPlugin(dataDir, maxTracesPerSession),
                new FileTodoListRepositoryPlugin(dataDir), new FileUserMemoryRepositoryPlugin(dataDir),
                new FileWorkflowRepositoryPlugin(dataDir, namespace), new FileToolRepositoryPlugin(dataDir));
    }
}
