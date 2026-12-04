package ai.mindconnect.adminui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.plugin.llm.SessionUsageMapper;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.trace.domain.LlmCallTraceHeader;
import ai.mindconnect.agent.trace.domain.TraceId;
import ai.mindconnect.llm.gateway.service.LlmCostService;
import ai.mindconnect.llm.management.domain.LlmCost;
import ai.mindconnect.llm.management.domain.LlmUsage;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What sessions and their LLM calls cost, as the screens show it. A session's cost includes
 * that of its child sessions: a sub-agent's calls are paid for by whoever started the session.
 *
 * <p>Counting a session reads all its messages and those of every session under it, so the
 * screens ask for it on demand — one session's dialog, one agent's total on a click — and never
 * for every row of a list.
 */
@Service
public class SessionCostService {

    private final SessionService sessionService;
    private final LlmCostService llmCostService;

    public SessionCostService(SessionService sessionService, LlmPriceRepository llmPriceRepository, LlmConfigRepository llmConfigRepository) {
        this.sessionService = Objects.requireNonNull(sessionService, "sessionService");
        this.llmCostService = new LlmCostService(llmPriceRepository, llmConfigRepository);
    }

    /** What the session and every session under it cost; empty for no such session. */
    public Optional<SessionCost> costOf(SessionId sessionId) {
        return sessionService.findSession(sessionId).map(Session::id).map(sessionService::getUsageIncludingChildSessions).map(this::costOf);
    }

    /** What {@code sessions} cost together, each with the sessions under it; a session gone meanwhile adds nothing. */
    public SessionCost costOf(List<ManagedSession> sessions) {
        SessionUsage total = SessionUsage.NONE;
        for (ManagedSession session : sessions) {
            total = total.plus(sessionService.findSession(session.id())
                    .map(Session::id).map(sessionService::getUsageIncludingChildSessions).orElse(SessionUsage.NONE));
        }
        return costOf(total);
    }

    /** What {@code usage} costs at the stored prices, in all and per model and day. */
    public SessionCost costOf(SessionUsage usage) {
        List<LlmUsage> usages = SessionUsageMapper.llmUsages(usage);
        return new SessionCost(usage, llmCostService.cost(usages), llmCostService.costOfEach(usages));
    }

    /**
     * What each call cost, by its trace id, priced by its config, model and the UTC day it started;
     * a call that names no model or used no tokens has no entry, because there is nothing to price.
     */
    public Map<TraceId, LlmCost> costOfCalls(List<? extends LlmCallTraceHeader> calls) {
        List<? extends LlmCallTraceHeader> priced = calls.stream().filter(SessionCostService::hasUsage).toList();
        List<LlmCost> each = llmCostService.costOfEach(priced.stream().map(SessionCostService::usageOf).toList());
        Map<TraceId, LlmCost> byId = new HashMap<>();
        for (int i = 0; i < priced.size(); i++) {
            byId.put(priced.get(i).id(), each.get(i));
        }
        return byId;
    }

    private static boolean hasUsage(LlmCallTraceHeader call) {
        return call.id() != null && call.modelName() != null && !call.modelName().isBlank()
                && call.promptTokens() + call.completionTokens() > 0;
    }

    private static LlmUsage usageOf(LlmCallTraceHeader call) {
        LocalDate day = call.startedAt() == null ? null : call.startedAt().atOffset(ZoneOffset.UTC).toLocalDate();
        return new LlmUsage(call.llmConfigName(), call.modelName(), day, call.promptTokens(),
                call.cachedPromptTokens(), call.completionTokens());
    }
}
