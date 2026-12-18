package ai.mindconnect.namespace.access.service;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * A group the installation's configuration lists, in every namespace — its admins
 * ({@value AccessPrincipal#INSTALLATION_ADMIN}), who may create namespaces
 * ({@value AccessPrincipal#NAMESPACE_CREATOR}): the users listed by user id or by e-mail address — an
 * address as the namespaces list people, a bare name with the installation's domain.
 */
public final class ListedGroupProvider implements GroupProvider {

    private final String group;
    private final Set<String> entries;
    private final Supplier<Optional<NamespaceService>> namespaceService;

    /**
     * @param group   the group the listed users are in
     * @param entries user ids and e-mail addresses, comma-separated; blank for nobody
     */
    public ListedGroupProvider(String group, String entries, Supplier<Optional<NamespaceService>> namespaceService) {
        this.group = group;
        this.entries = Arrays.stream(entries.split(",")).map(String::strip).filter(entry -> !entry.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        this.namespaceService = namespaceService;
    }

    @Override
    public Set<String> groupsOf(UserId user, Namespace namespace) {
        return isListed(user) ? Set.of(group) : Set.of();
    }

    private boolean isListed(UserId user) {
        if (entries.isEmpty()) {
            return false;
        }
        if (entries.contains(user.value())) {
            return true;
        }
        return namespaceService.get().map(service -> {
            Email email = service.actor(user).email();
            return entries.stream().anyMatch(entry -> isAddressOf(service, entry, email));
        }).orElse(false);
    }

    private static boolean isAddressOf(NamespaceService service, String entry, Email email) {
        try {
            return service.address(entry).equals(email);
        } catch (IllegalArgumentException notAnAddress) {
            return false;
        }
    }
}
