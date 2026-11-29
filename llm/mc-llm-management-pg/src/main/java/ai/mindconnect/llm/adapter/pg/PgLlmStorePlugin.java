package ai.mindconnect.llm.adapter.pg;

import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.management.api.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The LLM configurations and prices in the Postgres database the registry's {@link Sql} works on. */
public final class PgLlmStorePlugin implements Plugin {

    private final LlmScopeSupplier scope;

    public PgLlmStorePlugin(LlmScopeSupplier scope) {
        this.scope = scope;
    }

    @Override
    public String name() {
        return "llm-store-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmRepositoryFactory.class, () -> new PgLlmRepositoryFactory(registry.get(Sql.class), scope));
    }
}
