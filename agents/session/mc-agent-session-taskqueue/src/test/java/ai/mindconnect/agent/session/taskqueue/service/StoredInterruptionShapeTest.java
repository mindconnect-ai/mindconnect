package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.Remember;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * What a session keeps of a question a call asks and of its answer, as a message store writes
 * them: examples of the stored JSON read back with the typed readers, and the factories write
 * that JSON.
 */
class StoredInterruptionShapeTest {

    private static final ObjectMapper JSON = new JsonMapperFactory(List.of()).create();
    private static final TurnMessageConverter MESSAGES = new TurnMessageConverter();

    /** A call that waits for approval, as its session keeps the question. */
    private static final String STORED_QUESTION = """
            {"id":"m3","turnId":"t1","type":"INTERRUPTION","content":[],"toolCalls":[],
             "metadata":{"callId":"c1","toolName":"bash","kind":"tool_approval",
                         "details":{"tool":"bash","arguments":{"command":"ls"},"forSession":true}}}""";

    /** The same question once it has an "approve always" for its answer. */
    private static final String STORED_ANSWERED = """
            {"id":"m3","turnId":"t1","type":"INTERRUPTION","content":[],"toolCalls":[],
             "metadata":{"callId":"c1","toolName":"bash","kind":"tool_approval",
                         "details":{"tool":"bash","arguments":{"command":"ls"},"forSession":true},
                         "answer":{"approved":true,"remember":"session"},"answerId":"a1",
                         "answeredAt":"2026-12-01T10:00:00Z","timedOut":false}}""";

    private static final TurnMessage CALL = TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of("command", "ls"))))
            .inTurn(TurnId.of("t1"));

    @Test
    void a_question_and_its_answer_are_stored_in_this_shape() throws Exception {
        TurnMessage question = TurnMessage.interruption(ToolCall.of("c1", "bash", Map.of("command", "ls")), Interruption.TOOL_APPROVAL,
                        Map.of("tool", "bash", Interruption.ARGUMENTS, Map.of("command", "ls"), Interruption.FOR_SESSION, true))
                .inTurn(TurnId.of("t1")).stored("m3");
        TurnMessage answered = question.withInterruptionAnswer("a1", InterruptionAnswer.approveForSession("c1"),
                Instant.parse("2026-12-01T10:00:00Z"), false);

        assertThat(JSON.readTree(JSON.writeValueAsString(MESSAGES.toJson(question)))).isEqualTo(JSON.readTree(STORED_QUESTION));
        assertThat(JSON.readTree(JSON.writeValueAsString(MESSAGES.toJson(answered)))).isEqualTo(JSON.readTree(STORED_ANSWERED));
    }

    @Test
    void a_stored_question_reads_back_as_the_interruption_it_was_while_it_has_no_answer() throws Exception {
        TurnMessage question = MESSAGES.fromJson(JSON.readValue(STORED_QUESTION, new TypeReference<>() { }));

        List<Interruption> open = TurnHistory.openInterruptions(SessionId.of("s1"), List.of(CALL, question));

        assertThat(question.interruptionAnswer()).isEmpty();
        assertThat(open).singleElement().satisfies(asked -> {
            assertThat(asked.id()).isEqualTo("c1");
            assertThat(asked.turnId()).isEqualTo(TurnId.of("t1"));
            assertThat(asked.toolApproval()).hasValueSatisfying(waiting ->
                    assertThat(waiting.arguments()).isEqualTo(Map.of("command", "ls")));
            assertThat(asked.runsWith()).isEqualTo(Map.of("command", "ls"));
            assertThat(asked.approvableForSession()).isTrue();
        });
    }

    @Test
    void a_stored_answer_reads_back_with_the_typed_readers_and_its_question_is_open_no_longer() throws Exception {
        TurnMessage answered = MESSAGES.fromJson(JSON.readValue(STORED_ANSWERED, new TypeReference<>() { }));

        assertThat(answered.interruptionTimedOut()).isFalse();
        assertThat(answered.interruptionAnsweredAt()).contains(Instant.parse("2026-12-01T10:00:00Z"));
        assertThat(answered.interruptionAnswerId()).contains("a1");
        assertThat(answered.interruptionAnswer()).contains(InterruptionAnswer.approveForSession("c1"));
        assertThat(answered.interruptionAnswer().orElseThrow().remember()).contains(Remember.SESSION);
        assertThat(TurnHistory.openInterruptions(SessionId.of("s1"), List.of(CALL, answered))).isEmpty();
    }
}
