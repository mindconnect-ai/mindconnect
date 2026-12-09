package ai.mindconnect.agent.management.port.in;

import java.util.function.Supplier;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;
import ai.mindconnect.common.Facade;

/**
 * Sessions with their turns, and the agents, sessions, users and namespaces an installation keeps, as
 * one piece a program holds.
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
@Facade
public interface ManagementRuntime extends SessionRuntime, AutoCloseable {

    SessionRuntime sessionRuntime();

    @Override
    default TurnService turnService() {
        return sessionRuntime().turnService();
    }

    @Override
    default SessionService sessionService() {
        return sessionRuntime().sessionService();
    }

    /** As the session runtime opens it, which closes the handle when it is closed. */
    @Override
    default SessionHandle openSession(SessionSpec sessionSpec) {
        return sessionRuntime().openSession(sessionSpec);
    }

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

    /** Stops what runs the turns and lets go of what the runtime holds; turns that are running are not waited for. */
    @Override
    void close();
}
