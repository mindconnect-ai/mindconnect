package ai.mindconnect.agent.api.service.access;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;

/**
 * The groups of a namespace and the grants on its definitions, as the REST API and the admin screens keep them,
 * through the runtime's {@link AccessManagement}: for the namespace's managers alone, refused otherwise with
 * {@code AccessDeniedException}. Works in the caller's namespace, or in the one {@link #in} names. A group that
 * does not exist is {@link DomainException} NOT_FOUND, a request the management refuses INVALID.
 */
public final class AccessEditingService {

    private final LocalManagementRuntime runtime;
    /** The scope worked in where {@link #in} fixed one; the calling thread's at each call otherwise. */
    private final Optional<Scope> fixedScope;

    public AccessEditingService(LocalManagementRuntime runtime) {
        this(runtime, Optional.empty());
    }

    private AccessEditingService(LocalManagementRuntime runtime, Optional<Scope> fixedScope) {
        this.runtime = runtime;
        this.fixedScope = fixedScope;
    }

    /**
     * The same in {@code namespace}, as a path names it, for {@code caller}: a screen that lists other namespaces
     * than the one the request works in changes them through this.
     */
    public AccessEditingService in(Namespace namespace, UserId caller) {
        return new AccessEditingService(runtime,
                Optional.of(runtime.scopeSupplier().get().withNamespace(namespace).withUser(caller)));
    }

    /** Every group of the namespace, by name. */
    public List<Group> getGroups() {
        return access().getGroups().entrySet().stream().map(group -> group(group.getKey(), group.getValue()))
                .sorted(Comparator.comparing(Group::name)).toList();
    }

    public Group getGroup(String name) {
        Set<Email> members = access().getGroups().get(name);
        if (members == null) {
            throw DomainException.notFound("Group", name);
        }
        return group(name, members);
    }

    /** Makes the group, or replaces the members it had. */
    public Group putGroup(String name, GroupEdit edit) {
        Set<String> members = edit.members() == null ? Set.of() : edit.members();
        refusedAsInvalid(() -> access().setGroupMembers(name, members.stream().map(Email::of)
                .collect(Collectors.toSet())));
        return getGroup(name);
    }

    /** Deletes the group; the grants that named it name it no longer. */
    public void deleteGroup(String name) {
        getGroup(name);
        access().deleteGroup(name);
    }

    /** The grants that cover {@code what}: on its name, or on a pattern of names that matches it. */
    public List<AccessGrant> getGrants(AccessResource what) {
        return access().getGrants(what);
    }

    /** Restricts {@code what} to the grantees and the managers; returns the grants that cover it now. */
    public List<AccessGrant> putGrant(AccessResource what, GrantEdit edit) {
        Set<String> grantees = edit.grantees() == null ? Set.of() : edit.grantees();
        AccessAction action = edit.action() == null ? AccessAction.USE : edit.action();
        refusedAsInvalid(() -> access().setGrants(what, grantees, action));
        return getGrants(what);
    }

    /** Opens {@code what} to every member again; nothing happens where it had no grants. */
    public void deleteGrants(AccessResource what) {
        access().clearGrants(what);
    }

    /**
     * The definition {@code kind} and {@code name} name, as a path gives them: agents, tools, mcp-servers,
     * vector-stores, skills, llm-configs or workflows (by id).
     *
     * @throws DomainException INVALID for another kind
     */
    public static AccessResource resource(String kind, String name) {
        return switch (kind) {
            case "agents" -> AccessResource.Agent.of(name);
            case "tools" -> AccessResource.Tool.of(name);
            case "mcp-servers" -> AccessResource.McpServer.of(name);
            case "vector-stores" -> AccessResource.VectorStore.of(name);
            case "skills" -> AccessResource.Skill.of(name);
            case "llm-configs" -> AccessResource.LlmConfig.of(name);
            case "workflows" -> AccessResource.Workflow.of(name);
            default -> throw DomainException.invalid("No kind of definition '" + kind
                    + "': agents, tools, mcp-servers, vector-stores, skills, llm-configs or workflows");
        };
    }

    private AccessManagement access() {
        return fixedScope.map(runtime::in).orElse(runtime).accessManagement();
    }

    private static Group group(String name, Set<Email> members) {
        return new Group(name, members.stream().map(Email::value).sorted().toList());
    }

    /** A request the management refuses as malformed — an entry that names nobody, an action no grant gives. */
    private static void refusedAsInvalid(Runnable change) {
        try {
            change.run();
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
    }
}
