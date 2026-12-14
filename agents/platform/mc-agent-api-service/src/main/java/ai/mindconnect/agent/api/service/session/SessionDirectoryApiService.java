package ai.mindconnect.agent.api.service.session;


import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.WorkingDirectoryListing;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;

/**
 * The directories a chat works in, one method per endpoint of the REST API: the server's tree the caller may choose
 * from, and changing a session's working and additional directories, which opens the session for the caller first
 * ({@link SessionAccess#openOrRefuse}).
 */
public class SessionDirectoryApiService {

    private final SessionAccess sessionAccess;
    private final CallerAccess callerAccess;

    public SessionDirectoryApiService(SessionAccess sessionAccess, CallerAccess callerAccess) {
        this.sessionAccess = sessionAccess;
        this.callerAccess = callerAccess;
    }

    /**
     * The directory at {@code path}, the root where it is blank, in the namespace the request works in, as the
     * caller works ({@link CallerAccess#managementOf}).
     *
     * @throws IllegalArgumentException for a path outside the root or no directory, or where choosing is switched off
     */
    public WorkingDirectoryListing listDirectories(String path, UserId caller) {
        return callerAccess.managementOf(caller).workingDirectoryBrowser().list(path);
    }

    /** @throws IllegalArgumentException where choosing is switched off, or for a directory the user may not have */
    public SessionSummary changeDirectories(SessionId sessionId, ChangeDirectoriesRequest request, UserId caller) {
        ManagedSessionHandle session = sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE);
        SessionDirectories asked = new SessionDirectories(request.workingDirectoryPath(),
                request.additionalDirectoryPaths()
                        .orElseGet(() -> session.getSession().directories().additionalDirectories()));
        ManagedSession changed = session.changeDirectories(asked);
        return SessionSummary.of(changed, session.findUnfinishedTurn().map(TurnHandle::getTurn));
    }
}
