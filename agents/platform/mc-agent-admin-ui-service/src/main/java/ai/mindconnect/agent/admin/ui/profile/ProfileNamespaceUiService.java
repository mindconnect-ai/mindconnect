package ai.mindconnect.agent.admin.ui.profile;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.service.NamespaceMemberService;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceLanding;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.port.in.UserService;

import java.util.List;
import java.util.Map;

/**
 * The profile's namespaces tab: inviting into a namespace, leaving one, deleting one. Who may is the namespace
 * service's answer; the tab only chooses between a dialog and the reason why not. Leaving or deleting the namespace
 * the user works in lands them in the one the address serves ({@link NamespaceLanding}), as on the namespaces
 * screen.
 */
@UiEndpoint(name = "ProfileNamespace", value = ProfileNamespaceUiService.API,
        routes = "ai.mindconnect.agent.admin.ui.route")
public class ProfileNamespaceUiService {

    public static final String API = ProfileUiService.API + "/namespaces";
    static final String INVITE_DIALOG_ID = "namespace-invite-dialog";

    private final NamespaceService namespaceService;
    private final NamespaceMemberService namespaceMemberService;
    private final NamespaceOffer offer;
    private final UserService userService;

    public ProfileNamespaceUiService(NamespaceService namespaceService, NamespaceMemberService namespaceMemberService, NamespaceOffer offer,
                                     UserService userService) {
        this.namespaceService = namespaceService;
        this.namespaceMemberService = namespaceMemberService;
        this.offer = offer;
        this.userService = userService;
    }

    /**
     * The action sits on every row, so a namespace the caller does not shape — or the open default one — is
     * answered with the reason instead of a dialog.
     */
    @UiGet("/{id}/invite")
    public UiPatch inviteDialog(@UiValue UserId me, String id) {
        Namespace namespace = new Namespace(id);
        if (namespace.equals(namespaceService.defaultNamespace()) && namespaceService.defaultIsOpen()) {
            return UiPatch.of().toast(UiToast.info("The default namespace is open to every signed-in user.")
                    .title("Nobody to invite"));
        }
        return namespaceService.findNamespace(namespace)
                .filter(ns -> ns.isAdmin(namespaceService.actor(me)))
                .map(ns -> dialog("Invite into " + ns.label(), ProfilePage.inviteForm(ns, null)))
                .orElseGet(() -> UiPatch.of().toast(UiToast.error("Only an admin of '" + id + "' invites.")
                        .title("Not yours to invite into")));
    }

    /** A malformed address, or one already listed, keeps the dialog open and says why. */
    @UiPost("/{id}/members")
    public UiPatch invite(@UiValue UserId me, String id, Map<String, Object> raw) {
        Namespace namespace = new Namespace(id);
        FormBody body = new FormBody(raw);
        Email invitee;
        NamespaceRole role;
        try {
            role = NamespaceRole.of(body.str("role"));
            invitee = namespaceMemberService.invite(namespace, me, body.str("email"), role);
        } catch (IllegalArgumentException e) {
            return namespaceService.findNamespace(namespace)
                    .filter(ns -> ns.isAdmin(namespaceService.actor(me)))
                    .map(ns -> dialog("Invite into " + ns.label(), ProfilePage.inviteForm(ns, e.getMessage())))
                    .orElseGet(() -> UiPatch.of().patch(UiPatch.Operation.remove(INVITE_DIALOG_ID))
                            .toast(UiToast.error(e.getMessage()).title("Not invited")));
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(INVITE_DIALOG_ID))
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACES_ID, ProfilePage.namespaces(
                        namespaceService.actor(me), offer.servedFor(me), namespaceService.defaultNamespace(),
                        namespaceService.defaultIsOpen(), offer.current())))
                .toast(NamespaceUiService.invited(invitee, role, id));
    }

    @UiPost("/dialog/close")
    public UiPatch closeInviteDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(INVITE_DIALOG_ID));
    }

    /** Leaving the current namespace lands the caller in the one the address serves. */
    public NamespaceLanding leave(UserId me, String id) {
        Namespace namespace = new Namespace(id);
        try {
            namespaceMemberService.leave(namespace, me);
        } catch (IllegalArgumentException e) {
            return NamespaceLanding.show(UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not left")));
        }
        return afterLeaving(me, namespace, NamespaceUiService.left(id));
    }

    /** Only its creator may delete a namespace. */
    public NamespaceLanding delete(UserId me, String id) {
        Namespace namespace = new Namespace(id);
        try {
            namespaceMemberService.delete(namespace, me);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return NamespaceLanding.show(UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not deleted")));
        }
        return afterLeaving(me, namespace, NamespaceUiService.deleted(id));
    }

    /**
     * Out of the current namespace the address's one is entered, as on the namespaces screen, and remembered on the
     * user; out of another the tab's tables are drawn again.
     */
    private NamespaceLanding afterLeaving(UserId me, Namespace left, UiToast toast) {
        if (left.equals(offer.current())) {
            Namespace landing = offer.landing();
            userService.selectNamespace(me, landing);
            return NamespaceLanding.enter(landing);
        }
        List<NamespaceDefinition> remaining = offer.servedFor(me);
        return NamespaceLanding.show(UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACES_ID, ProfilePage.namespaces(
                        namespaceService.actor(me), remaining, namespaceService.defaultNamespace(),
                        namespaceService.defaultIsOpen(), offer.current())))
                // A deleted namespace takes its variables with it — the tab must not keep showing them.
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACE_ENVIRONMENT_ID, ProfilePage.namespaceVariables(
                        namespaceService.actor(me), remaining, namespaceService.defaultNamespace(),
                        namespaceService.defaultIsOpen())))
                .toast(toast));
    }

    private static UiPatch dialog(String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(INVITE_DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(INVITE_DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }
}
