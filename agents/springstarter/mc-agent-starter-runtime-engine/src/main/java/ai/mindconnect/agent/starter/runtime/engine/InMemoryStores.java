package ai.mindconnect.agent.starter.runtime.engine;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.management.adapter.InMemoryAgentRepositoryPlugin;
import ai.mindconnect.agent.runtime.store.InMemorySessionRepositoryPlugin;
import ai.mindconnect.agent.skill.adapter.InMemorySkillRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.adapter.InMemoryTodoListRepositoryPlugin;
import ai.mindconnect.agent.tools.usermemory.adapter.InMemoryUserMemoryRepositoryPlugin;
import ai.mindconnect.agent.trace.adapter.InMemoryLlmCallTraceRepositoryPlugin;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmStorePlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryPlugin;

/** Everything in memory, gone with the process. */
final class InMemoryStores {

    private InMemoryStores() {
    }

    /**
     * @param sideDirectory where the few things that are files anyway go — a workflow's own files
     * @param namespace     the namespace of the call, for the areas that know no agent scope
     */
    static List<Plugin> of(Path sideDirectory, int maxTracesPerSession, Supplier<String> namespace) {
        return List.of(new InMemoryLlmStorePlugin(namespace::get), new InMemorySessionRepositoryPlugin(),
                new InMemoryAgentRepositoryPlugin(), new InMemorySkillRepositoryPlugin(),
                new InMemoryLlmCallTraceRepositoryPlugin(maxTracesPerSession),
                new InMemoryTodoListRepositoryPlugin(), new InMemoryUserMemoryRepositoryPlugin(),
                new InMemoryWorkflowRepositoryPlugin(sideDirectory, namespace));
    }
}
