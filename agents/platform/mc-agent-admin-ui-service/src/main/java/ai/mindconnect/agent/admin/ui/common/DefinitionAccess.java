package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.agent.admin.ui.route.AccessRoutes;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.access.AccessApiService;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPage;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Shared by the admin definition forms (agents, tools, MCP servers, vector stores, skills, LLM
 * configs): the "Access" field and its saving.
 */
public class DefinitionAccess {

    public static final String MODE = "access";
    public static final String WHO = "accessWho";
    static final String NOTE = "accessNote";
    static final String OTHERS = "accessOthers";
    static final String EVERYONE = "EVERYONE";
    public static final String SELECTED = "SELECTED";

    private final AccessManagement access;
    private final NamespaceService namespaceService;
    private final ScopeSupplier scope;

    public DefinitionAccess(AccessManagement access, NamespaceService namespaceService, ScopeSupplier scope) {
        this.access = access;
        this.namespaceService = namespaceService;
        this.scope = scope;
    }

    public boolean addTo(UiPage page, String kind, String name) {
        return addTo(page, name == null ? null : AccessApiService.resource(kind, name));
    }

    public void save(String kind, String name, FormBody body) {
        save(AccessApiService.resource(kind, name), body);
    }

    public boolean addTo(UiPage page, AccessResource what) {
        UiForm form = FormDiff.formIn(page);
        if (form == null) return false;
        List<UiField> fields = fields(what, form.getId());
        fields.forEach(form::field);
        return !fields.isEmpty();
    }

    public List<UiField> fields(AccessResource what, String formId) {
        if (openToEveryone()) {
            return List.of();
        }
        Map<String, Set<Email>> groups;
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

    public boolean openToEveryone() {
        return scope.namespace().equals(namespaceService.defaultNamespace()) && namespaceService.defaultIsOpen();
    }

    public UiField whoField(FormBody body) {
        return whoField(body.str(MODE), body.strList(WHO), access.getGroups());
    }

    public void save(AccessResource what, FormBody body) {
        String mode = body.str(MODE);
        if (mode == null) return;
        if (SELECTED.equals(mode)) {
            access.setGrants(what, new LinkedHashSet<>(body.strList(WHO)), AccessAction.USE);
        } else {
            access.clearGrants(what);
        }
    }

    private UiField whoField(String mode, List<String> picked, Map<String, Set<Email>> groups) {
        List<String> ticked = picked == null ? List.of() : picked;
        List<UiField.Option> options = new ArrayList<>();
        new TreeSet<>(groups.keySet()).forEach(group -> options.add(UiField.Option.of(AccessGrant.group(group),
                "Group " + group + " (" + groups.get(group).size() + ")")));
        Set<String> people = new TreeSet<>();
        namespaceService.findNamespace(scope.namespace()).ifPresent(ns -> {
            ns.admins().forEach(email -> people.add(email.value()));
            ns.users().forEach(email -> people.add(email.value()));
        });
        groups.values().forEach(members -> members.forEach(member -> people.add(member.value())));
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
}
