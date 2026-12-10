package ai.mindconnect.agent.plugin.permission;

import ai.mindconnect.agent.session.domain.SessionMetadataList;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * Approvals kept in the session's own metadata: they last as long as the
 * session does, on whatever the session store writes to, and need no store
 * of their own.
 */
public final class SessionApprovalMemory implements ApprovalMemory {

    /** The key in a session's metadata: the names of the tools the user approved for the rest of the session. */
    public static final String APPROVED_TOOLS = "approvedTools";

    private static final SessionMetadataList APPROVED = new SessionMetadataList(APPROVED_TOOLS);

    private final Supplier<SessionStore> sessions;

    public SessionApprovalMemory(Supplier<SessionStore> sessions) {
        this.sessions = sessions;
    }

    @Override
    public boolean approved(SessionId sessionId, String toolName) {
        return sessions.get().findById(sessionId)
                .map(session -> APPROVED.names(session).contains(toolName))
                .orElse(false);
    }

    @Override
    public void remember(SessionId sessionId, String toolName) {
        sessions.get().update(sessionId, session -> APPROVED.withAdded(session, List.of(toolName)));
    }
}
