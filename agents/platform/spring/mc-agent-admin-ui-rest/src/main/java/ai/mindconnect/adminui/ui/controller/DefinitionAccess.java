package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTrigger;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The "Access" field of the forms of agents, tools, MCP servers, vector stores, skills and LLM configs:
 * everyone in the namespace (no grant on the definition's name), or the groups and people picked. It works in the request's
 * namespace through {@link AccessManagement}, which asks the caller to manage it — a caller who may not gets
 * no field — and tells each change to the audit.
 */
@Component
class DefinitionAccess {

    static final String MODE = "access";
    static final String WHO = "accessWho";
    static final String NOTE = "accessNote";
    static final String EVERYONE = "EVERYONE";
    static final String SELECTED = "SELECTED";
    /** Where the "Access" select asks for the picker again when it changes. */
    static final String WHO_FIELD_URL = "/admin/api/access/field";

    private final ScopedManagement management;
    private final NamespaceService namespaceService;
    private final ScopeSupplier scope;

    DefinitionAccess(ScopedManagement management, NamespaceService namespaceService, ScopeSupplier scope) {
        this.management = management;
        this.namespaceService = namespaceService;
        this.scope = scope;
    }

    /**
     * The kind of definition a path names — agents, tools, mcp-servers, vector-stores, skills, llm-configs,
     * workflows (by id) — and its name.
     */
    static AccessResource resource(String kind, String name) {
        return switch (kind) {
            case "agents" -> AccessResource.Agent.of(name);
            case "tools" -> AccessResource.Tool.of(name);
            case "mcp-servers" -> AccessResource.McpServer.of(name);
            case "vector-stores" -> AccessResource.VectorStore.of(name);
            case "skills" -> AccessResource.Skill.of(name);
            case "llm-configs" -> AccessResource.LlmConfig.of(name);
            case "workflows" -> AccessResource.Workflow.of(name);
            default -> throw new IllegalArgumentException("No kind of definition '" + kind + "'");
        };
    }

    /** {@link #addTo(UiPage, AccessResource)} for the definition of {@code kind} named {@code name}, null if new. */
    boolean addTo(UiPage page, String kind, String name) {
        return addTo(page, name == null ? null : resource(kind, name));
    }

    /** {@link #save(AccessResource, FormBody)} for the definition of {@code kind} named {@code name}. */
    void save(String kind, String name, FormBody body) {
        save(resource(kind, name), body);
    }

    /**
     * Adds the access fields of {@code what} to the first form on {@code page}; {@code what} null for a
     * definition not saved yet, which starts open to everyone. Nothing is added for a caller who may not
     * manage the namespace.
     *
     * @return whether the fields were added
     */
    boolean addTo(UiPage page, AccessResource what) {
        UiForm form = formIn(page.getNode());
        if (form == null) return false;
        List<UiField> fields = fields(what, form.getId());
        fields.forEach(form::field);
        return !fields.isEmpty();
    }

    /** The fields for a form of id {@code formId}; empty for a caller who may not manage the namespace. */
    List<UiField> fields(AccessResource what, String formId) {
        Map<String, Set<Email>> groups;
        List<AccessGrant> grants;
        try {
            groups = access().getGroups();
            grants = what == null ? List.of() : access().getGrants(what);
        } catch (AccessDeniedException e) {
            return List.of();
        }
        String name = what == null ? null : AccessGrant.nameOf(what);
        Set<String> picked = new TreeSet<>();
        List<String> patterns = new ArrayList<>();
        for (AccessGrant grant : grants) {
            if (grant.name().equals(name)) {
                picked.addAll(grant.grantees());
            } else {
                patterns.add(grant.name() + " → " + String.join(", ", new TreeSet<>(grant.grantees())));
            }
        }
        boolean restricted = grants.stream().anyMatch(grant -> grant.name().equals(name));
        String mode = restricted ? SELECTED : EVERYONE;
        List<UiField> fields = new ArrayList<>();
        fields.add(UiField.select(MODE, "Access", mode, List.of(
                        UiField.Option.of(EVERYONE, "Everyone in the namespace"),
                        UiField.Option.of(SELECTED, "Selected groups and people")))
                .asEditable()
                .hint("Selected: only they — and the namespace's managers — see and use it; it is missing from "
                        + "everybody else's lists.")
                .onChange(UiTrigger.api("POST", WHO_FIELD_URL, formId)));
        fields.add(whoField(mode, List.copyOf(picked), groups));
        if (!patterns.isEmpty()) {
            fields.add(UiField.text(NOTE, "Also restricted by", String.join("; ", patterns))
                    .hint("Grants on a pattern of names; change them through the REST API (/api/access)."));
        }
        return fields;
    }

    /** The picker as the form now asks for it: shown for {@link #SELECTED}, hidden but kept otherwise. */
    UiField whoField(FormBody body) {
        return whoField(body.str(MODE), body.strList(WHO), access().getGroups());
    }

    /**
     * Saves what the form says about access to {@code what}: nothing when the form had no access fields.
     *
     * @throws AccessDeniedException for a caller who may not manage the namespace
     */
    void save(AccessResource what, FormBody body) {
        String mode = body.str(MODE);
        if (mode == null) return;
        if (SELECTED.equals(mode)) {
            access().setGrants(what, new LinkedHashSet<>(body.strList(WHO)), AccessAction.USE);
        } else {
            access().clearGrants(what);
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
        groups.values().forEach(members -> members.forEach(email -> people.add(email.value())));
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

    private AccessManagement access() {
        return management.accessManagement();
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
