package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.agent.admin.ui.route.NamespaceRoutes;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.admin.ui.common.EnvironmentVariableComponent;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.user.domain.User;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Namespaces screen: the namespaces the user may work in, with their people and roles, and the way
 * to create a new one.
 */
public final class NamespaceListPage {

    public static final String API = "/admin/api/namespaces";
    public static final String NAVIGATE = "/admin/namespaces";
    public static final String CREATE_FORM_ID = "namespace-create-form";

    private final Actor me;
    private final Namespace active;
    private final List<NamespaceDefinition> namespaces;
    private final List<User> users;
    private final Namespace defaultNamespace;
    private final boolean defaultOpen;
    private final String personalOffer;
    private boolean mayCreate = true;

    public NamespaceListPage(Actor me, Namespace active, Namespace defaultNamespace, boolean defaultOpen,
                          List<NamespaceDefinition> namespaces, List<User> users, String personalOffer) {
        this.me = me;
        this.personalOffer = personalOffer;
        this.active = active;
        this.defaultNamespace = defaultNamespace;
        this.defaultOpen = defaultOpen;
        this.namespaces = namespaces;
        this.users = users;
    }

    public NamespaceListPage mayCreate(boolean allowed) {
        this.mayCreate = allowed;
        return this;
    }

    public UiPage render() {
        UiStack root = UiStack.of("namespaces-page").gap(16);
        root.child(UiText.of("namespaces-intro",
                "A namespace holds everything: agents, LLM configs, skills, sessions, files, vector stores, "
                        + "workflows, MCP servers. You work in one at a time — pick it in the header. "
                        + "A new namespace starts with the agents, LLM configs and skills the installation "
                        + "brings; add more from the Registry."));
        if (mayCreate) {
            UiStack head = UiStack.of("namespaces-actions").direction(UiStack.Direction.HORIZONTAL).gap(8);
            head.child(UiAction.primary("namespace-create", "New namespace").icon("add").onClick(NamespaceRoutes.newNamespace()));
            root.child(head);
        }
        if (personalOffer != null) {
            root.child(personalOffer());
        }
        for (NamespaceDefinition ns : namespaces) {
            root.child(namespaceCard(ns));
        }
        return UiPage.of(NAVIGATE, root);
    }

    private UiNode personalOffer() {
        UiStack offer = UiStack.of("namespace-personal-offer").direction(UiStack.Direction.HORIZONTAL).gap(8);
        offer.child(UiText.of("namespace-personal-offer-text",
                "You have no namespace of your own under this address. Create '" + personalOffer
                        + "' — empty, with you as its admin — to work next to the shared namespaces."));
        offer.child(UiAction.secondary("namespace-personal-create", "Create a namespace of your own").icon("add")
                .onClick(NamespaceRoutes.createPersonal()));
        return offer;
    }

