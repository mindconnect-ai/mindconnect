package ai.mindconnect.namespace.access.check;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.management.port.in.SessionWorkspaceManagement;
import ai.mindconnect.agent.session.domain.WorkingMemory;

/**
 * A session's working memory and own directory as whoever the current work runs for may reach them: reading
 * them needs {@link AccessAction#READ} on the session, compressing the memory {@link AccessAction#WRITE}, as on
 * the session management. The access plugin decorates the registry's one with it ({@link AccessCheck}).
 */
final class AccessCheckedSessionWorkspaceManagement implements SessionWorkspaceManagement {

    private final SessionWorkspaceManagement workspace;
    private final SessionGuard sessionGuard;

    AccessCheckedSessionWorkspaceManagement(SessionWorkspaceManagement workspace, SessionGuard sessionGuard) {
        this.workspace = workspace;
        this.sessionGuard = sessionGuard;
    }

    @Override
    public WorkingMemory getWorkingMemory(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return workspace.getWorkingMemory(sessionId);
    }

    @Override
    public int compress(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.WRITE);
        return workspace.compress(sessionId);
    }

    @Override
    public Optional<String> findOwnDirectory(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return workspace.findOwnDirectory(sessionId);
    }
}
