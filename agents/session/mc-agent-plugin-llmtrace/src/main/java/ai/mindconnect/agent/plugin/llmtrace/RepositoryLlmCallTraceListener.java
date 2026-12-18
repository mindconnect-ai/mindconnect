package ai.mindconnect.agent.plugin.llmtrace;

import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceContext;
import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.llm.model.domain.LlmCallEvent;

/**
 * Every provider call of a turn into the application's trace repository,
 * request and response as the gateway saw them. A call made for no turn is not traced.
 */
final class RepositoryLlmCallTraceListener implements LlmCallTraceListener {

    private final LlmCallTraceRepository llmCallTraceRepository;
    private final Supplier<TurnService> turns;

    RepositoryLlmCallTraceListener(LlmCallTraceRepository llmCallTraceRepository, Supplier<TurnService> turns) {
        this.llmCallTraceRepository = llmCallTraceRepository;
        this.turns = turns;
    }

    @Override
    public void onCall(TurnId turnId, LlmCallEvent event) {
        turns.get().findTurn(turnId).ifPresent(turn -> llmCallTraceRepository.save(LlmCallTrace.of(
                new TraceContext(turn.sessionId(), turnId, null, 0, turn.agent().name()),
                event)));
    }
}
