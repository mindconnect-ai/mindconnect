package ai.mindconnect.agent.management.port.in;

import ai.mindconnect.agent.AgentId;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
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
    List<ManagedSession> getSessions(UserId user);

    /** Every user's sessions of the namespace that stand under no other, newest first: for whoever oversees them. */
    List<ManagedSession> getSessions();

    /** Of {@link #getSessions(UserId)}, the sessions that run on the stored agent {@code agent}, newest first. */
    default List<ManagedSession> getSessions(UserId user, AgentId agent) {
        return getSessions(user).stream().filter(session -> session.agentId().filter(agent::equals).isPresent()).toList();
    }

    /**
     * Opens a session that runs on the spec's agent from now on, whatever later becomes of the stored
     * agent it was taken from. A spec that names a stored agent ({@link ManagedSession#AGENT_ID}, as one
     * made by {@link #specOn}) marks the session with that agent as it stands now, so the session can
     * tell later whether the agent changed ({@link SessionAgent#outdated()}).
     *
     * <p>Its directories each have to pass the installation's {@link SessionDirectoryPolicy}, except
     * where a parent already works; without a working directory the session gets the one the policy
     * assigns. Without a {@link ManagedSession#TYPE} it is a {@link ManagedSession#CHAT}.
     *
     * @throws IllegalArgumentException for a directory the policy refuses
     */
    ManagedSession open(SessionSpec spec);

    /**
     * The spec of the user's session on a stored agent, to be made further with the spec's own
     * methods and opened with {@link #open(SessionSpec)}: its agent is the stored one as it stands
     * now, and its metadata names it ({@link ManagedSession#AGENT_ID}) as where the session's
     * definition came from.
     *
     * @throws IllegalArgumentException for an agent that does not exist
     */
    SessionSpec specOn(UserId user, AgentId agent);

    /**
     * Opens the user's session on a stored agent as it stands: {@link #open(SessionSpec)} of
     * {@link #specOn}, for a session that needs nothing further of its spec.
     *
     * @throws IllegalArgumentException for an agent that does not exist
     */
    default ManagedSession openOn(UserId user, AgentId agent) {
        return open(specOn(user, agent));
    }

    /**
     * A new session that starts where this one stands: with everything said so far, and from then on
     * on its own, under the same parent, with the same owner, agent, directories and attached files.
     *
     * <p>A conversation that ends in the middle of a tool call cannot be continued: the last turn
     * goes along up to its first call without a result. So a turn still under way goes along as far
     * as it got, closed in the fork; it runs on, and asks what it asks, only here.
     *
     * <p>Whoever may read the source may fork it: the caller checks that, as for {@link #getSession}.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    ManagedSession fork(SessionId sessionId);

    /**
     * Like {@link #fork}, but opened under this session: it starts with everything said so far and
     * knows the session it came from as its parent — the whole context, and somewhere to report back to.
     * It is among the source's {@link #getChildren}.
     */
    ManagedSession forkAsChild(SessionId sessionId);

    /** The sessions under this one — its sub-agents' and its forks taken as children — oldest first. */
    List<ManagedSession> getChildren(SessionId sessionId);

    /**
     * Every session under this one, at any depth: its {@link #getChildren} first, then theirs, breadth
     * first. Each session once, even where a parent link were to point back up.
     */
    default List<ManagedSession> getDescendants(SessionId sessionId) {
        List<ManagedSession> found = new java.util.ArrayList<>();
        java.util.Set<SessionId> seen = new java.util.HashSet<>(List.of(sessionId));
        java.util.ArrayDeque<SessionId> frontier = new java.util.ArrayDeque<>(List.of(sessionId));
        while (!frontier.isEmpty()) {
            for (ManagedSession child : getChildren(frontier.poll())) {
                if (seen.add(child.id())) {
                    found.add(child);
                    frontier.add(child.id());
                }
            }
        }
        return found;
    }

    /**
     * The session as it is now; empty if there is no such session. What is kept of its status is put
     * right on the way: after a crash it may say otherwise.
     */
    Optional<ManagedSession> findSession(SessionId sessionId);

    /**
     * As {@link #findSession}, for a session that has to be there.
     *
     * @throws IllegalArgumentException here and below, if there is no such session
     */
    default ManagedSession getSession(SessionId sessionId) {
        return findSession(sessionId).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + sessionId.value()));
    }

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
     * Changes the session's copy of its agent: the session runs on this definition from now on, and
     * what was said stays. The stored agent it was taken from stays where it came from, so the session
     * shows as {@link SessionAgent#changedInSession() changed in the session}.
     */
    ManagedSession changeAgent(SessionId sessionId, AgentDefinition agent);

    /**
     * The session runs on this stored agent from now on, as the agent stands now: its definition is
     * taken as the session's copy, the session's own changes are dropped, and the session is marked
     * with the agent as it is now. After a {@link #fork}, how a session continues its history on an
     * agent that changed since it began.
     *
     * @throws IllegalArgumentException also if there is no such agent
     */
    ManagedSession useAgent(SessionId sessionId, AgentId agent);

    /**
     * The definition the session's next turn runs on: the session's copy. Empty for a session without
     * an agent.
     */
    Optional<AgentDefinition> findAgent(SessionId sessionId);

    /**
     * Deletes the session with what was said in it and every session under
     * it, and what the installation's {@link SessionCleanup}s keep of them. What runs or waits in
     * them is stopped first, and its end told to whoever listens; the call waits for that.
     * Nothing happens if there is no such session.
     */
    void delete(SessionId sessionId);

    /** What was said in the session, oldest first. */
    List<ManagedMessage> getMessages(SessionId sessionId);

    /**
     * Deletes the message at {@code sequence} and everything after it: how
     * an answer is thrown away to be given again.
     *
     * @return how many were deleted
     * @throws IllegalArgumentException if there is no such session
     * @throws IllegalStateException    as {@link #deleteRange} does
     */
    default int deleteFrom(SessionId sessionId, long sequence) {
        return deleteRange(sessionId, sequence, Long.MAX_VALUE);
    }

    /**
     * As {@link #deleteFrom(SessionId, long)}, from the message with this id ({@link ManagedMessage#id()}):
     * a client holds the message, not where it stands.
     *
     * @return how many were deleted
     * @throws IllegalArgumentException if there is no such session, or no such message in it
     * @throws IllegalStateException    as {@link #deleteRange} does
     */
    default int deleteFrom(SessionId sessionId, String messageId) {
        long sequence = getMessages(sessionId).stream()
                .filter(message -> messageId.equals(message.id()))
                .mapToLong(ManagedMessage::sequence)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "There is no message " + messageId + " in session " + sessionId.value()));
        return deleteFrom(sessionId, sequence);
    }

    /**
     * Deletes the messages whose sequence lies between {@code from} and
     * {@code to}, both included. What a turn that has not ended wrote is not
     * deleted from under it — it runs, or waits for an answer to a question
     * that is one of those messages: the turn is stopped first and has ended
     * ({@code TurnService.cancel}, {@code TurnService.awaitStandstill}).
     *
     * @return how many were deleted
     * @throws IllegalArgumentException if there is no such session
     * @throws IllegalStateException    if a message in the range was written by the session's turn
     *                                  that has not ended; nothing is deleted
     */
    int deleteRange(SessionId sessionId, long from, long to);

    /**
     * Hears what changes about this user's sessions that stand under no other, in whichever
     * namespace they are, until the subscription is closed: one is opened, renamed or deleted, or
     * its status changed — what goes on in the sessions beneath it shows in that status. Never what
     * a turn says. What a list of sessions follows, each listener on a thread of its own.
     *
     * <p>From now on: how the sessions stand is read with {@link #getSessions}.
     */
    Subscription listen(UserId user, SessionLifecycleListener listener);
}
