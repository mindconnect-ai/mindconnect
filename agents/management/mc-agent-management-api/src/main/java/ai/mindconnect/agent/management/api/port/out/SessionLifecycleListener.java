package ai.mindconnect.agent.management.api.port.out;

import ai.mindconnect.agent.management.api.domain.SessionLifecycleEvent;

/** Who hears what changes about a user's sessions. Told on a thread of its own, in the order things happened. */
@FunctionalInterface
public interface SessionLifecycleListener {

    void onEvent(SessionLifecycleEvent event);
}
