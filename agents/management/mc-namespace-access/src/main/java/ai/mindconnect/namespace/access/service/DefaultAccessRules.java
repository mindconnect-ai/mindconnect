package ai.mindconnect.namespace.access.service;

import java.util.List;

import ai.mindconnect.agent.access.port.out.AccessRule;

/**
 * The installation's own rules, in the order they are asked: the system may do anything, then the
 * sessions, then what the namespace shares, then who creates namespaces. Each grants and abstains, and denies only where today's
 * behaviour is a refusal that holds for admins too (another user's own store).
 */
public final class DefaultAccessRules {

    private DefaultAccessRules() {
    }

    /** @param adminWritesForeignSessions whether a namespace admin may also change another user's session */
    public static List<AccessRule> of(boolean adminWritesForeignSessions) {
        return List.of(new SystemAccessRule(), new SessionAccessRule(adminWritesForeignSessions),
                new DefinitionAccessRule(), new NamespaceCreationAccessRule());
    }
}
