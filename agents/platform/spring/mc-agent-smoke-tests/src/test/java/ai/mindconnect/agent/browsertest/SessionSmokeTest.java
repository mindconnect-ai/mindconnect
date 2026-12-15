package ai.mindconnect.agent.browsertest;

import static ai.mindconnect.agent.browsertest.ApiClient.script;
import static ai.mindconnect.agent.browsertest.SseStream.eventOf;
import static ai.mindconnect.agent.browsertest.SseStream.type;
import static ai.mindconnect.agent.browsertest.TurnSmokeTest.text;
import static ai.mindconnect.agent.browsertest.TurnSmokeTest.tokens;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** A session across turns: a follow-up in line, a client that connects late, a stored history, a changed agent. */
class SessionSmokeTest extends RunningApplication {

    private static final String SLOW = "One two three four five six seven eight nine ten.";

    @Test
    void a_message_sent_while_a_turn_runs_is_a_follow_up_that_starts_after_it() throws Exception {
        String session = api.openSession(api.createAgent("follow-up"));
        try (SseStream sessionStream = api.attach(session, 0);
             SseStream first = api.chat(session, script("stream 5 150 " + SLOW))) {
            first.await(type("token"));
            try (SseStream second = api.chat(session, script("answer The follow-up."))) {
                first.awaitClosed();
                second.awaitClosed();

                assertThat(first.types()).endsWith("done(completed)");
                assertThat(tokens(first.frames())).isEqualTo(SLOW);
                assertThat(second.types()).endsWith("done(completed)");
                assertThat(tokens(second.frames())).isEqualTo("The follow-up.");
            }
            List<JsonNode> ends = sessionStream.awaitCount(type("done"), 2);
            String firstTurn = ends.get(0).path("turnId").asText();
            long firstEnd = ends.get(0).path("sequence").asLong();
            assertThat(sessionStream.frames()).filteredOn(frame -> !frame.path("turnId").asText().equals(firstTurn)
                            && frame.has("sequence"))
                    .as("the follow-up says nothing before the first turn has ended")
                    .allSatisfy(frame -> assertThat(frame.path("sequence").asLong()).isGreaterThan(firstEnd));
        }
        assertThat(api.history(session)).extracting(TurnSmokeTest::text)
                .containsSubsequence(SLOW, "The follow-up.");
    }

    @Test
    void the_stream_of_a_turn_queued_behind_a_running_one_carries_nothing_of_the_earlier_turn() throws Exception {
        String session = api.openSession(api.createAgent("queued", SmokeTools.WAIT));
        try (SseStream first = api.chat(session, script("call smoke_wait {\"millis\":\"400\"}",
                "stream 4 50 The first turn's answer."))) {
            first.await(type("tool_call_started"));
            try (SseStream second = api.chat(session, script("answer The follow-up."))) {
                first.awaitClosed();
                second.awaitClosed();

                assertThat(first.types()).contains("tool_call_result").endsWith("done(completed)");
                assertThat(second.types()).as("its own turn and nothing else")
                        .doesNotContain("sub_agent_event", "tool_call_started", "tool_call_result")
                        .startsWith("asking_llm").endsWith("done(completed)");
                assertThat(second.types().stream().filter("asking_llm"::equals)).hasSize(1);
                assertThat(second.types().stream().filter(told -> told.startsWith("done"))).hasSize(1);
                assertThat(tokens(second.frames())).isEqualTo("The follow-up.");
            }
        }
    }

    @Test
    void a_client_that_connects_in_the_middle_of_a_turn_sees_it_from_the_beginning_to_its_end() throws Exception {
        String session = api.openSession(api.createAgent("reconnect"));
        try (SseStream turn = api.chat(session, script("stream 10 100 " + SLOW))) {
            turn.await(type("token"));
            try (SseStream late = api.attach(session, 0)) {
                JsonNode attached = late.await(frame -> frame.path("type").asText().equals("attached"));
                assertThat(attached.path("liveTurnId").asText()).isNotEmpty();

                late.await(type("done"));
                assertThat(tokens(late.frames())).as("the replay and the live rest, together").isEqualTo(SLOW);
                assertThat(late.types()).endsWith("done(completed)");
                long middle = late.frames().stream().filter(type("token")).toList().get(4).path("sequence").asLong();

                try (SseStream resumed = api.attach(session, middle)) {
                    resumed.await(type("done"));
                    assertThat(SLOW).endsWith(tokens(resumed.frames())).isNotEqualTo(tokens(resumed.frames()));
                }
            }
        }
    }

    @Test
    void a_stored_call_without_a_result_does_not_keep_the_next_turn_from_running() throws Exception {
        String session = api.openSession(api.createAgent("open-call", SmokeTools.ECHO));
        try (SseStream turn = api.chat(session, script("call smoke_echo {\"text\":\"lost\"}", "answer Done."))) {
            turn.awaitClosed();
        }
        List<JsonNode> history = api.history(session);
        long resultSeq = history.stream()
                .filter(entry -> entry.path("message").path("type").asText().equals("TOOL_RESULT"))
                .findFirst().orElseThrow().path("sequence").asLong();
        // What a crash between the call and its result leaves behind: the call stored, its result not.
        assertThat(api.deleteMessages(session, resultSeq, history.getLast().path("sequence").asLong()))
                .isEqualTo(200);
        assertThat(api.history(session)).extracting(entry -> entry.path("message").path("type").asText())
                .containsExactly("USER", "TOOL_CALL", "TOOL_DISPATCHED");

        try (SseStream next = api.chat(session, script("answer The model read: {roles}"))) {
            next.awaitClosed();

            assertThat(next.types()).endsWith("done(completed)");
            assertThat(tokens(next.frames())).as("every call is followed by a result in what the model reads")
                    .isEqualTo("The model read: user,assistant,tool,user");
        }
    }

    @Test
    void a_session_whose_agent_changed_says_so_and_continues_as_a_new_session_on_the_current_agent()
            throws Exception {
        String agent = api.createAgent("changing");
        String session = api.openSession(agent);
        try (SseStream turn = api.chat(session, script("answer Before the change."))) {
            turn.awaitClosed();
        }
        assertThat(api.session(session).path("agentOutdated").isNull()).isTrue();

        api.updateAgent(agent, Map.of("instructions", "You are a changed smoke test agent."));

        assertThat(api.session(session).path("agentOutdated").asText()).isEqualTo("AGENT_CHANGED");
        assertThat(api.forkOnCurrentAgent(session)).isEqualTo(200);
        JsonNode continued = api.sessions(agent).stream()
                .filter(each -> !each.path("id").asText().equals(session)).findFirst().orElseThrow();
        assertThat(continued.path("agentOutdated").isNull()).isTrue();
        assertThat(api.history(continued.path("id").asText())).extracting(TurnSmokeTest::text)
                .containsExactly(script("answer Before the change."), "Before the change.");
        try (SseStream turn = api.chat(continued.path("id").asText(), script("answer After the change."))) {
            turn.awaitClosed();
            assertThat(turn.types()).endsWith("done(completed)");
        }
        assertThat(text(api.history(continued.path("id").asText()).getLast())).isEqualTo("After the change.");
        assertThat(eventOf(continued).path("id").asText()).isNotEqualTo(session);
    }
}