    private UiNode namespaceCard(NamespaceDefinition ns) {
        String id = ns.id().value();
        boolean isDefault = ns.id().equals(defaultNamespace) && defaultOpen;
        String title = ns.label() + (ns.label().equals(id) ? "" : " (" + id + ")")
                + (ns.id().equals(active) ? " — current" : "");
        UiStack card = UiStack.of("namespace-" + id).gap(8);
        if (isDefault) {
            UiTable table = UiTable.of("namespace-" + id + "-members", title).stackOnMobile(true).icon("layers")
                    .column(UiTable.Column.text("user", "Members"));
            table.row(Map.of("id", "everyone", "user", "Every signed-in user — the default namespace is open to all."));
            switchAction(table, ns);
            card.child(table);
            card.child(UiText.of("namespace-" + id + "-environment-note",
                    "The default namespace has no variables of its own: a ${VAR} here takes your own value, "
                            + "else the server's environment. A namespace you create can carry variables for everyone in it."));
            return card;
        }
        boolean iAmAdmin = ns.isAdmin(me);
        UiTable table = UiTable.of("namespace-" + id + "-members", title).stackOnMobile(true).icon("layers")
                .column(UiTable.Column.text("user", "Member"))
                .column(UiTable.Column.text("role", "Role"));
        if (iAmAdmin) {
            table.rowAction(UiAction.secondary("promote", "Make admin").icon("shield")
                            .confirm("Let this person shape the namespace — agents, LLM configs, workflows, "
                                    + "variables, and who else is in it?")
                            .onClick(NamespaceRoutes.promoteRow(id)))
                    .rowAction(UiAction.secondary("demote", "Make user").icon("user")
                            .confirm("Take the namespace's content out of this person's hands? "
                                    + "They keep the chat and may run its workflows.")
                            .onClick(NamespaceRoutes.demoteRow(id)))
                    .rowAction(UiAction.danger("remove", "Remove").icon("delete")
                            .confirm("Remove this member from the namespace? Their sessions there stay.")
                            .onClick(NamespaceRoutes.removeRow(id)));
        }
        switchAction(table, ns);
        if (ns.isCreator(me)) {
            table.action(UiAction.danger("delete-" + id, "Delete namespace").icon("delete")
                    .confirm("Delete '" + ns.label() + "' with everything in it — agents, sessions, files, workflows, "
                            + "vector stores, MCP servers? This cannot be undone.")
                    .onClick(NamespaceRoutes.delete(id)));
        } else {
            table.action(UiAction.secondary("leave-" + id, "Leave").icon("log-out")
                    .confirm("Leave '" + ns.label() + "'? You will need a new invitation to come back.")
                    .onClick(NamespaceRoutes.leave(id)));
        }
        for (Email admin : ns.admins()) {
            table.row(memberRow(admin, admin.equals(ns.createdBy()) ? "creator" : "admin"));
        }
        for (Email member : ns.users()) {
            table.row(memberRow(member, "user"));
        }
        card.child(table);
        if (iAmAdmin) {
            card.child(inviteForm(ns));
            card.child(NamespaceGroupComponent.table(ns.id(), ns.groups()));
            card.child(EnvironmentVariableComponent.namespaceTable(ns));
        }
        return card;
    }

    private void switchAction(UiTable table, NamespaceDefinition ns) {
        if (ns.id().equals(active)) return;
        String id = ns.id().value();
        table.action(UiAction.secondary("switch-" + id, "Switch to").icon("arrow-right")
                .onClick(NamespaceRoutes.switchTo(id)));
    }

    private static UiForm inviteForm(NamespaceDefinition ns) {
        String id = ns.id().value();
        String formId = "namespace-" + id + "-invite";
        return InviteFormComponent.of(formId, null, null, NamespaceRoutes.invite(formId, id));
    }

    private Map<String, Object> memberRow(Email entry, String role) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", entry.value());
        row.put("user", label(entry));
        row.put("role", role);
        return row;
    }

    private String label(Email entry) {
        String address = entry.value();
        if (me.matches(entry)) return address + " (you)";
        for (User user : users) {
            if (address.equalsIgnoreCase(user.email())) {
                String name = user.label();
                return name.equalsIgnoreCase(address) ? address : name + " (" + address + ")";
            }
        }
        return address + " — not signed in yet";
    }

    public static UiForm createForm(String error) {
        UiForm form = UiForm.of(CREATE_FORM_ID, null)
                .field(UiField.text("id", "Id", null).asEditable().asRequired()
                        .placeholder("e.g. acme, research, my-sandbox")
                        .hint("Lower-case letters, digits, '-' and '_' — it names the directory and the URL prefix,"
                                + " and cannot change."))
                .field(UiField.text("displayName", "Name", null).asEditable()
                        .placeholder("What to show in the switcher; the id when empty"))
                .action(UiAction.primary("create", "Create and switch").icon("add")
                        .onClick(NamespaceRoutes.create(CREATE_FORM_ID)))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(DialogPatch.close(NamespaceUiService.CREATE_DIALOG_ID)));
        if (error != null) {
            form.error(error);
        }
        return form;
    }
}
