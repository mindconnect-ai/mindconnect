package ai.mindconnect.agent.management.adapter.pg;

import ai.mindconnect.agent.management.api.port.out.AgentRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** Agents in the Postgres database the {@link Sql} works on, created on first use. */
public final class PgAgentRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "agent-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(AgentRepository.class,
                () -> new PgAgentRepository(registry.get(Sql.class), registry.get(ScopeSupplier.class)).initSchema());
    }
}
