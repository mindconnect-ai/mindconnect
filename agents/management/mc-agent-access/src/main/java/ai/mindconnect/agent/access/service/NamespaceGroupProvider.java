package ai.mindconnect.agent.access.service;

import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.Principal;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * The namespace's admins as the group {@value Principal#NAMESPACE_ADMIN}, from its roles. The open default
 * namespace makes every signed-in user an admin of the shared configuration; whether that also lets them
 * see each other's data is the installation's choice ({@code openDefaultAdmins}): not where several people
 * sign in, while a single user without sign-in loses nothing either way. Without a namespace service there
 * are no admins.
 */
public final class NamespaceGroupProvider implements GroupProvider {

    private final Supplier<Optional<NamespaceService>> namespaceService;
    private final boolean openDefaultAdmins;

    public NamespaceGroupProvider(Supplier<Optional<NamespaceService>> namespaceService, boolean openDefaultAdmins) {
        this.namespaceService = namespaceService;
        this.openDefaultAdmins = openDefaultAdmins;
    }

    @Override
    public Set<String> groupsOf(UserId user, Namespace namespace) {
        Optional<NamespaceService> found = namespaceService.get();
        if (found.isEmpty() || !found.get().isAdmin(user, namespace)) {
            return Set.of();
        }
        NamespaceService service = found.get();
        boolean openDefault = namespace.equals(service.defaultNamespace()) && service.defaultIsOpen();
        return openDefault && !openDefaultAdmins ? Set.of() : Set.of(Principal.NAMESPACE_ADMIN);
    }
}
