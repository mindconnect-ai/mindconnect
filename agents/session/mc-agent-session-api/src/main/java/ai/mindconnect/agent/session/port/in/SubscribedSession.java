package ai.mindconnect.agent.session.port.in;

import ai.mindconnect.agent.session.domain.Session;

/**
 * A session just opened, with a listener that hears it and every session beneath it from the
 * start; the caller closes {@link #subscription} when it no longer listens.
 */
public record SubscribedSession(Session session, Subscription subscription) {
}
