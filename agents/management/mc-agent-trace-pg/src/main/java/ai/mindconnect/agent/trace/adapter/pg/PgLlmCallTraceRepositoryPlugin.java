package ai.mindconnect.agent.trace.adapter.pg;

import ai.mindconnect.agent.management.api.port.out.SessionCleanup;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The traces of the LLM calls in the Postgres database the {@link Sql} works on, created on first use. */
public final class PgLlmCallTraceRepositoryPlugin implements Plugin {

    private final int maxTracesPerSession;

    /** @param maxTracesPerSession how many traces a session keeps before the oldest go */
    public PgLlmCallTraceRepositoryPlugin(int maxTracesPerSession) {
        this.maxTracesPerSession = maxTracesPerSession;
    }

    @Override
    public String name() {
        return "trace-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmCallTraceRepository.class, () -> new PgLlmCallTraceRepository(registry.get(Sql.class),
                maxTracesPerSession, registry.get(ScopeSupplier.class)).initSchema());
        // A session's traces go with it.
        registry.contribute(SessionCleanup.class,
                session -> registry.get(LlmCallTraceRepository.class).deleteBySession(session.id()));
    }
}
