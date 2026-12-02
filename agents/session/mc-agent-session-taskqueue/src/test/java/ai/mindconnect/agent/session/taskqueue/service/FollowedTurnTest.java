package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.TurnFollow;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemorySharedStateStore;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/** A turn that ends in another process tells no stop here; the follow finds the end by looking. */
@Timeout(20)
class FollowedTurnTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.fixed(new Namespace("test"));
    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");
    private static final AgentDefinition AGENT = new AgentDefinition("assistant", "Helps.", "You help.",
            ModelSettings.ofModel("any"), List.of(), 5, Map.of());

    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    /** How the turn stands in the queue the processes share. */
    private final AtomicReference<Turn> stands = new AtomicReference<>(turn(TurnStatus.RUNNING));
    private final TurnService turnService = (TurnService) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {TurnService.class}, (proxy, method, arguments) -> {
                if (!method.getName().equals("find")) {
                    throw new UnsupportedOperationException(method.getName());
                }
                return Optional.of(stands.get());
            });
    /** Knows no session: the hub then takes each session for the top of its own tree. */
    private final SessionStore sessionStore = (SessionStore) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {SessionStore.class}, (proxy, method, arguments) -> Optional.empty());

    @AfterEach
    void close() {
        queue.close();
    }

    @Test
    void a_turn_that_ends_where_no_stop_is_told_here_is_found_ended_by_looking() throws Exception {
        TurnTaskMapper mapper = new TurnTaskMapper(queue, SCOPE,
                new SessionTurnOrder(new InMemorySharedStateStore(), SCOPE), new JsonMapperFactory(List.of()).create());
        StopWaiters stopWaiters = new StopWaiters(turnService, mapper, queue, session -> Optional.empty(),
                session -> List.of(), SCOPE);
        SessionEventHub hub = new SessionEventHub(sessionStore, SCOPE, List::of);

        TurnFollow follow = new FollowedTurn(stands.get(), event -> { }, turnService).begin(hub, stopWaiters);
        assertThat(follow.standstill()).isNotDone();
        stands.set(turn(TurnStatus.COMPLETED));

        assertThat(follow.end().get(10, TimeUnit.SECONDS).text()).isEqualTo("Done elsewhere.");
        assertThat(follow.standstill()).isCompletedWithValueMatching(turn -> turn.status() == TurnStatus.COMPLETED);
    }

    private static Turn turn(TurnStatus status) {
        return new Turn(TURN, Optional.empty(), SESSION, AGENT, status, List.of(),
                status == TurnStatus.COMPLETED
                        ? Optional.of(TurnOutcome.completed(Usage.ZERO, 1, TurnMessage.assistant("Done elsewhere.")))
                        : Optional.empty(),
                Optional.empty());
    }
}
