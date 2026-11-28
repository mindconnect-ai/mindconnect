package ai.mindconnect.agent.trace.adapter;

import ai.mindconnect.agent.management.api.port.out.SessionCleanup;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The traces of the LLM calls kept in memory, gone with the process. */
public final class InMemoryLlmCallTraceRepositoryPlugin implements Plugin {

    private final int maxTracesPerSession;

    /** @param maxTracesPerSession how many traces a session keeps before the oldest go */
    public InMemoryLlmCallTraceRepositoryPlugin(int maxTracesPerSession) {
        this.maxTracesPerSession = maxTracesPerSession;
    }

    @Override
    public String name() {
        return "trace-repository-in-memory";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmCallTraceRepository.class,
                () -> new InMemoryLlmCallTraceRepository(maxTracesPerSession, registry.get(ScopeSupplier.class)));
        // A session's traces go with it.
        registry.contribute(SessionCleanup.class,
                session -> registry.get(LlmCallTraceRepository.class).deleteBySession(session.id()));
    }
}
