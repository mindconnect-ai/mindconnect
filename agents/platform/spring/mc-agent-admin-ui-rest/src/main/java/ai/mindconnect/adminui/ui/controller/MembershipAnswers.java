package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.starter.namespace.HostNamespaces;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.port.in.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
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
     * Out of the current namespace the one the address serves is entered — a brand's own, else the
     * default one — and the whole shell has to be rendered again: the redirect the SPA follows. Out of
     * another one nothing changes but the screen.
     */
    static Optional<ResponseEntity<Object>> afterLeaving(HttpServletRequest request, UserId me, Namespace left,
                                                         Namespace current, NamespaceOffer offer,
                                                         UserService userService) {
        if (!left.equals(current)) return Optional.empty();
        enter(request, me, offer.landing(request), userService);
        return Optional.of(ResponseEntity.status(HttpStatus.SEE_OTHER).location(NamespaceUiController.AFTER_SWITCH).build());
    }

    /** Which namespaces a page may offer: the user's memberships, as far as the address serves them. */
    record NamespaceOffer(NamespaceService service, HostNamespaces hosts) {

        /** Where somebody lands who leaves the namespace they work in: the address's own, else the default one. */
        Namespace landing(HttpServletRequest request) {
            return hosts.namespaceOf(request.getServerName()).orElseGet(service::defaultNamespace);
        }

        /** The caller's namespaces this request's address serves; a switch to any other is refused. */
        List<NamespaceDefinition> servedFor(UserId me) {
            return hosts.servedOf(currentHost(), service.forUser(me), service);
        }

        /** The brand this request's address wears, as its namespace; empty off a request thread or without one. */
        Optional<Namespace> brand() {
            String host = currentHost();
            return host == null ? Optional.empty() : hosts.namespaceOf(host);
        }

        /** The host in the address bar, or null off a request thread. */
        private static String currentHost() {
            return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
                    ? servlet.getRequest().getServerName() : null;
        }
    }

    /** For this browser session, and remembered on the user for the next one and the next restart. */
    static void enter(HttpServletRequest request, UserId me, Namespace namespace, UserService userService) {
        NamespaceSelection.select(request, namespace);
        userService.selectNamespace(me, namespace);
    }
}
