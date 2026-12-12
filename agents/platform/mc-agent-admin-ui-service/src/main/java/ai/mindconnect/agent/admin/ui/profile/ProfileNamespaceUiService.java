package ai.mindconnect.agent.admin.ui.profile;

import java.util.LinkedHashMap;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.agent.admin.ui.namespace.InviteFormComponent;
import ai.mindconnect.agent.admin.ui.route.NamespaceRoutes;
import ai.mindconnect.agent.admin.ui.route.ProfileNamespaceRoutes;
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
    static final String INVITE_FORM_ID = "namespace-invite-form";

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
        return namespaces(namespaceService.actor(me), served, namespaceService.defaultNamespace(),
                namespaceService.defaultIsOpen(), offer.current());
    }

    private Optional<NamespaceDefinition> administered(UserId me, Namespace namespace) {
        return namespaceService.findNamespace(namespace).filter(ns -> ns.isAdmin(namespaceService.actor(me)));
    }

    private static UiPatch inviteDialog(NamespaceDefinition ns, String error) {
        return DialogPatch.open(INVITE_DIALOG_ID, "Invite into " + ns.label(), inviteForm(ns, error));
    }

    public static UiNode namespaces(Actor me, List<NamespaceDefinition> namespaces, Namespace defaultNamespace,
                                    boolean defaultOpen, Namespace active) {
        boolean shapesOne = namespaces.stream()
                .anyMatch(ns -> ns.isAdmin(me) && !(ns.id().equals(defaultNamespace) && defaultOpen));
        UiTable table = UiTable.of(ProfilePage.NAMESPACES_ID, "Namespaces").stackOnMobile(true).icon("layers")
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("namespace", "Id"))
                .column(UiTable.Column.text("role", "Your role"))
                .column(UiTable.Column.text("members", "Members"))
                .column(UiTable.Column.text("created", "Created"))
                .rowAction(UiAction.secondary("switch", "Switch to").icon("arrow-right")
                        .onClick(NamespaceRoutes.switchToRow()))
                .rowAction(UiAction.secondary("leave", "Leave").icon("log-out")
                        .confirm("Leave this namespace? You will need a new invitation to come back.")
                        .onClick(ProfileNamespaceRoutes.leaveRow()))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this namespace with everything in it — agents, sessions, files, workflows, "
                                + "vector stores, MCP servers? This cannot be undone.")
                        .onClick(ProfileNamespaceRoutes.deleteRow()));
        if (shapesOne) {
            table.rowAction(UiAction.secondary("invite", "Invite…").icon("user-plus")
                    .onClick(ProfileNamespaceRoutes.inviteDialogRow()));
        }
        for (NamespaceDefinition ns : namespaces) {
            boolean isDefault = ns.id().equals(defaultNamespace) && defaultOpen;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", ns.id().value());
            row.put("name", ns.label() + (ns.id().equals(active) ? " (current)" : ""));
            row.put("namespace", ns.id().value());
            row.put("role", isDefault ? "everyone" : role(ns, me));
            row.put("members", isDefault ? "every signed-in user"
                    : String.valueOf(ns.admins().size() + ns.users().size()));
            row.put("created", ProfilePage.time(ns.createdAt()));
            table.row(row);
        }
        return table;
    }

    private static String role(NamespaceDefinition ns, Actor me) {
        if (ns.isCreator(me)) return "creator";
        return ns.role(me).map(r -> r == NamespaceRole.ADMIN ? "admin" : "user").orElse("—");
    }

    public static UiForm inviteForm(NamespaceDefinition ns, String error) {
        String id = ns.id().value();
        return InviteFormComponent.of(INVITE_FORM_ID, null, error, ProfileNamespaceRoutes.invite(INVITE_FORM_ID, id))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(DialogPatch.close(INVITE_DIALOG_ID)));
    }
}
