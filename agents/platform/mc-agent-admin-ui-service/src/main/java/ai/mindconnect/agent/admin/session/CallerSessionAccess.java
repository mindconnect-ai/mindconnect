package ai.mindconnect.agent.admin.session;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;

/**
 * {@link SessionAccess} asked for the caller of the current request, as the session dialogs ask it:
 * usage, working memory, traces and todos open for the session's owner and for an admin of its
 * namespace — not for every user of the open default namespace ({@link
 * CallerAccess}). A request without a caller sees no session.
 */
public class CallerSessionAccess {

    private final SessionAccess sessionAccess;
    private final CurrentCaller currentCaller;

    public CallerSessionAccess(SessionAccess sessionAccess, CurrentCaller currentCaller) {
        this.sessionAccess = sessionAccess;
        this.currentCaller = currentCaller;
    }

    /** As {@link SessionAccess#openForInspecting}, for the caller of the current request; empty without one. */
    public Optional<ManagedSession> findForInspecting(SessionId sessionId) {
        return openForInspecting(sessionId).map(ManagedSessionHandle::getManagedSession);
    }

    /** The handle {@link SessionAccess#openForInspecting} opens for the caller of the current request; empty without one. */
    public Optional<ManagedSessionHandle> openForInspecting(SessionId sessionId) {
        return currentCaller.current().flatMap(caller -> sessionAccess.openForInspecting(sessionId, caller));
    }
}
