package ai.mindconnect.agent.api.service.auth;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;

import java.util.Optional;

/**
 * {@link SessionAccess} asked for the caller of the current request, as the session dialogs ask it:
 * usage, working memory, traces and todos open for the session's owner and for an admin of its
 * namespace — not for every user of the open default namespace ({@link
 * Oversight}). A request without a caller sees no session.
 */
public class CallerSessionAccess {

    private final SessionAccess sessionAccess;
    private final CurrentCaller currentCaller;

    public CallerSessionAccess(SessionAccess sessionAccess, CurrentCaller currentCaller) {
        this.sessionAccess = sessionAccess;
        this.currentCaller = currentCaller;
    }

    /** The session, if the caller owns it or oversees others in its namespace; else empty, as for a missing one. */
    public Optional<ManagedSession> ownedOrAdministered(SessionId sessionId) {
        return currentCaller.current().flatMap(caller -> sessionAccess.ownedOrAdministered(sessionId, caller));
    }
}
