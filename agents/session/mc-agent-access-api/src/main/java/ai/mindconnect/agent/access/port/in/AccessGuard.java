package ai.mindconnect.agent.access.port.in;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;

/**
 * The {@link AccessPolicy} asked for the work at hand: for whoever the calling thread's scope runs for, a
 * user or the system. For a module that knows no scope of its own — the stores, the skills, the MCP
 * gateway — and finds the guard in the registry; where there is none, nothing is checked. Such a module tells
 * the guard, too, when it renames or deletes one of its definitions, so that the access kept by the
 * definition's name — the grants on it — goes with it.
 */
public interface AccessGuard {

    /** Whether whoever the current work runs for — a user, or the system — may do {@code action} with {@code what}. */
    boolean allows(AccessAction action, AccessResource what);

    /**
     * Whether {@code user}, in the namespace of the current work, may: for work that runs for a user the
     * scope does not carry, such as a tool call in that user's session. {@code null} is the system.
     */
    boolean allows(UserId user, AccessAction action, AccessResource what);

    /**
     * As {@link #allows(AccessAction, AccessResource)}, for a caller that goes on only if the answer is yes.
     *
     * @throws AccessDeniedException if the answer is no
     */
    void require(AccessAction action, AccessResource what);

    /**
     * The definition {@code from} is called as {@code to} now, in the namespace of the current work: the
     * grants on its name move to the new one, those on a pattern of names stay as they are. Nothing happens
     * where the name is the same, nor by default, for a guard that keeps nothing by name.
     */
    default void renamed(AccessResource from, AccessResource to) {
    }

    /**
     * The definition {@code what} is gone from the namespace of the current work, and the grants on its name
     * with it; by default nothing happens, as for {@link #renamed}.
     */
    default void deleted(AccessResource what) {
    }

    /**
     * The definition {@code what} was written, as {@code change} says — created, changed, renamed, deleted — by
     * whoever the current work runs for: for the audit trail. By default nothing happens, as for {@link #renamed}.
     */
    default void changed(AccessResource what, String change) {
    }
}
