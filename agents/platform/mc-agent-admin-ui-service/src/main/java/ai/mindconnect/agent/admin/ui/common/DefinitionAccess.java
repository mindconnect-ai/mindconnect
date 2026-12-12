package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.agent.admin.ui.route.AccessRoutes;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.AccessService;
import ai.mindconnect.agent.api.service.GrantEdit;
import ai.mindconnect.agent.api.service.Group;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The "Access" field of the forms of agents, tools, MCP servers, vector stores, skills and LLM configs:
 * everyone in the namespace (no grant on the definition's name), or the groups and people picked. It works in the request's
 * namespace through {@link AccessService}, which asks the caller to manage it — a caller who may not gets
 * no field — and tells each change to the audit.
 */
public class DefinitionAccess {

    public static final String MODE = "access";
    public static final String WHO = "accessWho";
    static final String NOTE = "accessNote";
    static final String OTHERS = "accessOthers";
    static final String EVERYONE = "EVERYONE";
    public static final String SELECTED = "SELECTED";

    private final AccessService access;
    private final NamespaceService namespaceService;
    private final ScopeSupplier scope;

    /** @param access the groups and grants of the request's namespace */
    public DefinitionAccess(AccessService access, NamespaceService namespaceService, ScopeSupplier scope) {
        this.access = access;
        this.namespaceService = namespaceService;
        this.scope = scope;
    }

    /** {@link #addTo(UiPage, AccessResource)} for the definition of {@code kind} named {@code name}, null if new. */
    public boolean addTo(UiPage page, String kind, String name) {
        return addTo(page, name == null ? null : AccessService.resource(kind, name));
    }

    /** {@link #save(AccessResource, FormBody)} for the definition of {@code kind} named {@code name}. */
    public void save(String kind, String name, FormBody body) {
        save(AccessService.resource(kind, name), body);
    }

    /**
     * Adds the access fields of {@code what} to the first form on {@code page}; {@code what} null for a
     * definition not saved yet, which starts open to everyone. Nothing is added for a caller who may not
     * manage the namespace.
     *
     * @return whether the fields were added
     */
    public boolean addTo(UiPage page, AccessResource what) {
        UiForm form = formIn(page.getNode());
        if (form == null) return false;
        List<UiField> fields = fields(what, form.getId());
        fields.forEach(form::field);
        return !fields.isEmpty();
    }

    /**
     * The fields for a form of id {@code formId}; empty for a caller who may not manage the namespace, and in the
     * open default namespace, where everyone manages and a grant would restrict nobody. The picker shows who may
     * use the definition by its exact name; grants on a pattern of names, and stored grants of another action,
     * are a note beside it, which says what choosing everyone takes away.
     */
    public List<UiField> fields(AccessResource what, String formId) {
        if (openToEveryone()) {
            return List.of();
        }
        List<Group> groups;
        List<AccessGrant> grants;
        try {
            groups = access.getGroups();
            grants = what == null ? List.of() : access.getGrants(what);
        } catch (AccessDeniedException e) {
            return List.of();
        }
        String name = what == null ? null : AccessGrant.nameOf(what);
        Set<String> picked = new TreeSet<>();
        boolean restricted = false;
        List<String> patterns = new ArrayList<>();
        List<String> others = new ArrayList<>();
        for (AccessGrant grant : grants) {
            String who = String.join(", ", new TreeSet<>(grant.grantees()));
            if (!grant.name().equals(name)) {
                patterns.add(grant.name() + " → " + who);
            } else if (grant.action() == AccessAction.USE) {
                restricted = true;
                picked.addAll(grant.grantees());
            } else {
                others.add(grant.action() + " → " + who);
            }
        }
        String mode = restricted ? SELECTED : EVERYONE;
        List<UiField> fields = new ArrayList<>();
        fields.add(UiField.select(MODE, "Access", mode, List.of(
                        UiField.Option.of(EVERYONE, "Everyone in the namespace"),
                        UiField.Option.of(SELECTED, "Selected groups and people")))
                .asEditable()
                .hint("Selected: only they — and the namespace's managers — see and use it; it is missing from "
                        + "everybody else's lists.")
                .onChange(AccessRoutes.whoField(formId)));
        fields.add(whoField(mode, List.copyOf(picked), groups));
        if (!others.isEmpty()) {
            fields.add(UiField.text(OTHERS, "Also granted", String.join("; ", others))
                    .hint("Grants of another action on this name, kept from before; choosing everyone takes them "
                            + "away too."));
        }
        if (!patterns.isEmpty()) {
            fields.add(UiField.text(NOTE, "Also restricted by", String.join("; ", patterns))
                    .hint("Grants on a pattern of names; change them through the REST API (/api/access)."));
        }
        return fields;
    }

    /** Whether the request's namespace is the open default one, where everyone manages: nothing to restrict. */
    public boolean openToEveryone() {
        return scope.namespace().equals(namespaceService.defaultNamespace()) && namespaceService.defaultIsOpen();
    }

    /** The picker as the form now asks for it: shown for {@link #SELECTED}, hidden but kept otherwise. */
    public UiField whoField(FormBody body) {
        return whoField(body.str(MODE), body.strList(WHO), access.getGroups());
    }

    /**
     * Saves what the form says about access to {@code what}: nothing when the form had no access fields.
     *
     * @throws AccessDeniedException for a caller who may not manage the namespace
     */
    public void save(AccessResource what, FormBody body) {
        String mode = body.str(MODE);
        if (mode == null) return;
        if (SELECTED.equals(mode)) {
            access.putGrant(what, new GrantEdit(new LinkedHashSet<>(body.strList(WHO)), AccessAction.USE));
        } else {
            access.deleteGrants(what);
        }
    }

    private UiField whoField(String mode, List<String> picked, List<Group> groups) {
        List<String> ticked = picked == null ? List.of() : picked;
        List<UiField.Option> options = new ArrayList<>();
        groups.forEach(group -> options.add(UiField.Option.of(AccessGrant.group(group.name()),
                "Group " + group.name() + " (" + group.members().size() + ")")));
        Set<String> people = new TreeSet<>();
        namespaceService.findNamespace(scope.namespace()).ifPresent(ns -> {
            ns.admins().forEach(email -> people.add(email.value()));
            ns.users().forEach(email -> people.add(email.value()));
        });
        groups.forEach(group -> people.addAll(group.members()));
        people.forEach(email -> options.add(UiField.Option.of(AccessGrant.USER + email, email)));
        Set<String> offered = options.stream().map(UiField.Option::getValue).collect(Collectors.toSet());
        ticked.stream().filter(entry -> !offered.contains(entry))
                .forEach(entry -> options.add(UiField.Option.of(entry, entry + " (gone)")));
        UiField field = UiField.multiselect(WHO, "Who may use it", ticked, options)
                .asCheckboxes()
                .asEditable()
                .hint("Groups are kept on the namespaces screen; none ticked leaves it to the managers alone.");
        return SELECTED.equals(mode) ? field : field.<UiField>hidden();
    }

    private static UiForm formIn(UiNode node) {
        if (node instanceof UiForm form) return form;
        if (node instanceof UiStack stack) {
            for (UiNode child : stack.getChildren()) {
                UiForm found = formIn(child);
                if (found != null) return found;
            }
        }
        return null;
    }
}
