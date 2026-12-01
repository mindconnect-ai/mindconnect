package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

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
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemorySharedStateStore;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/** A wait for a turn hears the turn's stop also when the queue forgets the turn before the wait could look it up. */
class StopWaitersTest {

    private static final ObjectMapper JSON = new JsonMapperFactory(List.of()).create();
    private static final ScopeSupplier SCOPE = ScopeSupplier.fixed(new Namespace("test"));
    private static final AgentDefinition AGENT = new AgentDefinition("assistant", "Helps.", "You help.",
            ModelSettings.ofModel("any"), List.of(), 5, Map.of());

    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    private final TurnTaskMapper turnTaskMapper = new TurnTaskMapper(queue, SCOPE,
            new SessionTurnOrder(new InMemorySharedStateStore(), SCOPE), JSON);

    @AfterEach
    void close() {
        queue.close();
    }

    @Test
    void a_turn_that_ends_and_is_forgotten_between_registering_and_looking_up_is_handed_back() throws Exception {
        TaskRecord ended = turnTask().withState(TurnTaskMapper.finishedState(TurnStatus.COMPLETED,
                TurnOutcome.completed(Usage.of(10, 2), 1, TurnMessage.assistant("Hello.")))).completed("Hello.");
        AtomicReference<StopWaiters> waiters = new AtomicReference<>();
        AtomicBoolean endedOnce = new AtomicBoolean();
        // The first lookup comes too late: the turn ended — which the queue told — and was forgotten since.
        TurnService turnService = (TurnService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {TurnService.class}, (proxy, method, arguments) -> {
                    if (!method.getName().equals("find")) {
                        throw new UnsupportedOperationException(method.getName());
                    }
                    if (endedOnce.compareAndSet(false, true)) {
                        waiters.get().onTerminal(ended);
                    }
                    return Optional.empty();
                });
        waiters.set(new StopWaiters(turnService, turnTaskMapper, queue, session -> Optional.empty(),
                session -> List.of(), SCOPE));

        CompletableFuture<Turn> stopped = waiters.get().whenStopped(TurnId.of("t1"));

        assertThat(stopped.get(5, TimeUnit.SECONDS).status()).isEqualTo(TurnStatus.COMPLETED);
    }

    private static TaskRecord turnTask() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(CallerBoundWorker.NAMESPACE, "test");
        payload.put("sessionId", "s1");
        payload.put("agent", JSON.convertValue(AGENT, new TypeReference<Map<String, Object>>() { }));
        return TaskRecord.queued("t1", TaskSubmission.of(TurnTaskMapper.TYPE, payload)).claimed("node");
    }
}
