package ai.mindconnect.agent.plugin.llmtrace;

import java.util.List;

import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.plugin.llmtrace.adapter.memory.InMemoryLlmCallTraceRepository;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * Keeps every model call of a turn in the trace repository a store plugin
 * provides, in memory where none does; a session's traces go with it.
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
                registry.getSetting(MAX_PER_SESSION), registry.get(ScopeSupplier.class)));
        registry.contribute(SessionCleanup.class,
                session -> registry.get(LlmCallTraceRepository.class).deleteBySession(session.id()));
        registry.provide(LlmCallTraceListener.class, () -> new RepositoryLlmCallTraceListener(
                registry.get(LlmCallTraceRepository.class), registry.supplier(TurnService.class)));
    }
}
