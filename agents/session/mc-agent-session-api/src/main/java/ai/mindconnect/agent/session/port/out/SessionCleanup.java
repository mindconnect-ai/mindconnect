package ai.mindconnect.agent.session.port.out;

import ai.mindconnect.agent.session.domain.Session;

/**
 * What goes with a session when it is deleted, beyond the session and what
 * was said in it. Whoever keeps something per session — summaries, traces,
 * a directory — contributes one, so that deleting a session is one call for
 * every caller and leaves nothing behind.
 */
public interface SessionCleanup {

    /**
     * The session is about to be deleted with every session under it, and all of them are still there:
     * whatever works in them is stopped here. Called once, for the session at the top. They are deleted
     * once every cleanup has returned; one that throws keeps them.
     */
    default void onDeleting(Session session) {
    }

    /** The session is gone, with its messages; called for every session under it as well. */
    void onDeleted(Session session);
}
