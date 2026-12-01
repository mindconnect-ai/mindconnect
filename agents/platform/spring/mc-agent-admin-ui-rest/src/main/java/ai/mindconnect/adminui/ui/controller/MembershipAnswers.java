package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.port.in.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Optional;

/**
 * What the profile and the namespaces screen both answer to an invitation, a leave and a delete,
 * and where leaving the namespace the request works in lands.
 */
final class MembershipAnswers {

    private MembershipAnswers() {
    }

    static UiToast invited(Email invitee, NamespaceRole role, String id) {
        String may = role == NamespaceRole.ADMIN ? "may now shape" : "may now work in";
        return UiToast.success(invitee + " " + may + " '" + id + "'.").title("Invited");
    }

    static UiToast left(String id) {
        return UiToast.success("You are no longer a member of '" + id + "'.").title("Left");
    }

    static UiToast deleted(String id) {
        return UiToast.success("Namespace '" + id + "' and everything in it are gone.").title("Deleted");
    }

    static UiToast refused(String reason, String title) {
        return UiToast.error(reason).title(title);
    }

    /**
     * Out of the current namespace the default one is entered and the whole shell has to be rendered
     * again: the redirect the SPA follows. Out of another one nothing changes but the screen.
     */
    static Optional<ResponseEntity<Object>> afterLeaving(HttpServletRequest request, UserId me, Namespace left,
                                                         Namespace current, Namespace defaultNamespace,
                                                         UserService userService) {
        if (!left.equals(current)) return Optional.empty();
        enter(request, me, defaultNamespace, userService);
        return Optional.of(ResponseEntity.status(HttpStatus.SEE_OTHER).location(NamespaceUiController.AFTER_SWITCH).build());
    }

    /** For this browser session, and remembered on the user for the next one and the next restart. */
    static void enter(HttpServletRequest request, UserId me, Namespace namespace, UserService userService) {
        NamespaceSelection.select(request, namespace);
        userService.selectNamespace(me, namespace);
    }
}
