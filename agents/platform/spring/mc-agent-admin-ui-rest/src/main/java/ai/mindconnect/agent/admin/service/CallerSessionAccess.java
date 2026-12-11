package ai.mindconnect.agent.admin.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.auth.Oversight;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.api.service.auth.CurrentUsers;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * {@link SessionAccess} asked for the caller of the current request, as the session dialogs ask it:
 * usage, working memory, traces and todos open for the session's owner and for an admin of its
 * namespace — not for every user of the open default namespace ({@link
 * Oversight}). A request without a caller sees no session.
 */
@Component
public class CallerSessionAccess {

    private final SessionAccess sessionAccess;
    private final CurrentUsers currentUsers;

    public CallerSessionAccess(SessionAccess sessionAccess, CurrentUsers currentUsers) {
        this.sessionAccess = sessionAccess;
        this.currentUsers = currentUsers;
    }

    /** The session, if the caller owns it or oversees others in its namespace; else empty, as for a missing one. */
    public Optional<ManagedSession> ownedOrAdministered(SessionId sessionId) {
        return currentUsers.current().flatMap(caller -> sessionAccess.ownedOrAdministered(sessionId, caller));
    }
}
