package ai.mindconnect.agent.api.service.trace;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.api.service.usage.SessionCostService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTraceHeader;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.llm.management.domain.LlmCost;
import ai.mindconnect.llm.management.port.in.LlmCostService;

/**
 * The traced model calls of a session and of the sub-agent sessions under it. A call is reached through a session
 * the caller may see, so one of another session tree is not found there.
 */
public final class SessionTraceApiService {

    private final ManagementRuntime runtime;

    public SessionTraceApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<TraceView> getTraces(SessionId sessionId) {
        LlmCallTraceRepository repository = repository();
        List<LlmCallTraceHeader> calls = new ArrayList<>();
        for (SessionId inTree : tree(sessionId)) {
            calls.addAll(repository.findHeadersBySession(inTree));
        }
        Map<TraceId, LlmCost> costs = runtime.find(LlmCostService.class)
                .map(llmCostService -> new SessionCostService(runtime.get(SessionService.class), llmCostService)
                        .costOfCalls(calls))
                .orElse(Map.of());
        return calls.stream().map(call -> TraceView.header(call, costs.get(call.id()))).toList();
    }

    public TraceView getTrace(SessionId sessionId, String traceId) {
        List<SessionId> tree = tree(sessionId);
        return repository().findById(TraceId.of(traceId))
                .filter(call -> call.context() != null && tree.contains(call.context().sessionId()))
                .map(TraceView::of)
                .orElseThrow(() -> new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND,
                        "The session has no trace " + traceId));
    }

    private List<SessionId> tree(SessionId sessionId) {
        runtime.sessionManagement().findSession(sessionId).orElseThrow(RequestRefusedException::noSuchSession);
        List<SessionId> tree = new ArrayList<>(List.of(sessionId));
        runtime.sessionManagement().getDescendantSessions(sessionId).forEach(sub -> tree.add(sub.id()));
        return tree;
    }

    private LlmCallTraceRepository repository() {
        return runtime.find(LlmCallTraceRepository.class)
                .orElseThrow(() -> new NotConfiguredException("LLM call tracing"));
    }
}
