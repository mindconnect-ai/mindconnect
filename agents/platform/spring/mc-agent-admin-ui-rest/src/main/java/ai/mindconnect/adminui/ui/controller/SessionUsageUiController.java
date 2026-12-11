package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.SessionUsageRoutes;
import ai.mindconnect.adminui.ui.service.SessionUsageUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The usage of a session and of an agent's sessions over HTTP; {@link SessionUsageUiService} does the work. */
@RestController
@RequestMapping(SessionUsageRoutes.API)
public class SessionUsageUiController {

    private final SessionUsageUiService service;

    public SessionUsageUiController(SessionUsageUiService service) {
        this.service = service;
    }

    /** A {@link UiPage} or a {@link UiPatch}. */
    @GetMapping(SessionUsageRoutes.SESSION_USAGE)
    public Object sessionUsage(@PathVariable("sessionId") String sessionIdValue,
                               @RequestParam(value = "dialog", defaultValue = "false") boolean dialog) {
        return service.sessionUsage(sessionIdValue, dialog);
    }

    @GetMapping(SessionUsageRoutes.AGENT_USAGE)
    public UiPatch agentUsage(@PathVariable("id") String agentIdValue, @CurrentUser UserId user) {
        return service.agentUsage(agentIdValue, user);
    }
}
