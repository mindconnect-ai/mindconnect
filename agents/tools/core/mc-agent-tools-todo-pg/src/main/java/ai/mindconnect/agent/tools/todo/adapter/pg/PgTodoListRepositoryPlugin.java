package ai.mindconnect.agent.tools.todo.adapter.pg;

import ai.mindconnect.agent.management.api.port.out.SessionCleanup;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.todo.TodoListRepository;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The sessions' todo lists in the Postgres database the {@link Sql} works on, created on first use. */
public final class PgTodoListRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "todo-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(TodoListRepository.class,
                () -> new PgTodoListRepository(registry.get(Sql.class), registry.get(ScopeSupplier.class)).initSchema());
        // A session's todo list goes with it.
        registry.contribute(SessionCleanup.class, session -> registry.get(TodoListRepository.class).deleteBySession(session.id()));
    }
}
