package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * What a parked turn keeps of a question and of its answer, as a task store writes it: examples of
 * the stored JSON read back with the typed readers, and the factories still write that JSON.
 */
class StoredInterruptionShapeTest {

    private static final ObjectMapper JSON = new JsonMapperFactory(List.of()).create();

    /** The message the caller leaves the parked turn for an "approve always", as a task store keeps it. */
    private static final String STORED_ANSWER = """
            {"kind":"interruption-answer","interruptionId":"c1","answer":{"approved":true,"remember":true}}""";

    /** What a parked turn's state keeps of a call that waits for approval and of a question to the user. */
    private static final String STORED_DECISIONS = """
            {"c1":{"kind":"interrupted","interruptionKind":"tool_approval","toolName":"bash",
                   "arguments":{"command":"ls"},"details":{"tool":"bash"}},
             "c2":{"kind":"interrupted","interruptionKind":"user_input","toolName":"ask_user",
                   "arguments":{},"details":{"question":"Which city?"}}}""";

    @Test
    void an_answer_is_stored_in_the_shape_it_always_had() throws Exception {
        Map<String, Object> written = TurnWorker.interruptionAnswer(InterruptionAnswer.approveForSession("c1")).payload();

        assertThat(JSON.readTree(JSON.writeValueAsString(written))).isEqualTo(JSON.readTree(STORED_ANSWER));
    }

    @Test
    void a_stored_answer_reads_back_with_the_typed_readers() throws Exception {
        Map<String, Object> stored = JSON.readValue(STORED_ANSWER, new TypeReference<>() { });
        @SuppressWarnings("unchecked")
        InterruptionAnswer answer = new InterruptionAnswer((String) stored.get("interruptionId"),
                (Map<String, Object>) stored.get("answer"));

        assertThat(answer).isEqualTo(InterruptionAnswer.approveForSession("c1"));
        assertThat(answer.approved()).isTrue();
        assertThat(answer.remember()).isTrue();
    }

    @Test
    void the_questions_a_parked_turn_kept_read_back_with_the_typed_readers() throws Exception {
        Map<String, Object> state = JSON.readValue(STORED_DECISIONS, new TypeReference<>() { });

        List<Interruption> open = CallDecisionLog.fromState(state).interruptions(TurnId.of("t1"), SessionId.of("s1"));

        assertThat(open).extracting(Interruption::id).containsExactly("c1", "c2");
        assertThat(open.get(0).toolApproval()).hasValueSatisfying(call ->
                assertThat(call.arguments()).isEqualTo(Map.of("command", "ls")));
        assertThat(open.get(1).question()).contains("Which city?");
        assertThat(JSON.readTree(JSON.writeValueAsString(CallDecisionLog.fromState(state).toState())))
                .isEqualTo(JSON.readTree(STORED_DECISIONS));
    }

    @Test
    void calls_that_came_back_asking_in_another_order_are_listed_in_the_order_the_model_made_them() throws Exception {
        CallDecisionLog log = CallDecisionLog.fromState(Map.of());
        log.interrupt(ToolCall.of("c2", "bash", Map.of()), Interruption.TOOL_APPROVAL, Map.of(), 1);
        log.interrupt(ToolCall.of("c1", "bash", Map.of()), Interruption.TOOL_APPROVAL, Map.of(), 0);

        Map<String, Object> stored = JSON.readValue(JSON.writeValueAsString(log.toState()), new TypeReference<>() { });

        assertThat(CallDecisionLog.fromState(stored).interruptions(TurnId.of("t1"), SessionId.of("s1")))
                .extracting(Interruption::id).containsExactly("c1", "c2");
    }
}
