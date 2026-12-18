package ai.mindconnect.agent.session.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;

/** Who hears what, from when on. */
class SessionEventHubTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("test"));
    private static final Session SESSION = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null,
            Map.of(), Instant.EPOCH);
    private static final TurnId TURN = TurnId.of("t1");

    private final DefaultSessionStore store = new DefaultSessionStore(new InMemorySessionRepository(SCOPE),
            new InMemorySessionMessageRepository(SCOPE, Clock.systemUTC()));
    private final SessionEventHub hub = new SessionEventHub(store, SCOPE,
            new SessionEventHub.Contributed(List::of, List::of), List::of);

    @Test
    void a_listener_put_on_a_turn_that_is_talking_hears_nothing_before_it_was_told_its_turn_and_its_place()
            throws InterruptedException {
        store.insert(SESSION);
        BlockingQueue<String> told = new LinkedBlockingQueue<>();

        Subscription place = hub.follow(SESSION.id(), TURN, new TurnListener() {
            @Override
            public void onListening(TurnId turnId, Subscription place) {
                publish(new TurnStreamEvent.AskingLlm());
                told.add("listening " + turnId);
            }

            @Override
            public void onEvent(TurnEvent event) {
                told.add(event.kind());
            }
        });
        publish(new TurnStreamEvent.ToolCallResult("c1", "bash", "a.txt", Optional.empty()));

        assertThat(told.poll(10, TimeUnit.SECONDS)).isEqualTo("listening " + TURN);
        assertThat(told.poll(10, TimeUnit.SECONDS)).isEqualTo("tool_call_result");
        place.close();
    }

    @Test
    void a_session_listener_hears_in_the_scope_of_whoever_listened_whoever_publishes() throws Exception {
        store.insert(SESSION);
        Scope adas = Scope.of(new Namespace("test"), UserId.of("ada"));
        BlockingQueue<Scope> heardIn = new LinkedBlockingQueue<>();
        Subscription place = SCOPE.callIn(adas, () -> hub.listen(SESSION.id(), new SessionListener() {
            @Override
            public void onEvent(TurnEvent event) {
                heardIn.add(SCOPE.get());
            }

            @Override
            public void onEvent(ai.mindconnect.agent.session.domain.SessionLifecycleEvent event) {
            }
        }));

        Thread system = new Thread(() -> SCOPE.runIn(Scope.system(new Namespace("test")),
                () -> publish(new TurnStreamEvent.AskingLlm())));
        system.start();
        system.join();

        assertThat(heardIn.poll(10, TimeUnit.SECONDS)).isEqualTo(adas);
        place.close();
    }

    private void publish(StreamEvent event) {
        hub.publish(SESSION, List.of(TURN), TurnEvent.of(SESSION.id(), Optional.of(TURN), Optional.empty(), event));
    }
}
