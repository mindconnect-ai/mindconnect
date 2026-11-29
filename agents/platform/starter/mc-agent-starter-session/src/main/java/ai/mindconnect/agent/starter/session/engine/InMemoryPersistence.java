package ai.mindconnect.agent.starter.session.engine;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.management.adapter.InMemoryAgentRepositoryPlugin;
import ai.mindconnect.agent.skill.adapter.InMemorySkillRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.adapter.InMemoryTodoListRepositoryPlugin;
import ai.mindconnect.agent.tools.usermemory.adapter.InMemoryUserMemoryRepositoryPlugin;
import ai.mindconnect.agent.trace.adapter.InMemoryLlmCallTraceRepositoryPlugin;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmStorePlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryPlugin;

/** Everything in memory, gone with the process. */
final class InMemoryPersistence {

    private InMemoryPersistence() {
    }

    /**
     * @param sideDirectory where the few things that are files anyway go — a workflow's own files
     * @param namespace     the namespace of the call, for the areas that know no agent scope
     */
    static List<Plugin> of(Path sideDirectory, Supplier<String> namespace) {
        return List.of(new InMemoryLlmStorePlugin(namespace::get),
                new InMemoryAgentRepositoryPlugin(), new InMemorySkillRepositoryPlugin(),
                new InMemoryLlmCallTraceRepositoryPlugin(),
                new InMemoryTodoListRepositoryPlugin(), new InMemoryUserMemoryRepositoryPlugin(),
                new InMemoryWorkflowRepositoryPlugin(sideDirectory, namespace));
    }
}
