package ai.mindconnect.agent.browsertest;

import static ai.mindconnect.agent.browsertest.ApiClient.script;
import static ai.mindconnect.agent.browsertest.SseStream.eventOf;
import static ai.mindconnect.agent.browsertest.SseStream.type;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** A turn from the message to its end, as the turn's stream and the stored messages show it. */
class TurnSmokeTest extends RunningApplication {

    @Test
    void a_plain_turn_streams_its_answer_and_ends_while_the_session_stream_stays_open() throws Exception {
        String session = api.openSession(api.createAgent("plain"));
        try (SseStream sessionStream = api.attach(session, 0);
             SseStream turn = api.chat(session, script("stream 4 10 Hello from the script."))) {
            turn.awaitClosed();

            assertThat(turn.types()).startsWith("asking_llm").contains("token").endsWith("done(completed)");
            assertThat(tokens(turn.frames())).isEqualTo("Hello from the script.");
            sessionStream.await(type("done"));
            assertThat(sessionStream.isClosed()).as("the session's stream outlives the turn").isFalse();
        }
        List<JsonNode> history = api.history(session);
        assertThat(history).extracting(entry -> entry.path("message").path("type").asText())
                .containsExactly("user", "assistant");
        assertThat(text(history.getLast())).isEqualTo("Hello from the script.");
    }

    @Test
    void a_tool_that_needs_no_approval_runs_and_the_model_reads_its_result() throws Exception {
        String session = api.openSession(api.createAgent("echo", SmokeTools.ECHO));
        try (SseStream turn = api.chat(session, script(
                "call smoke_echo {\"text\":\"ping\"}",
                "answer The tool said {results}."))) {
            turn.awaitClosed();

            assertThat(turn.types()).containsSubsequence("tool_call_started", "tool_call_result", "done(completed)")
                    .doesNotContain("interruption_requested");
            assertThat(eventOf(turn.await(type("tool_call_result"))).path("result").asText()).contains("echo:ping");
            assertThat(tokens(turn.frames())).isEqualTo("The tool said echo:ping.");
        }
        assertThat(api.history(session)).extracting(entry -> entry.path("message").path("type").asText())
                .containsExactly("user", "tool_call", "tool_dispatched", "tool_result", "assistant");
    }

    @Test
    void at_the_round_cap_the_turn_closes_with_an_answer_without_tools_and_says_so() throws Exception {
        String agent = api.createAgent("capped", SmokeTools.ECHO);
        api.updateAgent(agent, Map.of("maxRounds", 3));
        String session = api.openSession(agent);
        try (SseStream turn = api.chat(session, script("loop smoke_echo {\"text\":\"again\"}"))) {
            turn.awaitClosed();

            JsonNode done = eventOf(turn.await(type("done")));
            assertThat(done.path("status").asText()).isEqualTo("completed");
            assertThat(done.path("roundCap").asInt()).isEqualTo(3);
            assertThat(tokens(turn.frames())).isEqualTo("Answered without tools.");
        }
        assertThat(text(api.history(session).getLast())).isEqualTo("Answered without tools.");
    }

    @Test
    void a_provider_error_fails_the_turn_with_a_readable_message() throws Exception {
        String session = api.openSession(api.createAgent("failing"));
        try (SseStream turn = api.chat(session, script("fail 400 The scripted provider refused."))) {
            turn.awaitClosed();

            assertThat(eventOf(turn.await(type("error"))).path("error").asText())
                    .contains("The scripted provider refused.");
            assertThat(turn.types()).doesNotContain("done(completed)");
        }
        assertThat(api.session(session).path("turnId").isNull()).as("no turn is left unfinished").isTrue();
    }

    static String tokens(List<JsonNode> frames) {
        StringBuilder text = new StringBuilder();
        frames.stream().map(SseStream::eventOf).filter(frame -> frame.path("type").asText().equals("token"))
                .forEach(frame -> text.append(frame.path("text").asText()));
        return text.toString();
    }

    static String text(JsonNode historyEntry) {
        StringBuilder text = new StringBuilder();
        historyEntry.path("message").path("content").forEach(part -> text.append(part.path("text").asText()));
        return text.toString();
    }
}
