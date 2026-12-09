package ai.mindconnect.agent.management.port.in;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * A {@link ManagementRuntime} seen from one {@link Scope}, as {@link ManagementRuntime#in} hands it
 * out: everything got or done through it works in that scope's namespace, on behalf of its user, on
 * whatever thread it is called — no {@code runIn} around it.
 *
 * <p>It is a view, not a runtime of its own: the handles it opens are the runtime's and close with
 * it. Users and namespaces are kept for the whole installation and stay on the runtime.
 */
public interface ScopedManagement {

    /** The namespace and the user everything done here is done in. */
    Scope getScope();

    /** The agents of the scope's namespace. */
    AgentManagement agentManagement();

    /** The sessions of the scope's namespace. */
    SessionManagement sessionManagement();

    /** The tools each user keeps in their own account, called in the scope. */
    UserToolService userToolService();

    /** Opens a session as {@link ManagementRuntime#openSession(SessionSpec)} does, in the scope. */
    ManagedSessionHandle openSession(SessionSpec sessionSpec);

    /**
     * Opens a session of the scope's user on the stored agent of that name in the scope's namespace.
     *
     * @throws IllegalArgumentException if there is no stored agent of that name in the namespace
     * @throws IllegalStateException    if the scope has no user
     */
    ManagedSessionHandle openSession(String agentName);

    /** A handle on a session of the scope's namespace; empty for an id no session there has. */
    Optional<ManagedSessionHandle> findManagedSession(SessionId sessionId);

    /**
     * The scope user's sessions in the scope's namespace that stand under no other, newest first.
     *
     * @throws IllegalStateException if the scope has no user
     */
    List<Session> getSessions();

    /**
     * Hears every session of the scope's user in the scope's namespace, as
     * {@link ManagementRuntime#listen} does.
     *
     * @throws IllegalStateException if the scope has no user
     */
    Subscription listen(SessionListener listener);
}
