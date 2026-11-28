package ai.mindconnect.agent.tools.todo.adapter;

import ai.mindconnect.agent.management.api.port.out.SessionCleanup;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.todo.TodoListRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The sessions' todo lists kept in memory, gone with the process. */
public final class InMemoryTodoListRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "todo-repository-in-memory";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(TodoListRepository.class, () -> new InMemoryTodoListRepository(registry.get(ScopeSupplier.class)));
        // A session's todo list goes with it.
        registry.contribute(SessionCleanup.class, session -> registry.get(TodoListRepository.class).deleteBySession(session.id()));
    }
}
