package ai.mindconnect.agent.api.service.access;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.NotFoundException;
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
            throw NotFoundException.of("Group", name);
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

    /** The namespace's members, its admins first. */
    public List<Member> getMembers() {
        return access().getMembers().entrySet().stream().map(member -> new Member(member.getKey().value(), member.getValue()))
                .toList();
    }

    /** Invites {@code email} in {@code role}, or changes the role of a member it is. */
    public Member putMember(String email, Member edit) {
        if (edit.role() == null) throw DomainException.invalid("A member needs a role");
        Email address = refusedAsInvalid(() -> Email.of(email));
        refusedAsInvalid(() -> access().setMember(address, edit.role()));
        return new Member(address.value(), access().getMembers().get(address));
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
        try {
            return AccessResource.ofKind(kind, name);
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
    }

    private AccessManagement access() {
        return runtime.accessManagement();
    }

    private static Group group(String name, Set<Email> members) {
        return new Group(name, members.stream().map(Email::value).sorted().toList());
    }

    private static void refusedAsInvalid(Runnable change) {
        refusedAsInvalid(() -> {
            change.run();
            return null;
        });
    }

    private static <T> T refusedAsInvalid(Supplier<T> asked) {
        try {
            return asked.get();
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
    }
}
