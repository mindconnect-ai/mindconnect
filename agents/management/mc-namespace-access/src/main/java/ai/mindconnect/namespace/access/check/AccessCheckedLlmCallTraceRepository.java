package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTraceHeader;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The model calls of the sessions as whoever the current work runs for may reach them: what a session's calls were
 * needs {@link AccessAction#READ} on the session, deleting them what deleting the session needs. A session the current
 * work may not read does not exist to it: its calls are not found, and a call asked for by its turn or its id is left
 * out. Writing a call passes, as the runtime writes it for the turn it runs. The access plugin decorates the
 * registry's one with it ({@link AccessCheck}).
 */
final class AccessCheckedLlmCallTraceRepository implements LlmCallTraceRepository {

    private final LlmCallTraceRepository traceRepository;
    private final SessionGuard sessionGuard;

    AccessCheckedLlmCallTraceRepository(LlmCallTraceRepository traceRepository, SessionGuard sessionGuard) {
        this.traceRepository = traceRepository;
        this.sessionGuard = sessionGuard;
    }

    /** Decorates the registry's model calls, each session asked about through {@code sessionGuard}. */
    static void install(PluginRegistry registry, Supplier<SessionGuard> sessionGuard) {
        registry.decorate(LlmCallTraceRepository.class, traceRepository -> new AccessCheckedLlmCallTraceRepository(
                traceRepository, sessionGuard.get()));
    }

    @Override
    public void save(LlmCallTrace trace) {
        traceRepository.save(trace);
    }

    @Override
    public List<LlmCallTrace> findByTurn(TurnId turn) {
        return traceRepository.findByTurn(turn).stream().filter(this::readable).toList();
    }

    @Override
    public List<LlmCallTrace> findBySession(SessionId session) {
        sessionGuard.require(session, AccessAction.READ);
        return traceRepository.findBySession(session);
    }

    @Override
    public List<? extends LlmCallTraceHeader> findHeadersBySession(SessionId session) {
        sessionGuard.require(session, AccessAction.READ);
        return traceRepository.findHeadersBySession(session);
    }

    @Override
    public List<LlmCallTrace> findDescendants(TurnId root) {
        return traceRepository.findDescendants(root).stream().filter(this::readable).toList();
    }

    @Override
    public Optional<LlmCallTrace> findById(TraceId id) {
        return traceRepository.findById(id).filter(this::readable);
    }

    @Override
    public void deleteBySession(SessionId session) {
        sessionGuard.require(session, AccessAction.DELETE);
        traceRepository.deleteBySession(session);
    }

    /** A call of no session, or of one the current work may read. */
    private boolean readable(LlmCallTraceHeader trace) {
        return trace.context() == null || !sessionGuard.hides(trace.context().sessionId());
    }
}
