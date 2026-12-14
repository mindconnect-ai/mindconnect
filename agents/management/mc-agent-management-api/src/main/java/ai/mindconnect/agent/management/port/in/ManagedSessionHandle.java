package ai.mindconnect.agent.management.port.in;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.common.Facade;

/**
 * One open session of a {@link ManagementRuntime}, held by a program: a {@link SessionHandle} that
 * keeps the namespace and the user the session was opened in, and does all it does there — its
 * turns, what was said in it, its listeners, and what is done to it as a managed session (fork,
 * fork as a child, cut messages, look at and compress its working memory, change its directories, rename,
 * switch agent, attach and detach a file, delete). Whoever holds it needs no {@code runIn},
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

    /**
     * The session as the management keeps it now — its title, owner, agent, status, directories and attached
     * files — read as {@link SessionManagement#findSession} reads it, where the scope may read it; works on a
     * closed handle too, as {@link #getSession()} does.
     *
     * @throws IllegalStateException if the session no longer exists, such as after it was deleted
     */
    ManagedSession getManagedSession();

    /**
     * As {@link SessionManagement#forkAsChild}: a handle on a new session under this one that starts where this one
     * stands and knows it as its parent, in the same scope, held by the runtime like this one. {@link #fork()} opens
     * the new session beside this one instead.
     */
    ManagedSessionHandle forkAsChild();

    /**
     * As {@link SessionManagement#getMessages}: what was said in the session, oldest first, each message with its
     * place, when it was kept, how long producing it took and its tokens — more than {@link #getMessages()}, which
     * answers the messages alone.
     */
    List<ManagedMessage> getManagedMessages();

    /**
     * As {@link SessionManagement#deleteMessagesInRange}: deletes the messages whose place lies between {@code from}
     * and {@code to}, both included.
     *
     * @return how many were deleted
     * @throws IllegalStateException if a message in the range was written by the session's turn that has not
     *                               ended; nothing is deleted
     */
    int deleteMessagesInRange(long from, long to);

    /**
     * What the session's agent would be sent if a turn asked the model now — its instructions, the summary of what
     * came before, which messages go along and how — and the tokens of it. Nothing is summarised or kept.
     *
     * @throws IllegalStateException where the runtime keeps no working memory
     */
    WorkingMemory getWorkingMemory();

    /**
     * Summarises everything before the session's last turn that no summary covers yet, now, to make room in the
     * model's context; nothing happens where the session's agent keeps no summary.
     *
     * @return how many messages the summary now covers in addition
     * @throws IllegalStateException where the runtime keeps no working memory
     */
    int compress();

    /**
     * As {@link SessionManagement#changeDirectories}, where the installation lets users choose directories at all;
     * clearing counts as a choice too.
     *
     * @throws IllegalArgumentException where choosing is switched off, or for a directory the user may not have
     */
    ManagedSession changeDirectories(SessionDirectories directories);

    /**
     * The directory the session was given and always keeps — its uploads live there — as the installation's
     * directory policy names it; empty where sessions get none of their own.
     */
    Optional<String> getOwnDirectory();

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
