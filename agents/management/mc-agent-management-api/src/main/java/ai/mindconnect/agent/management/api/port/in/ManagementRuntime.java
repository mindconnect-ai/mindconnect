package ai.mindconnect.agent.management.api.port.in;

import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * Sessions with their turns, and the agents, sessions, users and namespaces an installation keeps, as
 * one piece a program holds. {@code ManagementRuntimeBuilder} of {@code mc-agent-management-builder}
 * puts one together in the process.
 *
 * <p>Sessions are opened and worked in through {@link #sessionRuntime()}; they are listed, renamed
 * and deleted through {@link #sessionManagement()}, which sees the same sessions.
 *
 * <p>One runtime serves many namespaces. Sessions, agents and skills are kept per namespace, and the
 * namespace is the one of the {@link Scope} the calling thread works in: {@link #runIn} binds one for
 * the length of a body, and the turns submitted there run in it on whatever thread they run. A call
 * outside {@code runIn} works in {@link Scope#local()}, the namespace {@code local} on nobody's
 * behalf. Users, their own tools and the namespaces themselves are kept for the whole installation.
 */
public interface ManagementRuntime extends AutoCloseable {

    SessionRuntime sessionRuntime();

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

    /** Runs {@code body} on this thread in {@code scope}: in its namespace, on behalf of its user. */
    void runIn(Scope scope, Runnable body);

    /** {@link #runIn(Scope, Runnable)} for a body that answers. */
    <T> T runIn(Scope scope, Supplier<T> body);

    /**
     * Hears every event of every session of {@code user} until the subscription is closed: of the
     * sessions open now, of those opened later and of their sub-agents' sessions, in every namespace.
     * Each event names the session it happened in. Told from now on, on a thread of its own, in the
     * order things happened; a listener in another process hears nothing. The session runtime's
     * {@link SessionRuntime#subscribe}.
     */
    default Subscription subscribe(UserId user, SessionEventListener listener) {
        return sessionRuntime().subscribe(user, listener);
    }

    /** Stops what runs the turns and lets go of what the runtime holds; turns that are running are not waited for. */
    @Override
    void close();
}
