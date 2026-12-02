package ai.mindconnect.agent.session.port.in;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnStatus;

/** A follow to the end reads the turn's end from the stop it heard, also where the queue forgot the turn since. */
class SubscribedStarterTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");
    private static final AgentDefinition AGENT = AgentDefinition.of("assistant", "Helps.", "You help.");

    private final AtomicReference<SessionEventListener> subscribed = new AtomicReference<>();
    /** What each call of whenStopped hands out, in order: the wait in place at the start, then each later one. */
    private final Queue<CompletableFuture<Turn>> stopWaits = new ConcurrentLinkedQueue<>();

    private final SessionService sessionService = (SessionService) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {SessionService.class}, (proxy, method, arguments) -> {
                if (!method.getName().equals("subscribeIncludingChildSessions")) {
                    throw new UnsupportedOperationException(method.getName());
                }
                subscribed.set((SessionEventListener) arguments[1]);
                return (Subscription) () -> subscribed.set(null);
            });

    /** A turn service that has forgotten the turn whenever it is asked for it. */
    private final TurnService turnService = (TurnService) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {TurnService.class}, (proxy, method, arguments) -> switch (method.getName()) {
                case "find" -> Optional.empty();
                case "whenStopped" -> stopWaits.remove();
                default -> throw new UnsupportedOperationException(method.getName());
            });

    @Test
    void a_follow_to_the_end_of_a_turn_forgotten_before_its_end_was_read_ends_with_the_end_not_the_wait()
            throws Exception {
        CompletableFuture<Turn> firstStop = new CompletableFuture<>();
        CompletableFuture<Turn> laterStop = new CompletableFuture<>();
        stopWaits.add(firstStop);
        stopWaits.add(laterStop);

        CompletableFuture<Turn> ended = new SubscribedStarter(sessionService, turnService)
                .followToEnd(SESSION, event -> { }, () -> Optional.of(TURN)).orElseThrow();
        firstStop.complete(turn(TurnStatus.INTERRUPTED));
        hear("waiting");
        hear("approval_resolved");
        laterStop.complete(turn(TurnStatus.COMPLETED));
        hear("done");

        assertThat(ended.get(5, TimeUnit.SECONDS).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(subscribed.get()).as("let go at the end").isNull();
    }

    private void hear(String kind) {
        subscribed.get().onEvent(new SessionEvent(kind, SESSION, Optional.of(TURN), Optional.empty(), Map.of()));
    }

    private static Turn turn(TurnStatus status) {
        return new Turn(TURN, Optional.empty(), SESSION, AGENT, status, List.of(), Optional.empty(), Optional.empty());
    }
}
