package ai.mindconnect.agent.session.port.in;

import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;

/**
 * Hears a session and every session beneath it: their lifecycle, and all their turns — each
 * turn's events and pieces, {@link #waiting(Turn)} each time a turn of the tree stands still with
 * a question and {@link #ended(Turn)} once for each turn that ends. Also for a sub-agent's turn
 * in the background, which no turn of the session waits for: whoever shows a session draws what
 * waits in its tree from here, with or without a turn of its own under way.
 *
 * <p>A caller hands one to {@link SessionRuntime#open(SessionSpec, SessionListener)} or
 * {@link SessionRuntime#listen} ({@link SessionService#listen} for a host) and is told on a
 * thread of its own. A plugin contributes one to hear every session, on the thread of the turn
 * that reports; contributed listeners are told in their order ({@code Ordered}, else as
 * installed).
 */
public interface SessionListener extends TurnListener, SessionLifecycleListener {
}
