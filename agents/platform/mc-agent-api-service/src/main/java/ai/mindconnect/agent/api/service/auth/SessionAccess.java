package ai.mindconnect.agent.api.service.auth;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;

import java.util.Locale;
import java.util.Optional;

/**
 * The one question every session-addressed endpoint asks before it does
 * anything: may the caller see this session? A session id is not a secret —
 * it travels in URLs, logs and client state — so the id alone must not open a
 * session. A session the caller may not see is reported exactly like one that
 * does not exist; one they see but may not change is refused as forbidden. The answers are the installation's access
 * policy's ({@link CallerAccess#mayDo}); the refusals are {@link RequestRefusedException}s.
 *
 * <p>Where the caller may, the session is handed out as a {@link ManagedSessionHandle} opened for exactly that
 * caller ({@link CallerAccess#scopeOf}): what is done through it asks the access policy again, for them.
 */
public class SessionAccess {

    private final ManagementRuntime runtime;
    private final CallerAccess callerAccess;

    public SessionAccess(ManagementRuntime runtime, CallerAccess callerAccess) {
        this.runtime = runtime;
        this.callerAccess = callerAccess;
    }

    /**
     * Empty where the session does not exist or the caller may not write it: by the default rules it is their own,
     * another user's only for an admin where the installation lets admins write into other users' sessions.
     */
    public Optional<ManagedSessionHandle> openForWriting(SessionId sessionId, UserId caller) {
        return findAllowed(sessionId, caller, AccessAction.WRITE).flatMap(session -> openFor(caller, session));
    }

    /**
     * For what an operator inspects — usage, memory, traces: empty unless the caller owns the session or may see
     * other users' data ({@link CallerAccess}). Only sessions of the namespace the request works in are found.
     */
    public Optional<ManagedSessionHandle> openForInspecting(SessionId sessionId, UserId caller) {
        return findAllowed(sessionId, caller, AccessAction.READ).flatMap(session -> openFor(caller, session));
    }

    /**
     * Refused as not found where the session does not exist or the caller may not read it, as forbidden where they
     * may read it but not do {@code action} — an overseer who may not write into another user's session.
     *
     * @throws RequestRefusedException {@link RequestRefusedException.Reason#NOT_FOUND} or
     *                                 {@link RequestRefusedException.Reason#FORBIDDEN}
     */
    public ManagedSessionHandle openOrRefuse(SessionId sessionId, UserId caller, AccessAction action) {
        ManagedSession session = findAllowed(sessionId, caller, AccessAction.READ).orElseThrow(SessionAccess::notFound);
        if (action != AccessAction.READ && !callerAccess.mayDo(caller, action, resource(session))) {
            throw new RequestRefusedException(RequestRefusedException.Reason.FORBIDDEN,
                    "You may not " + action.name().toLowerCase(Locale.ROOT) + " this session");
        }
        return openFor(caller, session).orElseThrow(SessionAccess::notFound);
    }

    /** The session, if it exists and {@code caller} may do {@code action} with it. */
    private Optional<ManagedSession> findAllowed(SessionId sessionId, UserId caller, AccessAction action) {
        return sessionManagement().findSession(sessionId)
                .filter(session -> callerAccess.mayDo(caller, action, resource(session)));
    }

    /** The session opened in the scope the access policy was asked about {@code caller} in ({@link CallerAccess#managementOf}). */
    private Optional<ManagedSessionHandle> openFor(UserId caller, ManagedSession session) {
        return callerAccess.managementOf(caller).openExistingSession(session.id());
    }

    private SessionManagement sessionManagement() {
        return runtime.current().sessionManagement();
    }

    private static AccessResource.Session resource(ManagedSession session) {
        return AccessResource.Session.of(session.id(), session.userId());
    }

    private static RequestRefusedException notFound() {
        return new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such session");
    }
}
