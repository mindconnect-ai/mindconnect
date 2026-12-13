package ai.mindconnect.agent.management.port.in;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;
import ai.mindconnect.common.Facade;

/**
 * Sessions with their turns, and the agents, sessions, users and namespaces an installation keeps, as
 * one piece a program holds.
 *
 * <p>A runtime is a container; the API is what it hands out. One runtime serves many namespaces.
 * Sessions, agents and skills are kept per namespace and reached through {@link #in(Scope)}: a
 * {@link ScopedManagement}, a view of the runtime that works in one namespace, on behalf of one user,
 * on any thread. A session opened there comes as a {@link ManagedSessionHandle}, which keeps that
 * scope for everything done through it. Users, their own tools and the namespaces themselves are kept
 * for the whole installation and are on the runtime.
 *
 * <p>Code without a request of its own — a library, a job, a demo — names its scope with
 * {@link #in(Scope)}. Code whose thread already carries the scope — a web request the server's filter
 * bound — works through {@link #current()}, which follows that scope instead of holding one.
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
     * <p>A runtime fixed to one namespace works for any user there: the view acts for the scope's user.
     *
     * @throws IllegalStateException if the runtime is fixed to another namespace
     */
    ScopedManagement in(Scope scope);

    /**
     * This runtime seen from the scope of the calling thread, whichever it is at each call: its
     * services read the thread's scope as they are called, and a session opened, found or listened to
     * through it is in the scope the thread carries at that moment — a handle it hands out keeps that
     * scope, as one of {@link #in(Scope)} does. For code whose thread already carries the scope, such
     * as a web request the server binds; code without one names its scope with {@link #in(Scope)}. On
     * a runtime fixed to one scope it is that scope.
     */
    ScopedManagement current();

    /** The users the installation has seen, with their own variables, time zone and chosen namespace. */
    UserService userService();

    /**
     * The admin view over the tools every user keeps in their own account: each call names the user.
     * The caller's own tools are {@link ScopedManagement#ownToolService()}.
     */
    UserToolService userToolService();

    /** The namespaces the installation keeps, with their members and variables. */
    NamespaceService namespaceService();

    /**
     * Runs {@code body} on this thread in {@code scope}: in its namespace, on behalf of its user. For
     * ordinary work {@link #in(Scope)} reads better; this is for a body that needs the scope bound to
     * the thread.
     *
     * @throws IllegalStateException if the runtime is fixed to another namespace
     */
    void runIn(Scope scope, Runnable body);

    /** {@link #runIn(Scope, Runnable)} for a body that answers. */
    <T> T runIn(Scope scope, Supplier<T> body);

    /** What a plugin of the runtime provides of {@code type}; that nothing provides it is an error. */
    <T> T get(Class<T> type);

    /** What a plugin of the runtime provides of {@code type}, if any provides it. */
    <T> Optional<T> find(Class<T> type);

    /** Stops what runs the turns and lets go of what the runtime holds; turns that are running are not waited for. */
    @Override
    void close();
}
