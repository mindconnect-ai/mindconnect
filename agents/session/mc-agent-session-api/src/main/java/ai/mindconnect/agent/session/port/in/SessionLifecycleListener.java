package ai.mindconnect.agent.session.port.in;

import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;

/**
 * Hears what changes about sessions as a whole — opened, renamed, status changed, deleted — and
 * nothing of what their turns say. Called in the order things happen. An implementation that
 * throws loses that call and costs the session nothing.
 *
 * <p>A plugin contributes one to hear the lifecycle of every session, on the thread of whoever
 * made the change; contributed listeners are told in their order ({@code Ordered}, else as
 * installed).
 */
@FunctionalInterface
public interface SessionLifecycleListener {

    void session(SessionLifecycleEvent event);
}
