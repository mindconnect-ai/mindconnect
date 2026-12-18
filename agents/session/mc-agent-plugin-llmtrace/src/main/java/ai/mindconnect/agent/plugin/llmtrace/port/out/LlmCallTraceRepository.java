package ai.mindconnect.agent.plugin.llmtrace.port.out;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTraceHeader;

import java.util.List;
import java.util.Optional;

/**
 * Stores LLM call traces, the verbatim provider wire bodies of each turn, for debugging.
 * Adapters may cap traces per session. The things a trace is looked up by, turn and session,
 * bring the tenant with them.
 */
public interface LlmCallTraceRepository {

    /** Persists one trace. Adapters are free to drop traces over a retention cap. */
    void save(LlmCallTrace trace);

    /** All traces of one turn, oldest first. */
    List<LlmCallTrace> findByTurn(TurnId turn);

    /** All traces of the session, oldest first. */
    List<LlmCallTrace> findBySession(SessionId session);

    /**
     * The same traces as {@link #findBySession}, as headers — the list
     * without the payloads. The default serves the full traces; a store with
     * the header's columns answers from those alone.
     */
    default List<? extends LlmCallTraceHeader> findHeadersBySession(SessionId session) {
        return findBySession(session);
    }

    /**
     * Every trace whose {@code parentTurnId} chain leads back to {@code root}, oldest first;
     * the root turn's own traces are not included.
     */
    List<LlmCallTrace> findDescendants(TurnId root);

    Optional<LlmCallTrace> findById(TraceId id);

    /** Deletes every trace belonging to the session. Idempotent. */
    void deleteBySession(SessionId session);
}
