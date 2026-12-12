package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.service.CallerSessionAccess;
import ai.mindconnect.agent.admin.service.SessionCost;
import ai.mindconnect.agent.admin.service.SessionCostService;
import ai.mindconnect.agent.admin.ui.component.SessionUsageComponent;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

import java.util.List;

/**
 * What a session used and cost, and what all of a user's sessions of one agent cost together,
 * each in a dialog opened on a click. Counting reads every message of the sessions and of the
 * sessions under them, which is why the list of sessions shows no cost per row and asks here.
 */
@UiEndpoint(name = "SessionUsage", value = "/admin/api", routes = "ai.mindconnect.agent.admin.ui.route")
public class SessionUsageUiService {

    static final String AGENT_DIALOG_ID = "agent-usage-dialog";

    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    private final SessionCostService sessionCostService;
    /** Whether the caller may look into a session: its owner or an admin of its namespace. */
    private final CallerSessionAccess sessionAccess;

    public SessionUsageUiService(PluginRegistry registry, SessionCostService sessionCostService,
                                 CallerSessionAccess sessionAccess) {
        this.sessionManagement = registry.get(SessionManagement.class);
        this.agentManagement = registry.get(AgentManagement.class);
        this.sessionCostService = sessionCostService;
        this.sessionAccess = sessionAccess;
    }

    /** The session's usage and cost, those of its child sessions included, as a page or a dialog. Page or patch. */
    @UiGet("/sessions/{sessionId}/usage")
    public UiResponse sessionUsage(String sessionId, @UiQuery boolean dialog) {
        SessionId id = SessionId.of(sessionId);
        // Someone else's session in a namespace the caller does not administer is not found.
        if (sessionAccess.ownedOrAdministered(id).isEmpty()) {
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

    /** All of {@code user}'s sessions of the agent, as the agent's Sessions tab lists them, counted together. */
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
        UiDialog dialog = UiDialog.of("Usage and cost", null, page.getNode());
        dialog.setId(AGENT_DIALOG_ID);
        dialog.withCssClass("sui-dialog--wide");
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(AGENT_DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    private static UiPage page(String path, SessionUsageComponent component) {
        return UiPage.of(path, component.render());
    }
}
