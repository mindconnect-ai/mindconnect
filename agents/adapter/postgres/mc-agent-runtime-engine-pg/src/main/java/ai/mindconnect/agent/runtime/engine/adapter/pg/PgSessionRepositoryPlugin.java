package ai.mindconnect.agent.runtime.engine.adapter.pg;

import java.time.Clock;

import ai.mindconnect.agent.runtime.store.SessionMessageRepository;
import ai.mindconnect.agent.runtime.store.SessionRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** Sessions and their messages in the Postgres database the {@link Sql} works on, created on first use. */
public final class PgSessionRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "session-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(SessionRepository.class,
                () -> new PgSessionRepository(registry.get(Sql.class), registry.get(ScopeSupplier.class)).initSchema());
        registry.provide(SessionMessageRepository.class, () -> new PgSessionMessageRepository(registry.get(Sql.class),
                registry.get(ScopeSupplier.class), Clock.systemUTC()).initSchema());
    }
}
