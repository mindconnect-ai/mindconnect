package ai.mindconnect.adminui;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.management.SessionLifecycle;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionRepository;

/**
 * The management's lifecycle for a test without a runtime: no turn is under way, and what the
 * lifecycle says about a session it hears itself, as the runtime's hub would hand it on.
 */
public final class LifecycleWithoutRuntime {

    private LifecycleWithoutRuntime() {
    }

    public static SessionLifecycle over(SessionRepository sessions) {
        AtomicReference<SessionLifecycle> heard = new AtomicReference<>();
        SessionLifecycle lifecycle = new SessionLifecycle(sessions, session -> Optional.empty(),
                session -> SessionStatus.IDLE,
                (request, listener) -> { throw new UnsupportedOperationException("no turns here"); },
                new SessionEventPublisher() {
                    @Override
                    public void publish(TurnEvent event) {
                        throw new UnsupportedOperationException("no turns here");
                    }

                    @Override
                    public void publish(SessionLifecycleEvent event) {
                        heard.get().session(event);
                    }
                }, List.of());
        heard.set(lifecycle);
        return lifecycle;
    }
}
