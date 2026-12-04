package ai.mindconnect.agent.management;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionRepository;

/**
 * The runtime's publisher as far as a test without a runtime needs it: what is said about a
 * session as a whole reaches the lifecycle listener the management contributes, on the thread of
 * whoever says it, as the runtime's hub hands it on.
 */
final class LifecyclePublisher implements SessionEventPublisher {

    private final AtomicReference<SessionLifecycleListener> contributed = new AtomicReference<>();

    private LifecyclePublisher() {
    }

    /** A lifecycle wired as the management plugin wires it: what it says, it hears. */
    static SessionLifecycle lifecycle(SessionRepository sessions, Function<SessionId, Optional<Turn>> unfinishedTurn,
                                      Function<SessionId, SessionStatus> status,
                                      Function<TurnRequest, TurnId> submit, List<SessionCleanup> cleanups) {
        LifecyclePublisher publisher = new LifecyclePublisher();
        SessionLifecycle lifecycle = new SessionLifecycle(sessions, unfinishedTurn, status,
                (request, listener) -> submit.apply(request), publisher, cleanups);
        publisher.contributed.set(lifecycle);
        return lifecycle;
    }

    @Override
    public void publish(TurnEvent event) {
        throw new UnsupportedOperationException("the management publishes nothing of a turn");
    }

    @Override
    public void publish(SessionLifecycleEvent event) {
        contributed.get().session(event);
    }
}
