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

/**
 * A tool that asks first — for approval, or the user a question: the turn's stream ends at the question
 * with an {@code incomplete} frame, the answer goes over its own request, and the session's stream
 * carries the turn on to its end.
 */
class ApprovalSmokeTest extends RunningApplication {

    private static final String CHANGE_A = "call smoke_change {\"text\":\"a\"}";

    @Test
    void allowed_once_the_tool_runs_and_the_turn_goes_on_on_the_session_stream() throws Exception {
        String session = api.openSession(api.createAgent("approve", SmokeTools.CHANGE));
        try (SseStream sessionStream = api.attach(session, 0)) {
            String callId = askedAndStopped(session, script(CHANGE_A, "answer Done: {results}"));

            assertThat(api.answer(session, callId, Map.of("approved", true))).isEqualTo(200);

            JsonNode resolved = eventOf(sessionStream.await(type("interruption_resolved")));
            assertThat(resolved.path("verdict").asText()).isEqualTo("APPROVED");
            sessionStream.await(type("done"));
            assertThat(sessionStream.types()).containsSubsequence("interruption_requested", "interruption_resolved",
                    "tool_call_result", "token", "done(COMPLETED)");
            assertThat(tokens(sessionStream.frames())).isEqualTo("Done: changed:a");
        }
        assertThat(api.interruptions(session)).isEmpty();
        // What the call asked is kept with the call's marker, whichever was stored first, before its result.
        assertThat(api.history(session)).extracting(entry -> entry.path("message").path("type").asText())
                .contains("TOOL_DISPATCHED").filteredOn(type -> !type.equals("TOOL_DISPATCHED"))
                .containsExactly("USER", "TOOL_CALL", "INTERRUPTION", "TOOL_RESULT", "ASSISTANT");
    }

    @Test
    void rejected_the_tool_does_not_run_no_second_card_comes_and_the_turn_ends() throws Exception {
        String session = api.openSession(api.createAgent("reject", SmokeTools.CHANGE));
        try (SseStream sessionStream = api.attach(session, 0)) {
            String callId = askedAndStopped(session, script(CHANGE_A, "answer After the refusal: {results}"));

            assertThat(api.answer(session, callId, Map.of("approved", false))).isEqualTo(200);

            assertThat(eventOf(sessionStream.await(type("interruption_resolved"))).path("verdict").asText())
                    .isEqualTo("REJECTED");
            sessionStream.await(type("done"));
            assertThat(sessionStream.types()).endsWith("done(COMPLETED)");
            assertThat(sessionStream.types().stream().filter("interruption_requested"::equals)).hasSize(1);
            assertThat(tokens(sessionStream.frames())).startsWith("After the refusal: ").doesNotContain("changed:a");
        }
        assertThat(api.interruptions(session)).isEmpty();
    }

    @Test
    void allowed_for_the_session_the_parallel_card_is_answered_too_and_the_next_call_does_not_ask() throws Exception {
        String session = api.openSession(api.createAgent("for-session", SmokeTools.CHANGE));
        try (SseStream sessionStream = api.attach(session, 0);
             SseStream turn = api.chat(session, script(CHANGE_A, "+call smoke_change {\"text\":\"b\"}",
                     "call smoke_change {\"text\":\"c\"}", "answer All: {results}"))) {
            List<JsonNode> cards = turn.awaitCount(type("interruption_requested"), 2);
            assertThat(cards).allSatisfy(card -> assertThat(eventOf(card).path("interruption").path("details")
                    .path("forSession").asBoolean()).isTrue());
            turn.awaitClosed();

            assertThat(api.answer(session, eventOf(cards.get(0)).path("interruption").path("call").path("callId").asText(),
                    Map.of("approved", true, "remember", true))).isEqualTo(200);

            sessionStream.await(type("done"));
            assertThat(sessionStream.types().stream().filter("interruption_requested"::equals))
                    .as("the third call, a round later, does not ask").hasSize(2);
            assertThat(sessionStream.types().stream().filter("interruption_resolved"::equals)).hasSize(2);
            assertThat(sessionStream.types()).endsWith("done(COMPLETED)");
            assertThat(tokens(sessionStream.frames())).isEqualTo("All: changed:c");
        }
        List<String> results = api.history(session).stream()
                .filter(entry -> entry.path("message").path("type").asText().equals("TOOL_RESULT"))
                .map(TurnSmokeTest::text).toList();
        assertThat(results).containsExactlyInAnyOrder("changed:a", "changed:b", "changed:c");
    }

