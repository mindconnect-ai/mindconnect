package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.service.SessionCost;
import ai.mindconnect.adminui.service.SessionCostService;
import ai.mindconnect.adminui.ui.component.SessionUsageComponent;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.management.api.port.in.SessionManagement;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * What a session used and cost, and what all of a user's sessions of one agent cost together,
 * each in a dialog opened on a click. Counting reads every message of the sessions and of the
 * sessions under them, which is why the list of sessions shows no cost per row and asks here.
 */
@RestController
@RequestMapping("/admin/api")
public class SessionUsageUiController {

    static final String AGENT_DIALOG_ID = "agent-usage-dialog";

    private final SessionManagement sessions;
    private final AgentManagement agents;
    private final SessionCostService costs;

    public SessionUsageUiController(PluginRegistry registry, SessionCostService costs) {
        this.sessions = registry.get(SessionManagement.class);
        this.agents = registry.get(AgentManagement.class);
        this.costs = costs;
    }

    /** The session's usage and cost, those of its child sessions included. */
    @GetMapping("/sessions/{sessionId}/usage")
    public ResponseEntity<?> sessionUsage(@PathVariable("sessionId") String sessionIdValue,
                                          @RequestParam(value = "dialog", defaultValue = "false") boolean dialog) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        return costs.costOf(sessionId)
                .<ResponseEntity<?>>map(cost -> {
                    UiPage page = page("/admin/sessions/" + sessionId.value() + "/usage",
                            new SessionUsageComponent("session-usage-" + sessionId.value(),
                                    "This session and its sub-agents", cost));
                    if (dialog) return SessionUiController.sessionDialog(sessionId, "Usage and cost", page);
                    return ResponseEntity.ok(page);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** All the caller's sessions of the agent, as the agent's Sessions tab lists them, counted together. */
    @GetMapping("/agents/{id}/usage")
    public ResponseEntity<?> agentUsage(@PathVariable("id") String agentIdValue,
                                        @AuthenticationPrincipal OidcUser user) {
        AgentId agentId = AgentId.of(agentIdValue);
        return agents.find(agentId)
                .<ResponseEntity<?>>map(agent -> {
                    List<ManagedSession> listed = sessions.list(UserId.of(user.getPreferredUsername()), agentId);
                    SessionCost cost = costs.costOf(listed);
                    UiPage page = page("/admin/agents/" + agentId.value() + "/usage",
                            new SessionUsageComponent("agent-usage-" + agentId.value(),
                                    "Your " + listed.size() + " sessions of " + agent.definition().name()
                                            + ", with their sub-agents", cost));
                    return dialog(page);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** Over whatever is on screen, like the session dialogs; re-opening replaces it. */
    private static ResponseEntity<UiPatch> dialog(UiPage inner) {
        UiDialog dialog = UiDialog.of("Usage and cost", null, inner.getNode());
        dialog.setId(AGENT_DIALOG_ID);
        dialog.withCssClass("sui-dialog--wide");
        return ResponseEntity.ok(UiPatch.of()
                .patch(UiPatch.Operation.remove(AGENT_DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog)));
    }

    private static UiPage page(String path, SessionUsageComponent component) {
        return UiPage.of(path, component.render());
    }
}
