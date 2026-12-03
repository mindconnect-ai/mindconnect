package ai.mindconnect.agent.session.port.in;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionUsage;

/**
 * Sessions, as far as running an agent needs them: open one, look one up, list a user's,
 * branch one off, hear what happens in them, count what they used. Without a handle — every call names its session, so any
 * instance of the runtime can answer it and nothing has to be kept open
 * between two calls.
 *
 * <p>Renaming and deleting sessions and reading their conversation is managing them, and not
 * this API's business.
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

    Optional<Session> find(SessionId sessionId);

    /**
     * A user's sessions that stand under no other, newest first — those the user opened and their
     * {@linkplain SessionSpec#forkOf forks}; not the sessions of sub-agents nor forks taken as
     * children, which are found under their parent. A program without users has its sessions
     * under {@link SessionSpec#LOCAL_USER}.
     */
    List<Session> list(UserId user);

    /**
     * Gives the session another agent: the turns accepted from now on run
     * as it. A turn underway or waiting keeps the agent it started with.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    Session changeAgent(SessionId sessionId, AgentDefinition agent);

    /**
     * Hears one session as it happens, until the subscription is closed:
     * every turn in it from its beginning to its end — the answer as it is
     * written, the tool calls, a question a turn stops for — and what a
     * plugin has to say about the session. Not the sessions under it:
     * {@link #subscribeIncludingChildSessions} hears those too.
     *
     * <p>From now on: what happened before is in the session, not replayed.
     * Whether a turn runs in it at the moment of subscribing,
     * {@link TurnService#unfinishedTurn} says. Whoever follows one turn it
     * submits, from its first event, follows it instead
     * ({@link TurnService#follow}).
     */
    Subscription subscribe(SessionId sessionId, SessionEventListener listener);

    /**
     * As {@link #subscribe}, and also every session under this one, however
     * deep — the sessions of its sub-agents and its forks as children. Each
     * event says which session and turn it is from.
     */
    Subscription subscribeIncludingChildSessions(SessionId sessionId, SessionEventListener listener);

    /**
     * What the model calls of the session's own turns used, in all and per model and day: each
     * round of each turn, as the message it produced records it. Not the calls of its sub-agents,
     * which are in their own sessions ({@link #usageIncludingChildSessions}); not the history a
     * fork started with, which its source's turns wrote; not what the runtime asks on its own,
     * such as a session's title, which writes no message.
     */
    SessionUsage usage(SessionId sessionId);

    /**
     * As {@link #usage}, together with that of every session under this one, however deep: the
     * sessions of its sub-agents and its forks taken as children.
     */
    SessionUsage usageIncludingChildSessions(SessionId sessionId);
}