    @Test
    void two_parallel_approvals_answered_one_after_the_other_both_run() throws Exception {
        String session = api.openSession(api.createAgent("two-cards", SmokeTools.CHANGE));
        String both;
        try (SseStream sessionStream = api.attach(session, 0);
             SseStream turn = api.chat(session, script(CHANGE_A, "+call smoke_change {\"text\":\"b\"}",
                     "answer Both: {results}"))) {
            List<JsonNode> cards = turn.awaitCount(type("interruption_requested"), 2);
            turn.awaitClosed();

            assertThat(api.answer(session, eventOf(cards.get(0)).path("interruption").path("call").path("callId").asText(),
                    Map.of("approved", true))).isEqualTo(200);
            sessionStream.await(type("interruption_resolved"));
            // The call answered first has ended before the second is answered: its result stands first.
            String first = eventOf(sessionStream.await(type("tool_call_result"))).path("result").asText();
            String second = first.equals("changed:a") ? "changed:b" : "changed:a";
            assertThat(first).isIn("changed:a", "changed:b");
            assertThat(api.interruptions(session)).as("the second still waits").hasSize(1);
            assertThat(sessionStream.types()).doesNotContain("done(COMPLETED)");

            assertThat(api.answer(session, eventOf(cards.get(1)).path("interruption").path("call").path("callId").asText(),
                    Map.of("approved", true))).isEqualTo(200);

            sessionStream.await(type("done"));
            assertThat(sessionStream.types().stream().filter("interruption_resolved"::equals)).hasSize(2);
            assertThat(sessionStream.types()).endsWith("done(COMPLETED)");
            // Each call writes its result when it ends: they stand in the order the calls were answered and ran.
            both = "Both: " + first + " | " + second;
            assertThat(tokens(sessionStream.frames())).isEqualTo(both);
        }
        assertThat(text(api.history(session).getLast())).isEqualTo(both);
    }

    @Test
    void a_stop_right_after_the_approval_answer_cancels_the_continued_turn() throws Exception {
        for (int attempt = 0; attempt < 5; attempt++) {
            String session = api.openSession(api.createAgent("stop-after-answer", SmokeTools.CHANGE));
            try (SseStream sessionStream = api.attach(session, 0)) {
                String callId = askedAndStopped(session, script(CHANGE_A, "hold 1500", "answer finished"));

                assertThat(api.answer(session, callId, Map.of("approved", true))).isEqualTo(200);
                int stopped = api.stop(session);

                sessionStream.await(type("done"));
                assertThat(stopped).as("attempt %d: a turn was there to stop", attempt).isEqualTo(204);
                assertThat(sessionStream.types()).as("attempt %d", attempt).endsWith("done(CANCELLED)");
                assertThat(tokens(sessionStream.frames())).as("attempt %d", attempt).doesNotContain("finished");
                assertThat(api.history(session)).extracting(TurnSmokeTest::text).as("attempt %d", attempt)
                        .doesNotContain("finished");
            }
        }
    }

    @Test
    void a_question_to_the_user_is_told_listed_and_answered_in_words_and_the_reply_is_the_calls_result() throws Exception {
        String session = api.openSession(api.createAgent("ask", "ask_user"));
        try (SseStream sessionStream = api.attach(session, 0)) {
            String callId;
            try (SseStream turn = api.chat(session, script("call ask_user {\"question\":\"Which city?\"}",
                    "answer Weather for {results}"))) {
                JsonNode asked = eventOf(turn.await(type("interruption_requested"))).path("interruption");
                JsonNode incomplete = turn.await(frame -> frame.path("type").asText().equals("incomplete"));
                turn.awaitClosed();
                assertThat(asked.path("kind").asText()).isEqualTo("user_input");
                assertThat(asked.path("details").path("question").asText()).isEqualTo("Which city?");
                assertThat(incomplete.path("interruptions")).singleElement()
                        .satisfies(open -> assertThat(open.path("details").path("question").asText()).isEqualTo("Which city?"));
                callId = asked.path("call").path("callId").asText();
            }
            assertThat(api.interruptions(session)).singleElement().satisfies(open -> {
                assertThat(open.path("call").path("callId").asText()).isEqualTo(callId);
                assertThat(open.path("kind").asText()).isEqualTo("user_input");
                assertThat(open.path("requestedAt").asText()).isNotEmpty();
            });

            assertThat(api.answer(session, callId, Map.of("approved", true))).as("a decision answers no question").isEqualTo(409);
            assertThat(api.answer(session, callId, Map.of("text", "Berlin"))).isEqualTo(200);
            assertThat(api.answer(session, callId, Map.of("text", "Paris"))).as("the first answer counted").isEqualTo(404);

            assertThat(eventOf(sessionStream.await(type("interruption_resolved"))).path("verdict").asText())
                    .isEqualTo("ANSWERED");
            sessionStream.await(type("done"));
            assertThat(sessionStream.types()).containsSubsequence("interruption_requested", "interruption_resolved",
                    "tool_call_result", "token", "done(COMPLETED)");
            assertThat(tokens(sessionStream.frames())).isEqualTo("Weather for Berlin");
        }
        assertThat(api.interruptions(session)).isEmpty();
    }

    /** Starts the turn and follows its own stream to the question; the call id of the card. */
    private String askedAndStopped(String session, String script) throws Exception {
        try (SseStream turn = api.chat(session, script)) {
            JsonNode card = eventOf(turn.await(type("interruption_requested")));
            JsonNode incomplete = turn.await(frame -> frame.path("type").asText().equals("incomplete"));
            turn.awaitClosed();
            assertThat(incomplete.path("interruptions")).hasSize(1);
            assertThat(card.path("interruption").path("call").path("toolName").asText()).isEqualTo(SmokeTools.CHANGE);
            assertThat(turn.types()).doesNotContain("done(COMPLETED)");
            return card.path("interruption").path("call").path("callId").asText();
        }
    }
}
