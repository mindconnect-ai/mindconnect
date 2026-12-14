package ai.mindconnect.agent.admin.ui.session;

import java.util.List;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.session.CallerSessionAccess;
import ai.mindconnect.agent.admin.session.SessionCost;
import ai.mindconnect.agent.admin.session.SessionCostService;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/** Session usage dialog: what one session, or all of a user's sessions of an agent, used and cost. */
@UiEndpoint(name = "SessionUsage", value = "/admin", routes = "ai.mindconnect.agent.admin.ui.route")
public class SessionUsageUiService {

    static final String AGENT_DIALOG_ID = "agent-usage-dialog";

    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    private final SessionCostService sessionCostService;
    private final CallerSessionAccess sessionAccess;

    public SessionUsageUiService(ManagementRuntime runtime, SessionCostService sessionCostService,
                                 CallerSessionAccess sessionAccess) {
        this.sessionManagement = runtime.current().sessionManagement();
        this.agentManagement = runtime.current().agentManagement();
        this.sessionCostService = sessionCostService;
        this.sessionAccess = sessionAccess;
    }

    @UiGet("/sessions/{sessionId}/usage")
    public UiResponse sessionUsage(String sessionId, @UiQuery boolean dialog) {
        SessionId id = SessionId.of(sessionId);
        if (sessionAccess.findForInspecting(id).isEmpty()) {
            throw DomainException.notFound("Session", sessionId);
        }
        SessionCost cost = sessionCostService.costOf(id)
                .orElseThrow(() -> DomainException.notFound("Session", sessionId));
        UiPage page = page("/admin/sessions/" + id.value() + "/usage",
                new SessionUsageComponent("session-usage-" + id.value(),
                        "This session and its sub-agents", cost));
        if (dialog) return UiResponse.patch(SessionUiService.sessionDialog("Usage and cost", page));
        return UiResponse.page(page);
    }

    @UiGet("/agents/{id}/usage")
    public UiPatch agentUsage(String id, @UiValue UserId user) {
        AgentId agentId = AgentId.of(id);
        ManagedAgent agent = agentManagement.findAgentById(agentId)
                .orElseThrow(() -> DomainException.notFound("Agent", id));
        List<ManagedSession> listed = sessionManagement.getSessions(user, agentId);
        SessionCost cost = sessionCostService.costOf(listed);
        UiPage page = page("/admin/agents/" + agentId.value() + "/usage",
                new SessionUsageComponent("agent-usage-" + agentId.value(),
                        "Your " + listed.size() + " sessions of " + agent.definition().name()
                                + ", with their sub-agents", cost));
        return DialogPatch.openWide(AGENT_DIALOG_ID, "Usage and cost", page.getNode());
    }

    private static UiPage page(String path, SessionUsageComponent component) {
        return UiPage.of(path, component.render());
    }
}
