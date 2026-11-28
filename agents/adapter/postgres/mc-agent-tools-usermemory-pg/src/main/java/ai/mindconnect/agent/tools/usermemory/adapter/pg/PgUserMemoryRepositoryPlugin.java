package ai.mindconnect.agent.tools.usermemory.adapter.pg;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.usermemory.UserMemoryRepository;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** What the agents remember of their users, in the Postgres database the {@link Sql} works on. */
public final class PgUserMemoryRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "user-memory-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(UserMemoryRepository.class,
                () -> new PgUserMemoryRepository(registry.get(Sql.class), registry.get(ScopeSupplier.class)).initSchema());
    }
}
