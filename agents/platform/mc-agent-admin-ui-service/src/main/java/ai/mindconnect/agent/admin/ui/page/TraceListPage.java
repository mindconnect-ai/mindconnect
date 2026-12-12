package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.TraceTableComponent;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTraceHeader;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.llm.management.domain.LlmCost;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiSection;

import java.util.List;
import java.util.Map;

/**
 * LLM-call-trace inspector page: the session's calls (including those of
 * its sub-agents) as one searchable, sortable, paged table, each row
 * opening a detail dialog with the request, the response and the raw
 * event stream of that call.
 */
public final class TraceListPage extends AdminPage {

    private final SessionId session;
    private final String agentName;
    private final List<? extends LlmCallTraceHeader> traces;
    private final Map<TraceId, LlmCost> costs;

    /**
     * @param agentName the agent the session runs as, for the heading
     * @param costs     what each call cost, by trace id
     */
    public TraceListPage(SessionId session, String agentName, List<? extends LlmCallTraceHeader> traces,
                      Map<TraceId, LlmCost> costs) {
        this.session = session;
        this.agentName = agentName;
        this.traces = traces;
        this.costs = costs;
    }

    @Override
    public UiPage render() {
        String sessionId = session.value();
        var table = new TraceTableComponent(session, traces).costs(costs).render();
        var section = UiSection.of("traces-session-" + sessionId,
                        "Traces — " + agentName + " (" + traces.size() + " calls)")
                .section("traces", null, table);
        return UiPage.of("/admin/sessions/" + sessionId + "/traces", section);
    }
}
