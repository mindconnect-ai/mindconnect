package ai.mindconnect.agent.access.port.in;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;

/**
 * The {@link AccessPolicy} asked for the work at hand: for whoever the calling thread's scope runs for, a
 * user or the system. For a module that knows no scope of its own — the stores, the skills, the MCP
 * gateway — and finds the guard in the registry; where there is none, nothing is checked. It only asks; a
 * definition renamed or deleted is told to the {@link AccessGrantFollower}.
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
}
