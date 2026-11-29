package ai.mindconnect.agent.trace.plugin;

import java.util.List;

import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.api.port.out.SessionCleanup;
import ai.mindconnect.agent.trace.adapter.memory.InMemoryLlmCallTraceRepository;
import ai.mindconnect.agent.session.api.port.in.TurnService;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Keeps every model call of a turn in the trace repository a store plugin
 * provides, in memory where none does; a session's traces go with it. Traces are something management keeps; the runtime only offers
 * the listener its model calls report to, so it is installed here and not by
 * the runtime's LLM plugin.
 */
public final class LlmCallTracePlugin implements Plugin {

    /** How many traces a session keeps, the oldest dropped first: read by every trace repository plugin. */
    public static final Setting<Integer> MAX_PER_SESSION = Setting.number("agent.trace.max-per-session",
            "how many model call traces a session keeps").defaultsTo(50);

    @Override
    public String name() {
        return "llm-call-trace";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(MAX_PER_SESSION);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(LlmCallTraceRepository.class, () -> new InMemoryLlmCallTraceRepository(
                registry.setting(MAX_PER_SESSION), registry.get(ScopeSupplier.class)));
        registry.contribute(SessionCleanup.class,
                session -> registry.get(LlmCallTraceRepository.class).deleteBySession(session.id()));
        registry.provide(LlmCallTraceListener.class, () -> new RepositoryLlmCallTraceListener(
                registry.get(LlmCallTraceRepository.class), registry.supplier(TurnService.class)));
    }
}
