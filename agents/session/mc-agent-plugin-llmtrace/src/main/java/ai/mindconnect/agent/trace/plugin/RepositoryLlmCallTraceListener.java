package ai.mindconnect.agent.trace.plugin;

import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.trace.domain.LlmCallTrace;
import ai.mindconnect.agent.trace.domain.TraceContext;
import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.llm.model.domain.LlmCallEvent;

/**
 * Every provider call of a turn into the application's trace repository,
 * request and response as the gateway saw them — what the traces page shows.
 * A call made for no turn, the session title's, is not traced.
 */
final class RepositoryLlmCallTraceListener implements LlmCallTraceListener {

    private final LlmCallTraceRepository llmCallTraceRepository;
    private final Supplier<TurnService> turns;

    RepositoryLlmCallTraceListener(LlmCallTraceRepository llmCallTraceRepository, Supplier<TurnService> turns) {
        this.llmCallTraceRepository = llmCallTraceRepository;
        this.turns = turns;
    }

    @Override
    public void onCall(String turnId, LlmCallEvent event) {
        turns.get().find(TurnId.of(turnId)).ifPresent(turn -> llmCallTraceRepository.save(LlmCallTrace.of(
                new TraceContext(turn.sessionId(), turnId, null, 0, turn.agent().name()),
                event)));
    }
}
