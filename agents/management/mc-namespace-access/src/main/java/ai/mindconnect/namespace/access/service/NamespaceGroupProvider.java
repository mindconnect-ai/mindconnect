package ai.mindconnect.namespace.access.service;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * A namespace's admins, from its roles, as {@value AccessPrincipal#NAMESPACE_MANAGER} and
 * {@value AccessPrincipal#NAMESPACE_OVERSEER}. The open default namespace makes every user a manager of the shared
 * configuration; whether that also lets them oversee each other's data is the installation's choice
 * ({@code openDefaultOverseers}): not where several people sign in, while a single user without sign-in
 * loses nothing either way. Without a namespace service there are no roles to have: everybody is a
 * manager, nobody an overseer. Each group of the namespace the user is a member of, matched by e-mail as the
 * roles are, is {@code group:<name>}, as a token's groups are.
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
            return Set.of(AccessPrincipal.NAMESPACE_MANAGER);
        }
        NamespaceService service = found.get();
        Set<String> groups = new HashSet<>();
        service.findNamespace(namespace).ifPresent(definition -> definition.groupsOf(service.actor(user))
                .forEach(group -> groups.add(AccessGrant.group(group))));
        if (service.isAdmin(user, namespace)) {
            boolean openDefault = namespace.equals(service.defaultNamespace()) && service.defaultIsOpen();
            groups.add(AccessPrincipal.NAMESPACE_MANAGER);
            if (!openDefault || openDefaultOverseers) {
                groups.add(AccessPrincipal.NAMESPACE_OVERSEER);
            }
        }
        return groups;
    }
}
