package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import ai.mindconnect.agent.SessionId;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.jackson.TurnMessageJsonModule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.TurnAcceptor;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.TaskFailure;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemorySharedStateStore;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/**
 * What a finished or failed turn task keeps of its turn, as a task store writes it: examples of the
 * stored JSON read back as the turn, and what is written now is what was written before the outcome
 * and the failure were read as {@code Optional}s.
 */
class StoredTurnShapeTest {

    private static final ObjectMapper JSON = new JsonMapperFactory(List.of()).create();
    private static final AgentDefinition AGENT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);

    /** The state of a turn task that reached its round cap. */
    private static final String STORED_INCOMPLETE = """
            {"begun":true,"status":"INCOMPLETE",
             "outcome":{"status":"INCOMPLETE","incompleteReason":"MAX_ROUNDS",
                        "usage":{"inputTokens":10,"outputTokens":2,"cachedInputTokens":0,"reasoningTokens":0},
                        "rounds":3,"answer":null}}""";

    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    /** Asked nothing: no turn here has a call that may ask, and only such a turn's messages are read. */
    private final SessionStore sessionStore = (SessionStore) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {SessionStore.class}, (proxy, method, arguments) -> {
                throw new UnsupportedOperationException(method.getName());
            });
    private final TurnTaskMapper turns = new TurnTaskMapper(queue, ScopeSupplier.fixed(new Namespace("test")),
            new SessionTurnOrder(new InMemorySharedStateStore(), ScopeSupplier.fixed(new Namespace("test"))), JSON,
            sessionStore);

    @AfterEach
    void close() {
        queue.close();
    }

    @Test
    void a_finished_turn_is_stored_in_the_shape_it_always_had() throws Exception {
        Map<String, Object> written = TurnTaskMapper.finishedState(TurnStatus.INCOMPLETE,
                TurnOutcome.incomplete(TurnOutcome.IncompleteReason.MAX_ROUNDS, Usage.of(10, 2), 3));

        assertThat(JSON.readTree(JSON.writeValueAsString(written))).isEqualTo(JSON.readTree(STORED_INCOMPLETE));
    }

    @Test
    void a_stored_finished_turn_reads_back_with_its_reason() throws Exception {
        Map<String, Object> state = JSON.readValue(STORED_INCOMPLETE, new TypeReference<>() { });

        Turn turn = turns.turn(task().withState(state).completed(""));

        assertThat(turn.status()).isEqualTo(TurnStatus.INCOMPLETE);
        assertThat(turn.outcome()).hasValueSatisfying(outcome ->
                assertThat(outcome.incompleteReason()).contains(TurnOutcome.IncompleteReason.MAX_ROUNDS));
        assertThat(turn.failure()).isEmpty();
    }

    /** The names a waiting outcome was kept under before INTERRUPTED was its own: both read back as waiting. */
    @Test
    void an_outcome_stored_under_an_older_name_of_waiting_reads_back_as_waiting() throws Exception {
        for (String stored : List.of("WAITING", "WAITING_FOR_TOOLS")) {
            Map<String, Object> state = JSON.readValue("""
                    {"status":"COMPLETED",
                     "outcome":{"status":"%s","incompleteReason":null,
                                "usage":{"inputTokens":1,"outputTokens":1,"cachedInputTokens":0,"reasoningTokens":0},
                                "rounds":1,"answer":null}}""".formatted(stored), new TypeReference<>() { });

            Turn turn = turns.turn(task().withState(state).completed(""));

            assertThat(turn.outcome()).hasValueSatisfying(outcome ->
                    assertThat(outcome.status()).as(stored).isEqualTo(TurnOutcome.Status.WAITING));
        }
    }

    @Test
    void a_turn_that_failed_before_the_kind_was_kept_reads_back_as_the_other_kind_with_its_error() {
        Turn turn = turns.turn(task().failed(TaskFailure.of("Anthropic stream error: 401", 1)));

        assertThat(turn.status()).isEqualTo(TurnStatus.FAILED);
        assertThat(turn.outcome()).isEmpty();
        assertThat(turn.failure()).contains(new TurnFailure(TurnFailure.Kind.OTHER, "Anthropic stream error: 401"));
    }

    @Test
    void the_kind_of_a_failure_is_kept_in_the_state_and_read_back() {
        Map<String, Object> failed = TurnTaskMapper.failedState(TurnFailure.Kind.RATE_LIMITED);

        assertThat(failed).isEqualTo(Map.of("begun", true, "failureKind", "RATE_LIMITED"));
        assertThat(turns.turn(task().withState(failed).failed(TaskFailure.of("OpenAI rate limit (HTTP 429)", 1)))
                .failure()).contains(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "OpenAI rate limit (HTTP 429)"));
    }

    @Test
    void a_parked_turn_that_has_begun_waits_and_one_that_has_not_stands_in_line() {
        TaskRecord begun = task().withState(Map.of(TurnTaskMapper.BEGUN, true)).suspended(Set.of("call-task"));
        TaskRecord inLine = TaskRecord.queued("t1", TaskSubmission.of(TurnTaskMapper.TYPE, task().payload()))
                .suspended(Set.of("turn-before"));

        assertThat(begun.state()).isEqualTo(Map.of("begun", true));
        assertThat(turns.turn(begun).status()).isEqualTo(TurnStatus.WAITING);
        assertThat(turns.turn(inLine).status()).isEqualTo(TurnStatus.QUEUED);
    }

    @Test
    void a_turn_stopped_after_it_began_was_not_cancelled_in_line() {
        TaskRecord stoppedWhileParked = task().withState(Map.of(TurnTaskMapper.BEGUN, true)).suspended(Set.of("call-task")).cancelled();
        TaskRecord stoppedWhileItRan = task().withState(Map.of(TurnTaskMapper.BEGUN, true)).cancelled();
        TaskRecord withdrawn = TaskRecord.queued("t1", TaskSubmission.of(TurnTaskMapper.TYPE, task().payload()))
                .suspended(Set.of("turn-before")).cancelled();

        assertThat(TurnTaskMapper.cancelledInLine(stoppedWhileParked)).isFalse();
        assertThat(TurnTaskMapper.cancelledInLine(stoppedWhileItRan)).isFalse();
        assertThat(TurnTaskMapper.cancelledInLine(withdrawn)).isTrue();
        assertThat(turns.turn(stoppedWhileParked).status()).isEqualTo(TurnStatus.CANCELLED);
    }

    @Test
    void a_turn_that_ended_asks_nothing_and_its_messages_are_not_read() {
        assertThat(turns.turn(task().withState(Map.of(TurnTaskMapper.BEGUN, true)).cancelled()).interruptions()).isEmpty();
        assertThat(turns.turn(task().failed(TaskFailure.of("boom", 1))).interruptions()).isEmpty();
        assertThat(turns.turn(task().withState(Map.of(TurnTaskMapper.BEGUN, true)).suspended(Set.of())).interruptions()).isEmpty();
    }

    @Test
    void an_agent_kept_in_a_task_before_the_session_mapper_wrote_it_still_reads() throws Exception {
        // As the hand-written converter put it into a turn's payload; such turns may still wait in a queue.
        String stored = """
                {"name":"researcher","description":"Finds sources.","instructions":"You research.",
                 "modelSettings":{"model":"large","temperature":0.2,"maxOutputTokens":4000,
                                  "reasoningEffort":"high","extra":{"top_p":0.9}},
                 "tools":[{"name":"web_search","deferred":false,"metadata":{"maxResultChars":5000}},
                          {"name":"file_read","deferred":true,"metadata":{}}],
                 "maxRounds":12,
                 "metadata":{"id":"a-1","subAgents":["fact-checker"]}}""";
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(CallerBoundWorker.NAMESPACE, "test");
        payload.put("sessionId", "s1");
        payload.put("agent", JSON.readValue(stored, new TypeReference<Map<String, Object>>() { }));

        AgentDefinition agent = turns.turn(TaskRecord.queued("t1", TaskSubmission.of(TurnTaskMapper.TYPE, payload))
                .claimed("node")).agent();

        assertThat(agent).isEqualTo(AgentDefinition.of("researcher", "large")
                .withDescription("Finds sources.")
                .withInstructions("You research.")
                .withModelSettings(ModelSettings.of("large").withTemperature(0.2).withMaxOutputTokens(4000)
                        .withReasoningEffort("high").withExtra(Map.of("top_p", 0.9)))
                .withToolBindings(List.of(new ToolBinding("web_search", false, Map.of("maxResultChars", 5000)),
                        new ToolBinding("file_read", true, Map.of())))
                .withMaxRounds(12)
                .withMetadata("id", "a-1")
                .withMetadata("subAgents", List.of("fact-checker")));
        assertThat(JSON.convertValue(agent, new TypeReference<Map<String, Object>>() { }))
                .isEqualTo(JSON.readValue(stored, new TypeReference<Map<String, Object>>() { }));
    }

    @Test
    void a_mapper_that_writes_messages_for_an_api_writes_payload_and_state_as_the_plain_mapper_does() throws Exception {
        // The host's mapper is the task store's too: the REST API's modules must not reach a task.
        ObjectMapper hosts = new JsonMapperFactory(List.of(new TurnMessageJsonModule(),
                new SimpleModule("api-paths").addSerializer(Path.class, ToStringSerializer.instance))).create();
        TurnTaskMapper hostsTurns = new TurnTaskMapper(queue, ScopeSupplier.fixed(new Namespace("test")),
                new SessionTurnOrder(new InMemorySharedStateStore(), ScopeSupplier.fixed(new Namespace("test"))), hosts,
                sessionStore);
        Turn turn = new Turn(TurnId.of("t1"), Optional.empty(), SessionId.of("s1"), AGENT, TurnStatus.QUEUED,
                List.of(), Optional.empty(), Optional.empty());
        TurnAcceptor.Accepted accepted = new TurnAcceptor.Accepted(turn, TurnMessage.user(List.of(
                new ContentPart.Text("Look at this."),
                new ContentPart.Image(new ContentPart.MediaSource.FileId("f-1"), ContentPart.Image.Detail.AUTO,
                        "chart.png"))).inTurn(TurnId.of("t1")).stored("m-1"));
        Map<String, Object> caller = Map.of(CallerBoundWorker.NAMESPACE, "test");
        Map<String, Object> state = TurnTaskMapper.finishedState(TurnStatus.COMPLETED,
                TurnOutcome.completed(Usage.of(10, 2), 3, TurnMessage.assistant("Done.").stored("m-2")));

        Map<String, Object> plainPayload = turns.submission(accepted, Optional.of(TurnId.of("t0")), caller,
                Optional.empty()).payload();
        Map<String, Object> hostsPayload = hostsTurns.submission(accepted, Optional.of(TurnId.of("t0")), caller,
                Optional.empty()).payload();

        assertThat(hosts.readTree(hosts.writeValueAsString(hostsPayload)))
                .isEqualTo(JSON.readTree(JSON.writeValueAsString(plainPayload)));
        assertThat(hosts.readTree(hosts.writeValueAsString(state))).isEqualTo(JSON.readTree(JSON.writeValueAsString(state)));
    }

    private static TaskRecord task() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(CallerBoundWorker.NAMESPACE, "test");
        payload.put("sessionId", "s1");
        payload.put("agent", JSON.convertValue(AGENT, new TypeReference<Map<String, Object>>() { }));
        return TaskRecord.queued("t1", TaskSubmission.of(TurnTaskMapper.TYPE, payload)).claimed("node");
    }
}
