package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.service.CallerSessionAccess;
import ai.mindconnect.adminui.service.SessionCost;
import ai.mindconnect.adminui.service.SessionCostService;
import ai.mindconnect.adminui.ui.component.SessionUsageComponent;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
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

    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    private final SessionCostService sessionCostService;
    /** Whether the caller may look into a session: its owner or an admin of its namespace. */
    private final CallerSessionAccess sessionAccess;

    public SessionUsageUiController(PluginRegistry registry, SessionCostService sessionCostService,
                                    CallerSessionAccess sessionAccess) {
        this.sessionManagement = registry.get(SessionManagement.class);
        this.agentManagement = registry.get(AgentManagement.class);
        this.sessionCostService = sessionCostService;
        this.sessionAccess = sessionAccess;
    }

    /** The session's usage and cost, those of its child sessions included. */
    @GetMapping("/sessions/{sessionId}/usage")
    public ResponseEntity<?> sessionUsage(@PathVariable("sessionId") String sessionIdValue,
                                          @RequestParam(value = "dialog", defaultValue = "false") boolean dialog) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        // Someone else's session in a namespace the caller does not administer is not found.
        if (sessionAccess.ownedOrAdministered(sessionId).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return sessionCostService.costOf(sessionId)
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
        return agentManagement.find(agentId)
                .<ResponseEntity<?>>map(agent -> {
                    List<ManagedSession> listed = sessionManagement.list(UserId.of(user.getPreferredUsername()), agentId);
                    SessionCost cost = sessionCostService.costOf(listed);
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
