package ai.mindconnect.agent.browsertest;

import static ai.mindconnect.agent.browsertest.ApiClient.script;
import static ai.mindconnect.agent.browsertest.SseStream.type;
import static ai.mindconnect.agent.browsertest.TurnSmokeTest.text;
import static ai.mindconnect.agent.browsertest.TurnSmokeTest.tokens;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** Stop, while a tool runs and while the answer streams: the turn ends cancelled and leaves no call open. */
class StopSmokeTest extends RunningApplication {

    private static final String LONG_ANSWER = "This answer streams slowly so that a stop arrives in the middle of it.";

    @Test
    void a_stop_while_a_long_tool_runs_ends_the_turn_cancelled_and_closes_the_call() throws Exception {
        String session = api.openSession(api.createAgent("stop-tool", SmokeTools.WAIT));
        try (SseStream turn = api.chat(session, script("call smoke_wait {\"millis\":\"60000\"}", "answer late"))) {
            turn.await(type("tool_call_started"));

            assertThat(api.stop(session)).isEqualTo(204);

            turn.awaitClosed();
            assertThat(turn.types()).endsWith("done(CANCELLED)").doesNotContain("done(COMPLETED)");
        }
        assertThat(api.session(session).path("turnId").isNull()).isTrue();
        List<JsonNode> history = api.history(session);
        assertThat(history).extracting(entry -> entry.path("message").path("type").asText())
                .as("the call has a result: nothing is left open").containsSubsequence("TOOL_CALL", "TOOL_RESULT");
        assertThat(history).filteredOn(entry -> entry.path("message").path("type").asText().equals("TOOL_RESULT"))
                .singleElement().satisfies(result -> assertThat(result.path("message").path("metadata")
                        .path("failed").asBoolean()).as("the cut-off call ended as failed").isTrue());
        assertThat(history).extracting(TurnSmokeTest::text).doesNotContain("late");
        assertNextTurnRuns(session);
    }

    @Test
    void a_stop_while_the_answer_streams_ends_the_turn_cancelled_with_what_was_said() throws Exception {
        String session = api.openSession(api.createAgent("stop-stream"));
        try (SseStream turn = api.chat(session, script("stream 20 200 " + LONG_ANSWER))) {
            turn.await(type("token"));

            assertThat(api.stop(session)).isEqualTo(204);

            turn.awaitClosed();
            assertThat(turn.types()).endsWith("done(CANCELLED)");
            assertThat(LONG_ANSWER).startsWith(tokens(turn.frames())).isNotEqualTo(tokens(turn.frames()));
        }
        List<JsonNode> history = api.history(session);
        assertThat(history.getFirst().path("message").path("type").asText()).isEqualTo("USER");
        // As today: the part of the answer that was streamed is kept as the turn's answer, never the whole of it.
        history.stream().skip(1).map(TurnSmokeTest::text)
                .forEach(said -> assertThat(LONG_ANSWER).startsWith(said).isNotEqualTo(said));
        assertNextTurnRuns(session);
    }

    private void assertNextTurnRuns(String session) throws Exception {
        try (SseStream next = api.chat(session, script("answer Again."))) {
            next.awaitClosed();
            assertThat(next.types()).endsWith("done(COMPLETED)");
        }
        assertThat(text(api.history(session).getLast())).isEqualTo("Again.");
    }
}
