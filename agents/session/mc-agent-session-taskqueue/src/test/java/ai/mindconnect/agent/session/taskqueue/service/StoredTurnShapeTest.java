package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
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
    private static final AgentDefinition AGENT = new AgentDefinition("assistant", "Helps.", "You help.",
            ModelSettings.ofModel("any"), List.of(), 5, Map.of());

    /** The state of a turn task that reached its round cap. */
    private static final String STORED_INCOMPLETE = """
            {"turnStatus":"INCOMPLETE",
             "outcome":{"status":"INCOMPLETE","incompleteReason":"MAX_ROUNDS","inputTokens":10,
                        "outputTokens":2,"rounds":3,"answer":null}}""";

    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    private final TurnTaskMapper turns = new TurnTaskMapper(queue, ScopeSupplier.fixed(new Namespace("test")),
            new SessionTurnOrder(new InMemorySharedStateStore(), ScopeSupplier.fixed(new Namespace("test"))), JSON);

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
                    {"turnStatus":"COMPLETED",
                     "outcome":{"status":"%s","incompleteReason":null,"inputTokens":1,
                                "outputTokens":1,"rounds":1,"answer":null}}""".formatted(stored), new TypeReference<>() { });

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
    void the_kind_of_a_failure_is_kept_beside_the_state_and_read_back() {
        Map<String, Object> state = Map.of(TurnTaskMapper.DECISIONS, Map.of());
        Map<String, Object> failed = TurnTaskMapper.failedState(state, TurnFailure.Kind.RATE_LIMITED);

        Map<String, Object> expected = new LinkedHashMap<>(state);
        expected.put("failureKind", "RATE_LIMITED");
        assertThat(failed).isEqualTo(expected);
        assertThat(turns.turn(task().withState(failed).failed(TaskFailure.of("OpenAI rate limit (HTTP 429)", 1)))
                .failure()).contains(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "OpenAI rate limit (HTTP 429)"));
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

        assertThat(agent).isEqualTo(new AgentDefinition("researcher", "Finds sources.", "You research.",
                new ModelSettings("large", 0.2, 4000, "high", Map.of("top_p", 0.9)),
                List.of(new ToolBinding("web_search", false, Map.of("maxResultChars", 5000)),
                        new ToolBinding("file_read", true, Map.of())),
                12, Map.of("id", "a-1", "subAgents", List.of("fact-checker"))));
        assertThat(JSON.convertValue(agent, new TypeReference<Map<String, Object>>() { }))
                .isEqualTo(JSON.readValue(stored, new TypeReference<Map<String, Object>>() { }));
    }

    private static TaskRecord task() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(CallerBoundWorker.NAMESPACE, "test");
        payload.put("sessionId", "s1");
        payload.put("agent", JSON.convertValue(AGENT, new TypeReference<Map<String, Object>>() { }));
        return TaskRecord.queued("t1", TaskSubmission.of(TurnTaskMapper.TYPE, payload)).claimed("node");
    }
}
