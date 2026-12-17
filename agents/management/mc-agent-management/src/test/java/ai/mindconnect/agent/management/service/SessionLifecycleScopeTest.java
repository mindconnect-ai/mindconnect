package ai.mindconnect.agent.management.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A user's lifecycle listener hears the user's sessions of the namespace it listened in, in the scope of
 * whoever listened, whoever tells; its channel is gone with its last listener.
 */
class SessionLifecycleScopeTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final Namespace OTHER = new Namespace("other");
    private static final UserId ADA = UserId.of("ada");

    private final ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
    private final SessionLifecycle lifecycle = lifecycle();

    @Test
    void a_listener_hears_in_the_scope_of_whoever_listened_when_the_system_tells_on_another_thread() throws Exception {
        BlockingQueue<Scope> heardIn = new LinkedBlockingQueue<>();
        Subscription subscription = scope.callIn(Scope.of(ACME, ADA),
                () -> lifecycle.listen(ADA, event -> heardIn.add(scope.get())));

        openedOnASystemThread(ACME, "s1");

        assertThat(heardIn.poll(10, TimeUnit.SECONDS)).isEqualTo(Scope.of(ACME, ADA));
        subscription.close();
    }

    @Test
    void the_same_user_in_two_namespaces_hears_two_streams() throws Exception {
        BlockingQueue<String> inAcme = new LinkedBlockingQueue<>();
        BlockingQueue<String> inOther = new LinkedBlockingQueue<>();
        Subscription acme = scope.callIn(Scope.of(ACME, ADA),
                () -> lifecycle.listen(ADA, event -> inAcme.add(event.sessionId().value())));
        Subscription other = scope.callIn(Scope.of(OTHER, ADA),
                () -> lifecycle.listen(ADA, event -> inOther.add(event.sessionId().value())));

        openedOnASystemThread(ACME, "a1");
        openedOnASystemThread(OTHER, "o1");

        assertThat(inAcme.poll(10, TimeUnit.SECONDS)).isEqualTo("a1");
        assertThat(inOther.poll(10, TimeUnit.SECONDS)).isEqualTo("o1");
        assertThat(inAcme.poll(200, TimeUnit.MILLISECONDS)).isNull();
        assertThat(inOther.poll(200, TimeUnit.MILLISECONDS)).isNull();
        acme.close();
        other.close();
    }

    @Test
    void the_channel_is_gone_with_its_last_listener() throws Exception {
        Subscription first = scope.callIn(Scope.of(ACME, ADA), () -> lifecycle.listen(ADA, event -> { }));
        Subscription second = scope.callIn(Scope.of(ACME, ADA), () -> lifecycle.listen(ADA, event -> { }));

        first.close();
        assertThat(lifecycle.hasListeners(ACME, ADA)).isTrue();
        second.close();
        second.close();
        assertThat(lifecycle.hasListeners(ACME, ADA)).isFalse();
        openedOnASystemThread(ACME, "s1");
        assertThat(lifecycle.hasListeners(ACME, ADA)).as("telling nobody makes no channel").isFalse();
    }

    private void openedOnASystemThread(Namespace namespace, String sessionId) throws InterruptedException {
        Session session = new Session(SessionId.of(sessionId), ADA, Optional.empty(), null, Map.of(), Instant.EPOCH);
        Thread system = new Thread(() -> scope.runIn(Scope.system(namespace), () -> lifecycle.opened(session)));
        system.start();
        system.join();
    }

    private SessionLifecycle lifecycle() {
        AtomicReference<SessionLifecycle> heard = new AtomicReference<>();
        SessionLifecycle made = new SessionLifecycle(new InMemorySessionRepository(scope), scope,
                session -> Optional.empty(), session -> SessionStatus.IDLE, new SessionEventPublisher() {
                    @Override
                    public void publish(TurnEvent event) {
                    }

                    @Override
                    public void publish(SessionLifecycleEvent event) {
                        heard.get().onEvent(event);
                    }
                }, List.of());
        heard.set(made);
        return made;
    }
}
