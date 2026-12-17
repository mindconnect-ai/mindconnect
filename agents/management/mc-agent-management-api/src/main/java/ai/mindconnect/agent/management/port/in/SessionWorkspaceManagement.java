package ai.mindconnect.agent.management.port.in;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.WorkingMemory;

/**
 * What a session works with besides its messages, without a handle: the working memory its agent is sent and the
 * directory of its own. Every call names its session, as {@link SessionManagement}'s do, and does what the
 * {@link ManagedSessionHandle} method of the same name does.
 */
public interface SessionWorkspaceManagement {

    /**
     * What the session's agent would be sent if a turn asked the model now, as
     * {@link ManagedSessionHandle#getWorkingMemory()} says.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such session; IllegalArgumentException if it has no agent
     * @throws IllegalStateException    where the runtime keeps no working memory
     */
    WorkingMemory getWorkingMemory(SessionId sessionId);

    /**
     * Summarises everything before the session's last turn that no summary covers yet, as
     * {@link ManagedSessionHandle#compress()} says.
     *
     * @return how many messages the summary now covers in addition
     * @throws IllegalStateException where the runtime keeps no working memory
     */
    int compress(SessionId sessionId);

    /**
     * The directory the session was given and always keeps, as {@link ManagedSessionHandle#findOwnDirectory()}
     * says; empty where sessions get none of their own.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such session
     */
    Optional<String> findOwnDirectory(SessionId sessionId);
}
