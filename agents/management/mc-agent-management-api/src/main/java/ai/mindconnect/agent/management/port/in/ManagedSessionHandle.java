package ai.mindconnect.agent.management.port.in;

import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.common.Facade;

/**
 * One open session of a {@link ManagementRuntime}, held by a program: a {@link SessionHandle} that
 * keeps the namespace and the user the session was opened in, and does all it does there — its
 * turns, what was said in it, its listeners, and what is done to it as a managed session (fork,
 * rename, switch agent, attach and detach a file, delete). Whoever holds it needs no {@code runIn},
 * on whatever thread it is called.
 *
 * <p>The handle is the runtime's: closing the runtime closes every handle still open, the copies
 * {@link #fork()} hands out included. A closed handle does nothing more, as a {@link SessionHandle}:
 * what is done to the session here throws {@link IllegalStateException} too. The runtime makes it; a
 * program only holds it.
 *
 * <p>The runtime hands it out to a scope that may read the session. A turn, an answer, a steer, a
 * cancel, a withdrawn message and what changes the session — here or on a {@code TurnHandle} it hands
 * out — ask the installation's access policy first, and throw {@code AccessDeniedException} where the
 * scope may not write the session — or, for {@link #delete()}, delete it.
 */
@Facade
public interface ManagedSessionHandle extends SessionHandle {

    /** The namespace and the user the session was opened in, where everything done here is done. */
    Scope scope();

    /**
     * As {@link SessionManagement#fork}: a handle on a new session that starts where this one stands,
     * in the same scope, held by the runtime like this one.
     */
    @Override
    ManagedSessionHandle fork();

    /** As {@link SessionManagement#rename}. */
    ManagedSession rename(String title);

    /**
     * As {@link SessionManagement#useAgent}, for the stored agent of that name: the session runs on it
     * from now on, as it stands now.
     *
     * @throws IllegalArgumentException if there is no stored agent of that name
     */
    ManagedSession useAgent(String agentName);

    /** As {@link SessionManagement#attachFile}. */
    ManagedSession attachFile(SessionAttachment file);

    /** As {@link SessionManagement#detachFile}: takes the file of that name from the session. */
    ManagedSession detachFile(String fileName);

    /** As {@link SessionManagement#delete}: the session and every session under it are gone, and the handle is closed. */
    void delete();
}
