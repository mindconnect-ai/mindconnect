package ai.mindconnect.agent.management.port.in;

import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.common.Facade;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * Sessions with their turns, and the agents, sessions, users and namespaces an installation keeps, as
 * one piece a client holds: the same for every client, in the process or not.
 *
 * <p>Who acts is not named here. Every service acts for the caller the runtime knows — in the process
 * the scope bound to the calling thread, or the one scope a {@link LocalManagementRuntime#in} view is
 * fixed to — and checks itself what that caller may do: a session it may not read is absent, a change it
 * may not make throws {@code AccessDeniedException}. A session opened here comes as a
 * {@link ManagedSessionHandle} that acts for the same caller on any thread.
 *
 * <p>What has no named service here is reached by type through {@link #get} and {@link #find}, such as
 * the model configurations or the file store. Once the runtime is closed, every method but
 * {@link #close} throws {@link IllegalStateException}.
 */
@Facade
public interface ManagementRuntime extends AutoCloseable {

    /**
     * Who the runtime acts for: in the process the scope bound to the calling thread (or the home scope where
     * nobody is bound), for a {@link LocalManagementRuntime#in} view the one scope it is fixed to.
     *
     * @throws IllegalStateException where the runtime is strict and nobody is bound on the calling thread
     */
    Scope scope();

    /** The sessions of the caller's namespace, as the access policy lets the caller reach them. */
    SessionManagement sessionManagement();

    /** The turns of the sessions the caller may reach. */
    TurnService turnService();

    /** The agents of the caller's namespace. */
    AgentManagement agentManagement();

    /**
     * The groups of the caller's namespace and the grants on its definitions; every call needs
     * {@code MANAGE} on the namespace.
     */
    AccessManagement accessManagement();

    /** The installation's access policy asked for the caller; where no access plugin is installed it allows everything. */
    AccessGuard accessGuard();

    /** The directories the caller may pick a chat's working directories from. */
    WorkingDirectoryBrowser workingDirectoryBrowser();

    /** The working memory, compression and own directory of the sessions the caller may reach. */
    SessionWorkspaceManagement sessionWorkspaceManagement();

    /** The caller's own tools; the admin view over every user's is {@link #userToolService()}. */
    OwnToolService ownToolService();

    /** The admin view over the tools every user keeps in their own account: each call names the user. */
    UserToolService userToolService();

    /** The namespaces the installation keeps, with their members and variables. */
    NamespaceService namespaceService();

    /** The users the installation has seen, with their own variables, time zone and chosen namespace. */
    UserService userService();

    /** What a plugin of the runtime provides of {@code type}; that nothing provides it is an error. */
    <T> T get(Class<T> type);

    /** What a plugin of the runtime provides of {@code type}, if any provides it. */
    <T> Optional<T> find(Class<T> type);

    /**
     * Opens a session in the caller's namespace, as {@link SessionManagement#createSession} does. A spec
     * that names no user, or {@link SessionSpec#LOCAL_USER}, is opened for the caller's user.
     *
     * @throws IllegalArgumentException if the spec is a fork ({@link SessionSpec#forkOf}: use
     *                                  {@link ManagedSessionHandle#fork()}), names a user whose sessions
     *                                  the caller may not write, or a directory the policy refuses
     */
    ManagedSessionHandle openSession(SessionSpec sessionSpec);

    /**
     * Opens a session of the caller's user on the stored agent, as {@link SessionManagement#useAgent} switches
     * one to it. A name is found with {@link AgentManagement#findAgentByName}.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such stored agent the caller may read
     * @throws IllegalStateException                   if the caller has no user
     */
    ManagedSessionHandle openSession(AgentId agentId);

    /**
     * A handle on a session the caller may read.
     *
     * @return empty for an id no session has, and for a session the caller may not read
     */
    Optional<ManagedSessionHandle> openExistingSession(SessionId sessionId);

    /**
     * Hears every session of the caller's user in the caller's namespace, the ones opened later
     * included, until the subscription or the runtime is closed: their lifecycle and every turn of each
     * session's tree. The listener is told on threads of its own, as the caller.
     *
     * @throws IllegalStateException if the caller has no user
     */
    Subscription listen(SessionListener listener);

    /** Lets go of what the runtime holds; turns that are running are not waited for. */
    @Override
    void close();
}
