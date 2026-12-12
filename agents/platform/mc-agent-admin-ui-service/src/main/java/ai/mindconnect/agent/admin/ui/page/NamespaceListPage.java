package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.EnvironmentVariableComponent;
import ai.mindconnect.agent.admin.ui.component.InviteFormComponent;
import ai.mindconnect.agent.admin.ui.component.NamespaceGroupComponent;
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
 * The namespaces the signed-in user may work in, each with its people and
 * their roles, and the way to create a new, empty one: nothing is copied into it.
 */
public final class NamespaceListPage extends AdminPage {

    public static final String API = "/admin/api/namespaces";
    public static final String NAVIGATE = "/admin/namespaces";
    public static final String CREATE_FORM_ID = "namespace-create-form";

    private final Actor me;
    private final Namespace active;
    private final List<NamespaceDefinition> namespaces;
    private final List<User> users;
    private final Namespace defaultNamespace;
    /**
     * Whether the default namespace takes every signed-in user: until somebody
     * is named in {@code mindconnect.namespace-admins}.
     */
    private final boolean defaultOpen;
    /** The id of the namespace of their own the user may create under this address; null when there is none to offer. */
    private final String personalOffer;
    /** Whether the user may create namespaces, as the access policy answers ({@code access.namespace-creators}). */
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

    /** Leaves out "New namespace" for somebody the installation does not let create namespaces. */
    public NamespaceListPage mayCreate(boolean allowed) {
        this.mayCreate = allowed;
        return this;
    }

    @Override
    public UiPage render() {
        UiStack root = UiStack.of("namespaces-page").gap(16);
        root.child(UiText.of("namespaces-intro",
                "A namespace holds everything: agents, LLM configs, skills, sessions, files, vector stores, "
                        + "workflows, MCP servers. You work in one at a time — pick it in the header. "
                        + "A new namespace starts with the agents, LLM configs and skills the installation "
                        + "brings; add more from the Registry."));
        if (mayCreate) {
            UiStack head = UiStack.of("namespaces-actions").direction(UiStack.Direction.HORIZONTAL).gap(8);
            head.child(UiAction.primary("namespace-create", "New namespace").icon("add").dispatch("GET", API + "/new"));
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

    /** Created only on request: arriving under an address is no reason to have another namespace. */
    private UiNode personalOffer() {
        UiStack offer = UiStack.of("namespace-personal-offer").direction(UiStack.Direction.HORIZONTAL).gap(8);
        offer.child(UiText.of("namespace-personal-offer-text",
                "You have no namespace of your own under this address. Create '" + personalOffer
                        + "' — empty, with you as its admin — to work next to the shared namespaces."));
        offer.child(UiAction.secondary("namespace-personal-create", "Create a namespace of your own").icon("add")
                .dispatch("POST", API + "/personal"));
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
            // Convenience only: the server checks every one of these again.
            table.rowAction(UiAction.secondary("promote", "Make admin").icon("shield")
                            .confirm("Let this person shape the namespace — agents, LLM configs, workflows, "
                                    + "variables, and who else is in it?")
                            .dispatch("POST", API + "/" + id + "/members/{id}/promote"))
                    .rowAction(UiAction.secondary("demote", "Make user").icon("user")
                            .confirm("Take the namespace's content out of this person's hands? "
                                    + "They keep the chat and may run its workflows.")
                            .dispatch("POST", API + "/" + id + "/members/{id}/demote"))
                    .rowAction(UiAction.danger("remove", "Remove").icon("delete")
                            .confirm("Remove this member from the namespace? Their sessions there stay.")
                            .dispatch("DELETE", API + "/" + id + "/members/{id}"));
        }
        switchAction(table, ns);
        if (ns.isCreator(me)) {
            table.action(UiAction.danger("delete-" + id, "Delete namespace").icon("delete")
                    .confirm("Delete '" + ns.label() + "' with everything in it — agents, sessions, files, workflows, "
                            + "vector stores, MCP servers? This cannot be undone.")
                    .dispatch("DELETE", API + "/" + id));
        } else {
            table.action(UiAction.secondary("leave-" + id, "Leave").icon("log-out")
                    .confirm("Leave '" + ns.label() + "'? You will need a new invitation to come back.")
                    .dispatch("POST", API + "/" + id + "/leave"));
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
            card.child(EnvironmentVariableComponent.namespaceTable(ns, API));
        }
        return card;
    }

    /** Every listed namespace but the current one: the list holds only those this address serves. */
    private void switchAction(UiTable table, NamespaceDefinition ns) {
        if (ns.id().equals(active)) return;
        String id = ns.id().value();
        table.action(UiAction.secondary("switch-" + id, "Switch to").icon("arrow-right")
                .dispatch("POST", API + "/switch/" + id));
    }

    private static UiForm inviteForm(NamespaceDefinition ns) {
        String id = ns.id().value();
        return InviteFormComponent.of("namespace-" + id + "-invite", null, null, API + "/" + id + "/members");
    }

    private Map<String, Object> memberRow(Email entry, String role) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", entry.value());
        row.put("user", label(entry));
        row.put("role", role);
        return row;
    }

    /** The account's name once somebody signed in under the address, the bare address before. */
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

    /** The "New namespace" dialog body; {@code error} keeps the form open with the reason. */
    public static UiForm createForm(String error) {
        UiForm form = UiForm.of(CREATE_FORM_ID, null)
                .field(UiField.text("id", "Id", null).asEditable().asRequired()
                        .placeholder("e.g. acme, research, my-sandbox")
                        .hint("Lower-case letters, digits, '-' and '_' — it names the directory and the URL prefix, and cannot change."))
                .field(UiField.text("displayName", "Name", null).asEditable()
                        .placeholder("What to show in the switcher; the id when empty"))
                .action(UiAction.primary("create", "Create and switch").icon("add")
                        .dispatch("POST", API, CREATE_FORM_ID))
                .action(UiAction.secondary("cancel", "Cancel")
                        .dispatch("POST", API + "/dialog/close"));
        if (error != null) {
            form.error(error);
        }
        return form;
    }
}
