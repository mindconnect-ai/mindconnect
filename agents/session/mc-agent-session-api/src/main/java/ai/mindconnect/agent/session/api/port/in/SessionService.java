package ai.mindconnect.agent.session.api.port.in;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.api.domain.SessionSpec;

/**
 * Sessions, as far as running an agent needs them: open one, look one up, list a user's,
 * branch one off, hear what happens in them. Without a handle — every call names its session, so any
 * instance of the runtime can answer it and nothing has to be kept open
 * between two calls.
 *
 * <p>Renaming and deleting sessions and reading their conversation is managing them, and not
 * this API's business.
 */
public interface SessionService {

    Session open(SessionSpec spec);

    Optional<Session> find(SessionId sessionId);

    /**
     * A user's sessions that stand under no other, newest first — those the user opened and their
     * {@linkplain #fork forks}; not the sessions of sub-agents nor {@linkplain #forkAsChild forks taken
     * as children}, which are found under their parent. A program without users has its sessions
     * under {@link SessionSpec#LOCAL_USER}.
     */
    List<Session> list(UserId user);

    /**
     * A new session that starts where this one stands: with everything said so far, and from then on
     * on its own — what is said in either is not seen in the other. It has the same user, agent and
     * metadata, such as the working directory, under the same parent; the names of the source's
     * sub-agent sessions stay behind, since the fork cannot reach those sessions.
     *
     * <p>Only whole turns are taken along: a turn of the source that has not ended — one that runs,
     * waits for its tools or waits for an approval or an answer — stays the source's, and so does what
     * it asks; a conversation that ends in the middle of a tool call starts after the last whole turn.
     * Steering messages and follow-ups waiting for the source stay with it. Metadata a plugin keeps
     * about the conversation, such as a summary, goes along as it is.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    Session fork(SessionId sessionId);

    /**
     * Like {@link #fork}, but opened under this session: it starts with everything said so far and
     * knows the session it came from as its parent, and is heard with it by
     * {@link #subscribeIncludingChildSessions}.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    Session forkAsChild(SessionId sessionId);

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
     * {@link TurnService#runningTurn} says. Whoever follows one turn it
     * submitted, from its first event, subscribes to the turn instead
     * ({@link TurnService#subscribe}).
     */
    Subscription subscribe(SessionId sessionId, SessionEventListener listener);

    /**
     * As {@link #subscribe}, and also every session under this one, however
     * deep — the sessions of its sub-agents and its forks as children. Each
     * event says which session and turn it is from.
     */
    Subscription subscribeIncludingChildSessions(SessionId sessionId, SessionEventListener listener);
}
