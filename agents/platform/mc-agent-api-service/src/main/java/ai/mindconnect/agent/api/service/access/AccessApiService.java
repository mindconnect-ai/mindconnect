package ai.mindconnect.agent.api.service.access;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;

/**
 * The groups and grants of the REST API, one method per endpoint, over the runtime's {@link AccessManagement} in the
 * request's namespace: a definition named by the path's kind and name, a missing group NOT_FOUND, a request the
 * management refuses as malformed INVALID.
 */
public final class AccessApiService {

    private final ManagementRuntime runtime;

    public AccessApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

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

    public Group putGroup(String name, GroupEdit edit) {
        Set<String> members = edit.members() == null ? Set.of() : edit.members();
        refusedAsInvalid(() -> access().setGroupMembers(name, members.stream().map(Email::of)
                .collect(Collectors.toSet())));
        return getGroup(name);
    }

    public void deleteGroup(String name) {
        getGroup(name);
        access().deleteGroup(name);
    }

    public List<AccessGrant> getGrants(String kind, String name) {
        return access().getGrants(resource(kind, name));
    }

    public List<AccessGrant> putGrant(String kind, String name, GrantEdit edit) {
        AccessResource what = resource(kind, name);
        Set<String> grantees = edit.grantees() == null ? Set.of() : edit.grantees();
        AccessAction action = edit.action() == null ? AccessAction.USE : edit.action();
        refusedAsInvalid(() -> access().setGrants(what, grantees, action));
        return access().getGrants(what);
    }

    public void deleteGrants(String kind, String name) {
        access().clearGrants(resource(kind, name));
    }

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
        return runtime.accessManagement();
    }

    private static Group group(String name, Set<Email> members) {
        return new Group(name, members.stream().map(Email::value).sorted().toList());
    }

    private static void refusedAsInvalid(Runnable change) {
        try {
            change.run();
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
    }
}
