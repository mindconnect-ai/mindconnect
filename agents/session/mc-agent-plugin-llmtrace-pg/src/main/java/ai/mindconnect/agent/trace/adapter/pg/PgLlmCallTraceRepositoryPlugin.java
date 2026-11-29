package ai.mindconnect.agent.trace.adapter.pg;

import ai.mindconnect.agent.session.api.port.out.SessionCleanup;
import java.util.List;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.agent.trace.plugin.LlmCallTracePlugin;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The traces of the LLM calls in the Postgres database the {@link Sql} works on, created on first use. */
public final class PgLlmCallTraceRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "trace-repository-pg";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(LlmCallTracePlugin.MAX_PER_SESSION);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmCallTraceRepository.class, () -> new PgLlmCallTraceRepository(registry.get(Sql.class),
                registry.setting(LlmCallTracePlugin.MAX_PER_SESSION), registry.get(ScopeSupplier.class)).initSchema());
        // A session's traces go with it.
        registry.contribute(SessionCleanup.class,
                session -> registry.get(LlmCallTraceRepository.class).deleteBySession(session.id()));
    }
}
