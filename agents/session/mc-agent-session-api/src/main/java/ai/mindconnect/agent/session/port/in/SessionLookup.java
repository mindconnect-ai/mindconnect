package ai.mindconnect.agent.session.port.in;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.domain.Turn;

/**
 * What a session holds, read by its id: the session itself, the turn it has not finished, its
 * messages and what its model calls used. Reading changes nothing and sets nothing going.
 */
public interface SessionLookup {

    /**
     * The session with this id as it is stored, to continue it — after a restart, where the store
     * keeps sessions durably; the in-memory default only knows what this process opened.
     * {@link SessionService#find} is the way that does not throw.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    Session session(SessionId sessionId);

    /**
     * The session's turn that has not ended yet — one that runs, waits for its tools or waits
     * for an answer — as it stands now; empty when the session is idle.
     */
    Optional<Turn> unfinishedTurn(SessionId sessionId);

    /**
     * The messages stored in the session, oldest first: what every turn of it wrote — the user's
     * messages, the tool calls and results, the answers — as the session keeps them. A hook on the
     * model call changes what the model reads, not this.
     */
    List<TurnMessage> messages(SessionId sessionId);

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
