package ai.mindconnect.agent.access.port.in;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;

/**
 * Keeps the access granted on a definition's name with the definition: a module that renames or deletes one
 * of its definitions — the agents, the skills, the MCP gateway, the vector stores — tells it afterwards, so
 * that the grants on the old name go with it. The change needs {@link AccessAction#MANAGE} on the definition,
 * for whoever the current work runs for: the module asks the {@link AccessGuard} before it writes and tells
 * this afterwards the very resource it asked about. Every write of a definition is told it as well, for the
 * audit trail. This decides nothing and refuses nothing: it trusts its caller, so only code that has asked the
 * guard tells it. Found in the registry; where there is none, nothing is kept by name and nothing needs telling.
 */
public interface AccessGrantFollower {

    /**
     * The definition {@code from} is called as {@code to} now, in the namespace of the current work: the
     * grants on its name move to the new one, those on a pattern of names stay as they are. Nothing happens
     * where the name is the same.
     */
    void onRenamed(AccessResource from, AccessResource to);

    /**
     * The definition {@code what} is gone from the namespace of the current work, and the grants on its name
     * with it.
     */
    void onDeleted(AccessResource what);

    /**
     * The definition {@code what} was written, as {@code change} says — created, changed, renamed, deleted — by
     * whoever the current work runs for: for the audit trail. By default nothing happens.
     */
    default void onChanged(AccessResource what, String change) {
    }
}
