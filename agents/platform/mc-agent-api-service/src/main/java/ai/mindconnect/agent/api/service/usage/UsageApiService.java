package ai.mindconnect.agent.api.service.usage;

import java.util.List;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.llm.SessionUsageMapper;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.llm.management.domain.LlmUsage;
import ai.mindconnect.llm.management.port.in.LlmCostService;

/**
 * What a session, or the caller's sessions of an agent, used and cost. Usage is counted with the sub-agent
 * sessions under a session, since their tokens are spent for it.
 */
public final class UsageApiService {

    private final ManagementRuntime runtime;

    public UsageApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public UsageView getSessionUsage(SessionId sessionId) {
        ManagedSession session = runtime.sessionManagement().findSession(sessionId)
                .orElseThrow(RequestRefusedException::noSuchSession);
        return priced(usageOf(session));
    }

    /** The usage of the caller's own sessions of {@code agentId}. */
    public UsageView getAgentUsage(AgentId agentId) {
        runtime.agentManagement().findAgentById(agentId).orElseThrow(() -> new RequestRefusedException(
                RequestRefusedException.Reason.NOT_FOUND, "No such agent: " + agentId.value()));
        SessionUsage total = SessionUsage.NONE;
        for (ManagedSession session : runtime.sessionManagement().getSessions(runtime.scope().user(), agentId)) {
            total = total.plus(usageOf(session));
        }
        return priced(total);
    }

    private SessionUsage usageOf(ManagedSession session) {
        return runtime.get(SessionService.class).getUsageWithChildSessions(session.id());
    }

    private UsageView priced(SessionUsage usage) {
        List<LlmUsage> usages = SessionUsageMapper.llmUsages(usage);
        LlmCostService llmCostService = runtime.get(LlmCostService.class);
        return new UsageView(usage, llmCostService.getCost(usages), llmCostService.getCosts(usages));
    }
}
