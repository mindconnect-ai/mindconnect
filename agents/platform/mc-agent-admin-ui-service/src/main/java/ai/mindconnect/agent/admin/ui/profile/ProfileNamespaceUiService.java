package ai.mindconnect.agent.admin.ui.profile;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Profile page, namespaces tab: inviting into, leaving and deleting a namespace through the namespaces screen's
 * {@link NamespaceUiService}, answered as patches of the tab.
 */
@UiEndpoint(name = "ProfileNamespace", value = ProfileNamespaceUiService.API,
        routes = "ai.mindconnect.agent.admin.ui.route")
public class ProfileNamespaceUiService {

    public static final String API = ProfileUiService.API + "/namespaces";
    static final String INVITE_DIALOG_ID = "namespace-invite-dialog";

    private final NamespaceService namespaceService;
    private final NamespaceOffer offer;
    private final NamespaceUiService namespaceUiService;

    public ProfileNamespaceUiService(NamespaceService namespaceService, NamespaceOffer offer,
                                     NamespaceUiService namespaceUiService) {
        this.namespaceService = namespaceService;
        this.offer = offer;
        this.namespaceUiService = namespaceUiService;
    }

    @UiGet("/{id}/invite")
    public UiPatch inviteDialog(@UiValue UserId me, String id) {
        Namespace namespace = new Namespace(id);
        if (namespace.equals(namespaceService.defaultNamespace()) && namespaceService.defaultIsOpen()) {
            return UiPatch.of().toast(UiToast.info("The default namespace is open to every signed-in user.")
                    .title("Nobody to invite"));
        }
        return administered(me, namespace)
                .map(ns -> inviteDialog(ns, null))
                .orElseGet(() -> UiPatch.of().toast(UiToast.error("Only an admin of '" + id + "' invites.")
                        .title("Not yours to invite into")));
    }

    @UiPost("/{id}/members")
    public UiPatch invite(@UiValue UserId me, String id, Map<String, Object> raw) {
        Namespace namespace = new Namespace(id);
        UiToast invited;
        try {
            invited = namespaceUiService.invite(me, namespace, new FormBody(raw));
        } catch (IllegalArgumentException e) {
            return administered(me, namespace)
                    .map(ns -> inviteDialog(ns, e.getMessage()))
                    .orElseGet(() -> UiPatch.of().patch(UiPatch.Operation.remove(INVITE_DIALOG_ID))
                            .toast(UiToast.error(e.getMessage()).title("Not invited")));
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(INVITE_DIALOG_ID))
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACES_ID, namespacesTable(me, offer.servedFor(me))))
                .toast(invited);
    }

    @UiPost("/{id}/leave")
    public UiResponse leave(@UiValue UserId me, String id) {
        return namespaceUiService.leave(me, id, toast -> UiResponse.patch(namespacesTab(me, toast)));
    }

    @UiDelete("/{id}")
    public UiResponse delete(@UiValue UserId me, String id) {
        return namespaceUiService.delete(me, id, toast -> UiResponse.patch(namespacesTab(me, toast)));
    }

    private UiPatch namespacesTab(UserId me, UiToast toast) {
        List<NamespaceDefinition> remaining = offer.servedFor(me);
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACES_ID, namespacesTable(me, remaining)))
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACE_ENVIRONMENT_ID, ProfilePage.namespaceVariables(
                        namespaceService.actor(me), remaining, namespaceService.defaultNamespace(),
                        namespaceService.defaultIsOpen())))
                .toast(toast);
    }

    private UiNode namespacesTable(UserId me, List<NamespaceDefinition> served) {
        return ProfilePage.namespaces(namespaceService.actor(me), served, namespaceService.defaultNamespace(),
                namespaceService.defaultIsOpen(), offer.current());
    }

    private Optional<NamespaceDefinition> administered(UserId me, Namespace namespace) {
        return namespaceService.findNamespace(namespace).filter(ns -> ns.isAdmin(namespaceService.actor(me)));
    }

    private static UiPatch inviteDialog(NamespaceDefinition ns, String error) {
        return DialogPatch.open(INVITE_DIALOG_ID, "Invite into " + ns.label(), ProfilePage.inviteForm(ns, error));
    }
}
