package ai.mindconnect.agent.api.service.auth;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The one question every session-addressed endpoint asks before it does
 * anything: may the caller see this session? A session id is not a secret —
 * it travels in URLs, logs and client state — so the id alone must not open a
 * session. A session the caller may not see is reported exactly like one that
 * does not exist; one they see but may not change is refused as forbidden. The answers are the installation's access
 * policy's ({@link Oversight#allows}); the refusals are {@link RequestRefusedException}s.
 *
 * <p>Where the caller may, the session is handed out as a {@link ManagedSessionHandle} opened for exactly that
 * caller ({@link Oversight#scopeOf}): what is done through it asks the access policy again, for them.
 */
public class SessionAccess {

    private final ManagementRuntime runtime;
    private final Oversight oversight;

    public SessionAccess(ManagementRuntime runtime, Oversight oversight) {
        this.runtime = runtime;
        this.oversight = oversight;
    }

    /**
     * The sessions on {@code agent} that {@code caller} lists, newest first: their own, or — asking
     * for {@code all} as one who oversees others in the namespace ({@link Oversight}) — every
     * user's. Who does not oversee others gets their own, {@code all} or not.
     */
    public List<ManagedSession> getSessions(UserId caller, AgentId agent, boolean all) {
        SessionManagement management = sessionManagement();
        if (!all || !oversight.overseesOthers(caller)) return management.getSessions(caller, agent);
        return management.getSessions().stream()
                .filter(session -> session.agentId().filter(agent::equals).isPresent())
                .toList();
    }

    /**
     * The session, if it exists and {@code caller} may work in it ({@link AccessAction#WRITE}): by the
     * default rules their own, and another user's only for an admin where the installation lets admins
     * write into other users' sessions.
     */
    public Optional<ManagedSession> ownedSession(SessionId sessionId, UserId caller) {
        return sessionManagement().findSession(sessionId)
                .filter(session -> oversight.allows(caller, AccessAction.WRITE, resource(session)));
    }

    /** The session {@code caller} may work in ({@link #ownedSession}), opened for them. */
    public Optional<ManagedSessionHandle> owned(SessionId sessionId, UserId caller) {
        return ownedSession(sessionId, caller).flatMap(session -> openFor(caller, session));
    }

    /**
     * The session, if it exists and {@code caller} owns it or oversees others
     * in its namespace ({@link Oversight}) — for what an operator inspects
     * (usage, memory, traces) and what the REST API does to a session. A
     * session is found only in the namespace the request works in, so that
     * namespace is the session's.
     */
    public Optional<ManagedSession> ownedOrAdministered(SessionId sessionId, UserId caller) {
        return sessionManagement().findSession(sessionId)
                .filter(session -> oversight.allows(caller, AccessAction.READ, resource(session)));
    }

    /**
     * The session, once {@code caller} may do {@code action} with it: not found when it does not exist or
     * the caller may not read it, as if it did not exist; forbidden when they may read it but not do
     * {@code action} — an overseer who may not write into another user's session.
     *
     * @throws RequestRefusedException {@link RequestRefusedException.Reason#NOT_FOUND} or
     *                                 {@link RequestRefusedException.Reason#FORBIDDEN}
     */
    public ManagedSession requireSession(SessionId sessionId, UserId caller, AccessAction action) {
        ManagedSession session = ownedOrAdministered(sessionId, caller).orElseThrow(SessionAccess::notFound);
        if (action != AccessAction.READ && !oversight.allows(caller, action, resource(session))) {
            throw new RequestRefusedException(RequestRefusedException.Reason.FORBIDDEN,
                    "You may not " + action.name().toLowerCase(Locale.ROOT) + " this session");
        }
        return session;
    }

    /**
     * The session opened for {@code caller}, once they may do {@code action} with it ({@link #requireSession}),
     * refused as there.
     *
     * @throws RequestRefusedException {@link RequestRefusedException.Reason#NOT_FOUND} or
     *                                 {@link RequestRefusedException.Reason#FORBIDDEN}
     */
    public ManagedSessionHandle require(SessionId sessionId, UserId caller, AccessAction action) {
        return openFor(caller, requireSession(sessionId, caller, action)).orElseThrow(SessionAccess::notFound);
    }

    /** The session opened in the scope the access policy was asked about {@code caller} in ({@link Oversight#scopeOf}). */
    private Optional<ManagedSessionHandle> openFor(UserId caller, ManagedSession session) {
        return runtime.in(oversight.scopeOf(caller)).openExistingSession(session.id());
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
