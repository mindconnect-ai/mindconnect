package ai.mindconnect.agent.session.port.in;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionUsage;

/**
 * Sessions, as far as running an agent needs them: open one, look one up, list a user's,
 * branch one off, read what was said in one, hear what happens in them, count what they used.
 * Without a handle — every call names its session, so any
 * instance of the runtime can answer it and nothing has to be kept open
 * between two calls.
 *
 * <p>Renaming and deleting sessions is managing them, and not this API's business.
 */
public interface SessionService {

    /**
     * Opens the session {@code spec} describes and keeps it. A spec that names a source
     * ({@link SessionSpec#forkOf}) opens a fork: the new session starts with everything said so far
     * in the source, and from then on on its own — what is said in either is not seen in the other.
     *
     * <p>Only whole turns are taken along: a turn of the source that has not ended — one that runs,
     * waits for its tools or waits for an approval or an answer — stays the source's, and so does what
     * it asks; a conversation that ends in the middle of a tool call starts after the last whole turn.
     * Steering messages and follow-ups waiting for the source stay with it, and so do the names of
     * its sub-agent sessions, which the fork cannot reach. Metadata a plugin keeps about the
     * conversation, such as a summary, goes along as the spec carries it.
     *
     * @throws IllegalArgumentException if the spec names a source and there is no such session
     */
    Session open(SessionSpec spec);

    /**
     * The session with this id as it is stored, to continue it — after a restart, where the store
     * keeps sessions durably; the in-memory default only knows what this process opened. Empty for
     * an id no session was opened under.
     */
    Optional<Session> findSession(SessionId sessionId);

    /**
     * The messages stored in the session, oldest first: what every turn of it wrote — the user's
     * messages, the tool calls and results, the answers — as the session keeps them. A hook on the
     * model call changes what the model reads, not this. Those of one turn are read with
     * {@link TurnService#getMessages}.
     */
    List<TurnMessage> getMessages(SessionId sessionId);

    /**
     * A user's sessions that stand under no other, newest first — those the user opened and their
     * {@linkplain SessionSpec#forkOf forks}; not the sessions of sub-agents nor forks taken as
     * children, which are found under their parent. A program without users has its sessions
     * under {@link SessionSpec#LOCAL_USER}.
     */
    List<Session> getSessions(UserId user);

    /**
     * The sessions opened under this one for its sub-agents, oldest first, each with the name its
     * caller knows it by ({@link Session#subAgentSessionName()}); not the sessions under those, nor
     * forks taken as children.
     */
    List<Session> getSubAgentSessions(SessionId sessionId);

    /**
     * Gives the session another agent: the turns accepted from now on run
     * as it. A turn underway or waiting keeps the agent it started with.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    Session changeAgent(SessionId sessionId, AgentDefinition agent);

    /**
     * Hears the session and every session under it, however deep — the sessions of its sub-agents
     * and its forks as children — until the subscription is closed, or the runtime is: every turn in them from its
     * beginning to its end, with each standstill and end told as such, and what changes about the
     * sessions themselves. Each event says which session and turn it is from; a caller that wants
     * the session alone passes by the others.
     *
     * <p>From now on: what happened before is in the session, not replayed. Whether a turn runs
     * in it at the moment of listening, {@link TurnService#findUnfinishedTurn} says. Whoever wants to
     * hear one turn it submits, from its first event, gives its listener with
     * {@link TurnService#submit}. Nothing happens in a session before its first turn: whoever
     * listens right after {@link #open} hears all of it.
     *
     * <p>The listener is told on a thread of its own, so {@link TurnService#run} may return before
     * it has heard the turn's last events.
     */
    Subscription listen(SessionId sessionId, SessionListener listener);

    /**
     * What the model calls of the session's own turns used, in all and per model and day: each
     * round of each turn, as the message it produced records it. Not the calls of its sub-agents,
     * which are in their own sessions ({@link #getUsageIncludingChildSessions}); not the history a
     * fork started with, which its source's turns wrote; not what the runtime asks on its own,
     * such as a session's title, which writes no message.
     */
    SessionUsage getUsage(SessionId sessionId);

    /**
     * As {@link #getUsage}, together with that of every session under this one, however deep: the
     * sessions of its sub-agents and its forks taken as children.
     */
    SessionUsage getUsageIncludingChildSessions(SessionId sessionId);
}
