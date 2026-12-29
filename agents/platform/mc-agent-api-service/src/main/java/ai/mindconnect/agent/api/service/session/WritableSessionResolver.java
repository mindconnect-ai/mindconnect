package ai.mindconnect.agent.api.service.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

/**
 * The session a request changes something of that the runtime's own services hand to whoever calls: its
 * todo list, the files of its workspace, a sub-agent tried in it. Who may not write to the session is
 * answered as if it did not exist, so nobody learns of a session by asking.
 */
public final class WritableSessionResolver {

    private final ManagementRuntime runtime;

    public WritableSessionResolver(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public ManagedSession resolve(SessionId sessionId) {
        return runtime.sessionManagement().findSession(sessionId)
                .filter(session -> runtime.accessGuard().allows(runtime.scope().user(), AccessAction.WRITE,
                        AccessResource.Session.of(session.id(), session.userId())))
                .orElseThrow(RequestRefusedException::noSuchSession);
    }
}
