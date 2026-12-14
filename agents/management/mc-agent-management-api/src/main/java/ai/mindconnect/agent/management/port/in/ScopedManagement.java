package ai.mindconnect.agent.management.port.in;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;

/**
 * A {@link ManagementRuntime} seen from one {@link Scope}, as {@link ManagementRuntime#in} hands it
 * out: everything got or done through it works in that scope's namespace, on behalf of its user, on
 * whatever thread it is called — no {@code runIn} around it. A user's sessions are listed through
 * {@link #sessionManagement()}.
 *
 * <p>The view {@link ManagementRuntime#current()} hands out holds no scope of its own: each call works
 * in the scope the calling thread carries at that moment, and a handle it opens keeps that one.
 *
 * <p>It is a view, not a runtime of its own: the handles it opens are the runtime's and close with
 * it. Users, any user's tools and namespaces are kept for the whole installation and stay on the
 * runtime. Once the runtime is closed, opening, finding and listening throw {@link IllegalStateException}.
 */
public interface ScopedManagement {

    /** The namespace and the user everything done here is done in; for {@code current()} the calling thread's. */
    Scope scope();

    /** The agents of the scope's namespace. */
    AgentManagement agentManagement();

    /**
     * The sessions of the scope's namespace, as the installation's access policy lets the scope's
     * principal reach them: a session it may not read is absent from every list and answers as one that
     * does not exist; changing or deleting one it may read but not change throws
     * {@code AccessDeniedException}. By default a user reaches their own sessions, a namespace admin reads
     * and deletes everyone's, the system ({@code Scope.system}) reaches every one, and nobody — a scope
     * with neither user nor system mark — none.
     */
    SessionManagement sessionManagement();

    /**
     * The groups of the scope's namespace and the grants on its definitions — who may use which agent,
     * tool, MCP server, vector store or skill. Every call needs {@code MANAGE} on the namespace: its managers
     * and the installation's admins.
     */
    AccessManagement accessManagement();

    /**
     * The installation's access policy asked for the scope: whether its user — or the system — may do an action
     * with a resource. Where no access plugin is installed it allows everything.
     */
    AccessGuard accessGuard();

    /** The directories the scope's user may pick a chat's working directories from. */
    WorkingDirectoryBrowser workingDirectoryBrowser();

    /**
     * The caller's own tools: those the scope's user keeps in their own account. The admin view over
     * every user's is the runtime's {@link ManagementRuntime#userToolService()}.
     */
    OwnToolService ownToolService();

    /**
     * Opens a session in the scope's namespace, as {@link SessionManagement#createSession} does — the
     * installation's directory policy, the default working directory and type, and the mark of a stored
     * agent the spec names apply; the handle keeps the scope for everything done through it. The
     * runtime closes the handle when it is closed.
     *
     * <p>Where the scope has a user, the session is theirs: a spec that names no user, or the
     * program's {@link SessionSpec#LOCAL_USER} as {@code SessionSpec.of(agent)}
     * does, is opened for the scope's user. A scope without a user opens the spec as it is.
     *
     * @throws IllegalArgumentException if the scope has a user and the spec names another one whose
     *                                  sessions the access policy does not let it write, if the
     *                                  spec is a fork ({@link SessionSpec#forkOf}: use
     *                                  {@link ManagedSessionHandle#fork()}), or for a directory the
     *                                  policy refuses
     */
    ManagedSessionHandle openSession(SessionSpec sessionSpec);

    /**
     * Opens a session of the scope's user on the stored agent of that name in the scope's namespace.
     *
     * @throws IllegalArgumentException if there is no stored agent of that name in the namespace
     * @throws IllegalStateException    if the scope has no user
     */
    ManagedSessionHandle openSession(String agentName);

    /**
     * A handle on a session of the scope's namespace that exists and the scope may read, as the
     * installation's access policy answers, to be closed like one {@link #openSession(SessionSpec)} hands
     * out: by default a user's own sessions, a namespace overseer's every one, and for a scope without a
     * user — as a job acts for the whole namespace — every session of the namespace.
     *
     * @return empty for an id no session there has, and for a session the scope may not read — as for one
     *         that does not exist
     */
    Optional<ManagedSessionHandle> openExistingSession(SessionId sessionId);

    /**
     * Hears every session of the scope's user in the scope's namespace, the ones opened after this
     * call included, until the subscription is closed or the runtime closes: what changes about the
     * sessions as {@link SessionManagement#listen(ai.mindconnect.agent.UserId,
     * ai.mindconnect.agent.session.port.in.SessionLifecycleListener)} tells it, and every turn of each
     * session's tree with its events, pieces, waits and end. The listener is told on threads of its
     * own, in the scope.
     *
     * <p>A session the runtime opens is heard from its first turn on; one opened elsewhere from the
     * moment its opening is told here, so what its first turn says right after opening may be missed.
     *
     * @throws IllegalStateException if the scope has no user
     */
    Subscription listen(SessionListener listener);
}
