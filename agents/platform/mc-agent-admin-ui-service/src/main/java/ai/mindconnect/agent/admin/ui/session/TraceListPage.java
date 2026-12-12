package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTraceHeader;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.llm.management.domain.LlmCost;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiSection;

import java.util.List;
import java.util.Map;

/**
 * Session traces inspector: the session's LLM calls as one searchable, sortable, paged table
 * opening a detail dialog per call.
 */
final class TraceListPage {

    private final SessionId session;
    private final String agentName;
    private final List<? extends LlmCallTraceHeader> traces;
    private final Map<TraceId, LlmCost> costs;

    public TraceListPage(SessionId session, String agentName, List<? extends LlmCallTraceHeader> traces,
                      Map<TraceId, LlmCost> costs) {
        this.session = session;
        this.agentName = agentName;
        this.traces = traces;
        this.costs = costs;
    }

    public UiPage render() {
        String sessionId = session.value();
        var table = new TraceTableComponent(session, traces).costs(costs).render();
        var section = UiSection.of("traces-session-" + sessionId,
                        "Traces — " + agentName + " (" + traces.size() + " calls)")
                .section("traces", null, table);
        return UiPage.of("/admin/sessions/" + sessionId + "/traces", section);
    }
}
