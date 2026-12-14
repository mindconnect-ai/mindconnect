package ai.mindconnect.agent.admin.session;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;

/**
 * The session dialogs' sessions as the runtime opens them for the user acting on the thread; work without a
 * user sees no session.
 */
public class CallerSessionAccess {

    private final LocalManagementRuntime runtime;

    public CallerSessionAccess(LocalManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public Optional<ManagedSession> findForInspecting(SessionId sessionId) {
        return openForInspecting(sessionId).map(ManagedSessionHandle::getManagedSession);
    }

    public Optional<ManagedSessionHandle> openForInspecting(SessionId sessionId) {
        return runtime.scopeSupplier().get().userIfAny()
                .flatMap(caller -> runtime.sessionManagement().findSession(sessionId)
                        .filter(session -> runtime.accessGuard().allows(caller, AccessAction.READ,
                                AccessResource.Session.of(session.id(), session.userId())))
                        .flatMap(session -> runtime.openExistingSession(session.id())));
    }
}
