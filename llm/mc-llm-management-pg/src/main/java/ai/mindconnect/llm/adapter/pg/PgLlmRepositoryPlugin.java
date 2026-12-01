package ai.mindconnect.llm.adapter.pg;

import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The LLM configurations and prices in the Postgres database the registry's {@link Sql} works on, a
 * namespace column per table, from the registry's {@link LlmScopeSupplier}.
 */
public final class PgLlmRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "llm-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmRepositoryFactory.class,
                () -> new PgLlmRepositoryFactory(registry.get(Sql.class), registry.get(LlmScopeSupplier.class)));
    }
}
