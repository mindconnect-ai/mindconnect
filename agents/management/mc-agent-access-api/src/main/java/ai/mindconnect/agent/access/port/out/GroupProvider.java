package ai.mindconnect.agent.access.port.out;

import java.util.Set;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;

/**
 * The groups a user is in within a namespace, from one source: the namespace's roles, the installation's
 * configuration, the claims of the user's token. Several are contributed; a principal is in each group
 * any of them names.
 */
@FunctionalInterface
public interface GroupProvider {

    /** The groups of {@code user} in {@code namespace}; empty where this source knows none. */
    Set<String> groupsOf(UserId user, Namespace namespace);
}
