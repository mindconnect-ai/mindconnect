package ai.mindconnect.namespace.access.service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.agent.scope.Scope;

/**
 * A scope's user with the groups of every provider and those of the user's token the scope carries
 * ({@link TokenGroupAttribute}), together; the system and nobody are in none.
 */
public final class GroupPrincipalResolver implements PrincipalResolver {

    private final List<GroupProvider> providers;

    public GroupPrincipalResolver(List<GroupProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    @Override
    public AccessPrincipal principalOf(Scope scope) {
        if (scope.userIfAny().isEmpty()) {
            return AccessPrincipal.of(scope);
        }
        Set<String> groups = new HashSet<>(TokenGroupAttribute.groupsOf(scope));
        providers.forEach(provider -> groups.addAll(provider.groupsOf(scope.user(), scope.namespace())));
        return AccessPrincipal.of(scope, groups);
    }
}
