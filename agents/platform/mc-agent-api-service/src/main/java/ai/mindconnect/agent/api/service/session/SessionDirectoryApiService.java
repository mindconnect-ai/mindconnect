package ai.mindconnect.agent.api.service.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.WorkingDirectoryListing;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

/**
 * The directories a chat works in, one runtime call per endpoint: the server's tree the caller may choose from, and
 * a session's working and additional directories. A session the runtime does not show is refused as not found.
 */
public class SessionDirectoryApiService {

    private final ManagementRuntime runtime;

    public SessionDirectoryApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public WorkingDirectoryListing listDirectories(String path) {
        return runtime.workingDirectoryBrowser().list(path);
    }

    /** Creates the folder {@code name} inside {@code parent}, the root without one, and answers what it holds. */
    public WorkingDirectoryListing createDirectory(String parent, String name) {
        return runtime.workingDirectoryBrowser().list(runtime.workingDirectoryBrowser().create(parent, name).toString());
    }

    public SessionSummary changeDirectories(SessionId sessionId, ChangeDirectoriesRequest request) {
        ManagedSession session = runtime.sessionManagement().findSession(sessionId)
                .orElseThrow(RequestRefusedException::noSuchSession);
        SessionDirectories asked = new SessionDirectories(request.workingDirectoryPath(),
                request.additionalDirectoryPaths().orElseGet(() -> session.directories().additionalDirectories()));
        return SessionSummary.of(runtime.sessionManagement().changeDirectories(sessionId, asked),
                runtime.turnService().findUnfinishedTurn(sessionId));
    }
}
