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
 * A namespace's admins, from its roles, as {@value Principal#NAMESPACE_MANAGER} and
 * {@value Principal#NAMESPACE_OVERSEER}. The open default namespace makes every user a manager of the shared
 * configuration; whether that also lets them oversee each other's data is the installation's choice
 * ({@code openDefaultOverseers}): not where several people sign in, while a single user without sign-in
 * loses nothing either way. Without a namespace service there are no roles to have: everybody is a
 * manager, nobody an overseer.
 */
public final class NamespaceGroupProvider implements GroupProvider {

    private final Supplier<Optional<NamespaceService>> namespaceService;
    private final boolean openDefaultOverseers;

    public NamespaceGroupProvider(Supplier<Optional<NamespaceService>> namespaceService, boolean openDefaultOverseers) {
        this.namespaceService = namespaceService;
        this.openDefaultOverseers = openDefaultOverseers;
    }

    @Override
    public Set<String> groupsOf(UserId user, Namespace namespace) {
        Optional<NamespaceService> found = namespaceService.get();
        if (found.isEmpty()) {
            // No namespaces, no roles to have in them: nobody to keep from shaping the configuration.
            return Set.of(Principal.NAMESPACE_MANAGER);
        }
        if (!found.get().isAdmin(user, namespace)) {
            return Set.of();
        }
        NamespaceService service = found.get();
        boolean openDefault = namespace.equals(service.defaultNamespace()) && service.defaultIsOpen();
        return openDefault && !openDefaultOverseers ? Set.of(Principal.NAMESPACE_MANAGER)
                : Set.of(Principal.NAMESPACE_MANAGER, Principal.NAMESPACE_OVERSEER);
    }
}
