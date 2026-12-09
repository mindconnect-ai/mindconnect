package ai.mindconnect.agent.management.port.in;

import java.util.function.Supplier;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.common.Facade;

/**
 * Sessions with their turns, and the agents, sessions, users and namespaces an installation keeps, as
 * one piece a program holds.
 *
 * <p>One runtime serves many namespaces. Sessions, agents, skills and the tools of each user are kept
 * per namespace and reached through {@link #in(Scope)}: a view of the runtime that works in one
 * namespace, on behalf of one user, on any thread. A session opened there comes as a
 * {@link ManagedSessionHandle}, which keeps that scope for everything done through it. Users and the
 * namespaces themselves are kept for the whole installation and are on the runtime.
 *
 * <p>{@link #runIn} binds a scope to the calling thread for the length of a body, for the special
 * cases that need one — a body that calls what reads the thread's scope itself.
 */
@Facade
public interface ManagementRuntime extends AutoCloseable {

    /**
     * This runtime seen from {@code scope}: what is got or done through the view works in its
     * namespace, on behalf of its user, on any thread. The usual way to work in a namespace.
     *
     * @throws IllegalStateException if the runtime is fixed to another scope
     */
    ScopedManagement in(Scope scope);

    /** The users the installation has seen, with their own variables, time zone and chosen namespace. */
    UserService userService();

    /** The namespaces the installation keeps, with their members and variables. */
    NamespaceService namespaceService();

    /**
     * Runs {@code body} on this thread in {@code scope}: in its namespace, on behalf of its user. For
     * ordinary work {@link #in(Scope)} reads better; this is for a body that needs the scope bound to
     * the thread.
     */
    void runIn(Scope scope, Runnable body);

    /** {@link #runIn(Scope, Runnable)} for a body that answers. */
    <T> T runIn(Scope scope, Supplier<T> body);

    /**
     * What a plugin of the runtime provides of {@code type}; that nothing provides it is an error.
     * {@code SessionRuntime.class} gives the session runtime underneath, for a host that works on the
     * sessions and turns as such — it works in the scope of the calling thread.
     */
    <T> T get(Class<T> type);

    /** Stops what runs the turns and lets go of what the runtime holds; turns that are running are not waited for. */
    @Override
    void close();
}
