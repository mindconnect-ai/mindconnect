package ai.mindconnect.agent.management.port.in;

import ai.mindconnect.agent.AgentId;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.domain.SessionDirectories;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.Subscription;

/**
 * What is done with sessions beside running turns in them. A session is
 * opened and worked in through the runtime's {@code SessionService} and
 * {@code TurnService}; it is listed, renamed, moved and deleted here, and
 * opened here where it runs on a stored agent or has to pass the
 * installation's directory policy.
 *
 * <p>Works in the namespace of whoever calls, like the runtime. Whether a
 * caller may touch a session is the caller's to check: this API knows
 * owners, not permissions.
 */
public interface SessionManagement {

    /** A user's sessions that stand under no other, newest first. */
    List<ManagedSession> list(UserId user);

    /** Of {@link #list(UserId)}, the sessions that run on the stored agent {@code agent}, newest first. */
    default List<ManagedSession> list(UserId user, AgentId agent) {
        return list(user).stream().filter(session -> session.agentId().filter(agent::equals).isPresent()).toList();
    }

    /**
     * Opens a session that runs on the spec's agent: a definition of its own, or, for a spec made by
     * {@link #specOn}, the stored agent as it stands when a turn begins. What the spec says beside — its user, the session it is opened under,
     * its directories, other metadata such as {@link ManagedSession#TYPE} —
     * is the session's. Under a parent, the new session may work where the
     * parent works without the policy being asked again.
     *
     * <p>Its directories ({@link SessionSpec#inDirectory},
     * {@link SessionSpec#withAdditionalDirectories}) each have to pass the
     * installation's {@link SessionDirectoryPolicy}; without a working
     * directory the session gets the one the policy assigns. Without a
     * {@link ManagedSession#TYPE} it is a {@link ManagedSession#CHAT}.
     *
     * @throws IllegalArgumentException for a directory the policy refuses
     */
    ManagedSession open(SessionSpec spec);

    /**
     * The spec of the user's session on a stored agent, to be made further with the spec's own
     * methods and opened with {@link #open(SessionSpec)}: its agent is the stored one as it stands
     * now, and its metadata refers to it ({@link ManagedSession#AGENT_ID}), so the session follows
     * the stored agent from turn to turn.
     *
     * @throws IllegalArgumentException for an agent that does not exist
     */
    SessionSpec specOn(UserId user, AgentId agent);

    /**
     * A new session that starts where this one stands: with everything said so far, and from then on
     * on its own — what is said in either is not seen in the other. It is the same kind of session as
     * its source, under the same parent: the same owner, the same agent (a stored agent stays referred
     * to), the same directories and attached files, and the source's title marked as a fork.
     *
     * <p>A turn of the source still under way is not taken along, and a conversation that ends in the
     * middle of a tool call cannot be continued: the fork starts after the last turn that is whole.
     * What waits for the source — steering messages, follow-ups — stays with it; its summary goes
     * along only where the fork has the messages it sums up.
     *
     * <p>Whoever may read the source may fork it: the caller checks that, as for {@link #find}.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    ManagedSession fork(SessionId sessionId);

    /**
     * Like {@link #fork}, but opened under this session: it starts with everything said so far and
     * knows the session it came from as its parent — the whole context, and somewhere to report back to.
     * It is among the source's {@link #children}.
     */
    ManagedSession forkAsChild(SessionId sessionId);

    /** The sessions under this one — its sub-agents' and its forks taken as children — oldest first. */
    List<ManagedSession> children(SessionId sessionId);

    Optional<ManagedSession> find(SessionId sessionId);

    /** @throws IllegalArgumentException here and below, if there is no such session */
    ManagedSession rename(SessionId sessionId, String title);

    /**
     * Other directories for the session. A directory it does not have yet
     * has to pass the installation's {@link SessionDirectoryPolicy}; one it
     * has stays without being asked about again, and the directory it was
     * given is kept whatever is named here.
     *
     * @throws IllegalArgumentException also for a directory the policy refuses
     */
    ManagedSession changeDirectories(SessionId sessionId, SessionDirectories directories);

    /**
     * Sets one entry of the session's metadata. For what a client keeps
     * about a session under a key of its own; what has a method here — the
     * title, the status, the directories — is changed through that method.
     */
    ManagedSession setMetadata(SessionId sessionId, String key, Object value);

    /** Attaches a file to the session; a file of the same name it already holds is replaced. */
    ManagedSession attachFile(SessionId sessionId, SessionAttachment file);

    /** Takes the file of that name from the session; nothing changes if it holds none. */
    ManagedSession detachFile(SessionId sessionId, String fileName);

    /**
     * A definition of the session's own to run on; what was said stays. A
     * session that referred to a managed agent stops following it and keeps
     * it as where the definition came from.
     */
    ManagedSession changeAgent(SessionId sessionId, AgentDefinition agent);

    /**
     * The session runs on this managed agent from now on, as that agent
     * stands when a turn begins.
     *
     * @throws IllegalArgumentException also if there is no such agent
     */
    ManagedSession useAgent(SessionId sessionId, AgentId agent);

    /**
     * The definition a turn in this session runs on now: the managed agent's
     * for a session that refers to one — as last seen, should that agent be
     * gone — else the session's own. Empty for a session without an agent.
     */
    Optional<AgentDefinition> agentOf(SessionId sessionId);

    /**
     * Starts a turn in the session on the agent it runs on now ({@link #agentOf}): a session that
     * refers to a stored agent runs on that agent as last edited, not as it was when the session
     * was opened or last ran. Every turn of a managed session does — {@code TurnService.submit} and
     * {@code SessionRuntime.start} as well; this is {@code TurnService.submit} that refuses a session
     * without an agent with an {@link IllegalStateException}, and a convenience for callers that hold
     * the management API.
     *
     * @return the turn, to follow or wait for through the {@code TurnService}
     * @throws IllegalArgumentException if there is no such session
     * @throws IllegalStateException    for a session without an agent
     */
    TurnId submitOnCurrentAgent(TurnRequest request);

    /**
     * Deletes the session with what was said in it and every session under
     * it, and what the installation's {@link SessionCleanup}s keep of them.
     * Nothing happens if there is no such session.
     */
    void delete(SessionId sessionId);

    /** What was said in the session, oldest first. */
    List<ManagedMessage> messages(SessionId sessionId);

    /**
     * Deletes the message at {@code sequence} and everything after it: how
     * an answer is thrown away to be given again.
     *
     * @return how many were deleted
     * @throws IllegalArgumentException if there is no such session
     */
    int deleteFrom(SessionId sessionId, long sequence);

    /**
     * Deletes the messages whose sequence lies between {@code from} and
     * {@code to}, both included.
     *
     * @return how many were deleted
     * @throws IllegalArgumentException if there is no such session
     */
    int deleteRange(SessionId sessionId, long from, long to);

    /**
     * Hears what changes about this user's sessions, in whichever namespace
     * they are, until the subscription is closed: one is opened, renamed or
     * deleted, a turn in one begins, asks or ends. What a list of sessions
     * follows.
     *
     * <p>From now on: how the sessions stand is read with {@link #list}.
     */
    Subscription subscribe(UserId user, SessionLifecycleListener listener);
}
