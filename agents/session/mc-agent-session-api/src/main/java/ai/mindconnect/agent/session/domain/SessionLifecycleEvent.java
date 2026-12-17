package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.SessionId;

/**
 * What changed about a session as a whole, coarse enough for a list of sessions: it was opened,
 * renamed or deleted, or its tree is busy, waiting or idle now. What its turns say is the other
 * family, {@link TurnEvent} and {@link TurnDelta}.
 *
 * <p>May grow in a minor release: a new kind may join this family. A {@code switch} over it outside this
 * SDK should have a {@code default} branch, so code compiled against this version keeps working.
 */
public sealed interface SessionLifecycleEvent {

    SessionId sessionId();

    /**
     * A session was opened — by a caller, as a fork, or for a sub-agent. The session is carried as it
     * was opened, so a listener reads from its metadata what it lists sessions by.
     */
    record Opened(Session session) implements SessionLifecycleEvent {
        @Override public SessionId sessionId() {
            return session.id();
        }
    }

    /** The session has a title now: one was found for it, or somebody renamed it. */
    record Renamed(SessionId sessionId, String title) implements SessionLifecycleEvent { }

    /**
     * The status of a session tree changed. Told for the session at the top of the tree, whichever
     * session of it the change came from, and only when the status differs from the one told last.
     */
    record StatusChanged(SessionId sessionId, SessionStatus status) implements SessionLifecycleEvent { }

    record Deleted(SessionId sessionId) implements SessionLifecycleEvent { }
}
