package ai.mindconnect.agent.management.port.in;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;
import ai.mindconnect.common.Facade;

/**
 * Sessions with their turns, and the agents, sessions, users and namespaces an installation keeps, as
 * one piece a program holds.
 *
 * <p>Sessions are opened and worked in as on any {@link SessionRuntime}; they are listed, renamed
 * and deleted through {@link #sessionManagement()}, which sees the same sessions. A session opened
 * here comes as a {@link ManagedSessionHandle}, which keeps the scope it was opened in: whoever holds
 * it works in the session without {@code runIn}. {@link #in(Scope)} hands out a view of the runtime
 * that works in one scope the same way.
 *
 * <p>One runtime serves many namespaces. Sessions, agents and skills are kept per namespace, and the
 * namespace is the one of the {@link Scope} the calling thread works in: {@link #runIn} binds one for
 * the length of a body, and the turns submitted there run in it on whatever thread they run. A call
 * outside {@code runIn} works in {@link Scope#local()}, the namespace {@code local} on nobody's
 * behalf. Users, their own tools and the namespaces themselves are kept for the whole installation.
 */
@Facade
public interface ManagementRuntime extends SessionRuntime, AutoCloseable {

    /**
     * Opens a session as {@link SessionRuntime#openSession} does, in the scope the calling thread
     * works in now; the handle keeps that scope for everything done through it. The runtime closes
     * the handle when it is closed.
     */
    @Override
    ManagedSessionHandle openSession(SessionSpec sessionSpec);

    /**
     * A handle on a session of the scope the calling thread works in now, as
     * {@link SessionRuntime#findSession} finds it; the handle keeps that scope. Empty for an id no
     * session of that namespace has.
     */
    Optional<ManagedSessionHandle> findManagedSession(SessionId sessionId);

    /** {@link #findManagedSession}, as a plain {@link SessionHandle}. */
    @Override
    default Optional<SessionHandle> findSession(SessionId sessionId) {
        return findManagedSession(sessionId).map(SessionHandle.class::cast);
    }

    /**
     * This runtime seen from {@code scope}: what is got or done through the view works in its
     * namespace, on behalf of its user, on any thread. The usual way to work in a namespace other than
     * the calling thread's; {@link #runIn} is for a body of several calls in one.
     */
    ScopedManagement in(Scope scope);

    /**
     * Opens the user's session on the stored agent of that name, as {@link SessionManagement#openOn}
     * does: in the namespace the calling thread works in now, on behalf of {@code user}. The handle
     * keeps that scope.
     *
     * @throws IllegalArgumentException if there is no stored agent of that name in the namespace
     */
    ManagedSessionHandle openSession(UserId user, String agentName);

    /**
     * Hears every session of {@code user} in the namespace the calling thread works in now, the ones
     * opened after this call included, until the subscription is closed or the runtime closes: what
     * changes about the sessions as {@link SessionManagement#listen(UserId,
     * ai.mindconnect.agent.session.port.in.SessionLifecycleListener)} tells it, and every turn of each
     * session's tree with its events, pieces, waits and end. The listener is told on threads of its
     * own, in that scope.
     *
     * <p>A session the runtime opens is heard from its first turn on; one opened elsewhere from the
     * moment its opening is told here, so what its first turn says right after opening may be missed.
     */
    Subscription listen(UserId user, SessionListener listener);

    AgentManagement agentManagement();

    SessionManagement sessionManagement();

    /** The users the installation has seen, with their own variables, time zone and chosen namespace. */
    UserService userService();

    /**
     * The tools each user keeps in their own account: a tool the agent does not name is added to that
     * user's sessions, one switched off is left out of them.
     */
    UserToolService userToolService();

    /** The namespaces the installation keeps, with their members and variables. */
    NamespaceService namespaceService();

    /**
     * Runs {@code body} on this thread in {@code scope}: in its namespace, on behalf of its user. For
     * ordinary work {@link #in(Scope)} reads better; this is for a body of several calls on the
     * runtime itself.
     */
    void runIn(Scope scope, Runnable body);

    /** {@link #runIn(Scope, Runnable)} for a body that answers. */
    <T> T runIn(Scope scope, Supplier<T> body);

    /** Stops what runs the turns and lets go of what the runtime holds; turns that are running are not waited for. */
    @Override
    void close();
}
