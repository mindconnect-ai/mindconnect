package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.admin.namespaces.PersonalNamespace;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceListPage;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceLanding;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Map;

/**
 * What of the namespaces screen enters a namespace: the switch, a namespace of one's own, leaving or deleting the
 * one the user works in. {@link NamespaceUiService} decides; this makes the namespace the browser session's and
 * answers with a redirect to the agents list rather than a patch: the whole shell has to be rendered again in the
 * new namespace, and the SPA follows the redirect to a fresh page. The rest of the screen is the UI service's.

 */
@RestController
@RequestMapping(NamespaceListPage.API)
public class NamespaceUiController {

    static final URI AFTER_SWITCH = URI.create("/admin/api/agents");

    private final NamespaceUiService namespaceUiService;
    private final NamespaceService namespaceService;
    private final UserService userService;
    private final HostNamespaceResolver hostNamespaceResolver;
    private final PersonalNamespace personal;

    public NamespaceUiController(NamespaceUiService namespaceUiService, NamespaceService namespaceService,
                                 UserService userService, HostNamespaceResolver hostNamespaceResolver, PersonalNamespace personal) {
        this.namespaceUiService = namespaceUiService;
        this.namespaceService = namespaceService;
        this.userService = userService;
        this.hostNamespaceResolver = hostNamespaceResolver;
        this.personal = personal;
    }

    @PostMapping("/switch/{id}")
    public ResponseEntity<Object> switchTo(@CurrentUser UserId me, @PathVariable("id") String id,
                                           HttpServletRequest request) {
        return answer(request, namespaceUiService.switchTo(me, id));
    }

    @PostMapping
    public ResponseEntity<Object> create(@CurrentUser UserId user, @RequestBody Map<String, Object> raw,
                                         HttpServletRequest request) {
        FormBody body = new FormBody(raw);
        NamespaceDefinition created;
        try {
            created = personal.create(user, body.str("id"), body.str("displayName"),
                    hostNamespaceResolver.namespaceOf(request.getServerName()).orElse(null));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.ok(DialogPatch.open(NamespaceUiService.CREATE_DIALOG_ID, "New namespace",
                    NamespaceListPage.createForm(e.getMessage())));
        }
        NamespaceSelection.select(request, created.id());
        userService.selectNamespace(user, created.id());
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(AFTER_SWITCH).build();
    }

    @PostMapping("/personal")
    public ResponseEntity<Object> createPersonal(@CurrentUser UserId me, HttpServletRequest request) {
        return answer(request, namespaceUiService.createPersonal(me));
    }

    @PostMapping("/{id}/leave")
    public ResponseEntity<Object> leave(@CurrentUser UserId me, @PathVariable("id") String id,
                                        HttpServletRequest request) {
        return answer(request, namespaceUiService.leave(me, id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Object> delete(@CurrentUser UserId me, @PathVariable("id") String id,
                                         HttpServletRequest request) {
        return answer(request, namespaceUiService.delete(me, id));
    }

    static ResponseEntity<Object> answer(HttpServletRequest request, NamespaceLanding landing) {
        if (landing.entered() == null) return ResponseEntity.ok(landing.shown());
        NamespaceSelection.select(request, landing.entered());
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(AFTER_SWITCH).build();
    }

}
