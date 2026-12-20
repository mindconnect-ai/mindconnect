package ai.mindconnect.agent.browsertest;

import static ai.mindconnect.agent.browsertest.ApiClient.quoted;
import static ai.mindconnect.agent.browsertest.ApiClient.script;
import static ai.mindconnect.agent.browsertest.SseStream.eventOf;
import static ai.mindconnect.agent.browsertest.SseStream.type;
import static ai.mindconnect.agent.browsertest.TurnSmokeTest.tokens;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * A lead that hands a task to a sub-agent, which gets its own script as the task: in the foreground,
 * with a question that bubbles up to the lead's stream, and in the background while the lead is idle.
 */
class SubAgentSmokeTest extends RunningApplication {

    @Test
    void a_foreground_sub_agent_answers_and_the_lead_reads_its_answer() throws Exception {
        String sub = api.createAgent("helper");
        String session = api.openSession(lead(sub));
        try (SseStream turn = api.chat(session, script(runAgent(sub, script("answer Sub says hi."), false),
                "answer Lead got: {results}"))) {
            turn.awaitClosed();

            assertThat(turn.types()).containsSubsequence("sub_agent_started", "sub_agent_event", "sub_agent_done",
                    "done(completed)");
            assertThat(eventOf(turn.await(type("sub_agent_done"))).path("text").asText()).contains("Sub says hi.");
            assertThat(tokens(turn.frames())).startsWith("Lead got: ").contains("Sub says hi.");
        }
    }

    @Test
    void a_question_of_a_sub_agent_bubbles_up_to_the_lead_and_its_answer_reaches_the_lead() throws Exception {
        String sub = api.createAgent("asking-helper", SmokeTools.CHANGE);
        String session = api.openSession(lead(sub));
        try (SseStream sessionStream = api.attach(session, 0)) {
            String callId;
            try (SseStream turn = api.chat(session, script(runAgent(sub, script(
                    "call smoke_change {\"text\":\"x\"}", "answer Sub changed {results}"), false),
                    "answer Lead got: {results}"))) {
                JsonNode card = turn.await(type("interruption_requested"));
                turn.await(type("incomplete"));
                turn.awaitClosed();
                callId = eventOf(card).path("interruption").path("call").path("callId").asText();
                assertThat(eventOf(card).path("interruption").path("sessionId").asText()).as("asked in the sub-agent's session")
                        .isNotEqualTo(session);
            }
            assertThat(api.interruptions(session)).extracting(open -> open.path("call").path("callId").asText())
                    .containsExactly(callId);

            assertThat(api.answer(session, callId, Map.of("approved", true))).isEqualTo(200);

            sessionStream.await(type("done"));
            assertThat(sessionStream.types()).containsSubsequence("interruption_requested", "interruption_resolved",
                    "sub_agent_done", "done(completed)");
            assertThat(tokens(sessionStream.frames())).contains("Lead got: ").contains("changed:x");
        }
    }

    @Test
    void a_background_sub_agent_reports_to_the_idle_lead() throws Exception {
        String sub = api.createAgent("background-helper");
        String session = api.openSession(lead(sub));
        try (SseStream sessionStream = api.attach(session, 0)) {
            try (SseStream turn = api.chat(session, script(runAgent(sub, script("hold 500",
                    "answer Background report ready."), true), "answer Started in the background."))) {
                turn.awaitClosed();
                assertThat(turn.types()).endsWith("done(completed)");
            }

            // The lead's turn, the sub-agent's own in the background, then the lead's turn its report starts.
            List<JsonNode> ends = sessionStream.awaitCount(type("done"), 3);
            assertThat(ends.get(2).path("turnId").asText()).as("a turn of its own, started by the report")
                    .isNotEqualTo(ends.get(0).path("turnId").asText()).isNotEqualTo(ends.get(1).path("turnId").asText());
        }
        assertThat(api.history(session)).extracting(TurnSmokeTest::text)
                .anySatisfy(said -> assertThat(said).contains("Background report ready."));
    }

    @Test
    void a_question_of_a_background_sub_agent_shows_on_the_session_stream_while_the_lead_is_idle() throws Exception {
        String sub = api.createAgent("background-asker", SmokeTools.CHANGE);
        String session = api.openSession(lead(sub));
        try (SseStream sessionStream = api.attach(session, 0)) {
            try (SseStream turn = api.chat(session, script(runAgent(sub, script(
                    "call smoke_change {\"text\":\"bg\"}", "answer Background changed {results}"), true),
                    "answer Started in the background."))) {
                turn.awaitClosed();
                assertThat(turn.types()).endsWith("done(completed)");
            }

            JsonNode card = eventOf(sessionStream.await(type("interruption_requested")));
            assertThat(card.path("interruption").path("call").path("toolName").asText()).isEqualTo(SmokeTools.CHANGE);
            assertThat(api.interruptions(session)).extracting(open -> open.path("call").path("callId").asText())
                    .containsExactly(card.path("interruption").path("call").path("callId").asText());

            assertThat(api.answer(session, card.path("interruption").path("call").path("callId").asText(), Map.of("approved", true))).isEqualTo(200);

            // The lead's turn, the sub-agent's own in the background, then the lead's turn its report starts.
            sessionStream.awaitCount(type("done"), 3);
        }
        assertThat(api.history(session)).extracting(TurnSmokeTest::text)
                .anySatisfy(said -> assertThat(said).contains("changed:bg"));
    }

    @Test
    void a_session_stream_without_deltas_carries_no_piece_of_any_answer_and_still_ends_with_the_answer()
            throws Exception {
        String sub = api.createAgent("coarse-helper");
        String session = api.openSession(lead(sub));
        try (SseStream whole = api.attach(session, 0); SseStream coarse = api.attachWithoutDeltas(session);
             SseStream turn = api.chat(session, script(runAgent(sub, script("stream 3 10 Sub says hi."), false),
                     "stream 4 10 Lead got: {results}"))) {
            turn.awaitClosed();
            whole.await(type("done"));
            JsonNode done = eventOf(coarse.await(type("done")));

            assertThat(whole.frames()).as("with deltas, as before: the lead's pieces and the sub-agent's, wrapped")
                    .anyMatch(type("token")).anyMatch(SubAgentSmokeTest::wrapsPiece);
            // The answer is on the done frame of every stream, with pieces or without, the turn's own included.
            assertThat(eventOf(whole.await(type("done"))).path("text").asText()).startsWith("Lead got: ");
            assertThat(eventOf(turn.await(type("done"))).path("text").asText()).startsWith("Lead got: ");
            assertThat(coarse.frames()).noneMatch(type("token")).noneMatch(type("thinking"))
                    .noneMatch(SubAgentSmokeTest::wrapsPiece);
            assertThat(coarse.types()).containsSubsequence("sub_agent_started", "sub_agent_done", "done(completed)");
            assertThat(eventOf(coarse.await(type("sub_agent_done"))).path("text").asText()).contains("Sub says hi.");
            assertThat(done.path("text").asText()).startsWith("Lead got: ").contains("Sub says hi.");
        }
    }

    @Test
    void the_user_stream_tells_that_a_session_needs_an_approval_when_a_background_sub_agent_asks_while_the_lead_is_idle()
            throws Exception {
        String sub = api.createAgent("background-asker-status", SmokeTools.CHANGE);
        String session = api.openSession(lead(sub));
        try (SseStream user = api.attachUser(); SseStream sessionStream = api.attach(session, 0)) {
            user.await(type("attached"));
            try (SseStream turn = api.chat(session, script(runAgent(sub, script("hold 400",
                    "call smoke_change {\"text\":\"bg\"}", "answer Background changed {results}"), true),
                    "answer Started in the background."))) {
                turn.awaitClosed();
                assertThat(turn.types()).endsWith("done(completed)");
            }

            user.await(status(session, "needs_approval"));
            JsonNode card = sessionStream.await(type("interruption_requested"));
            assertThat(card.path("sequence").asLong()).as("asked once the lead's turn had ended")
                    .isGreaterThan(sessionStream.await(type("done")).path("sequence").asLong());

            assertThat(api.answer(session, eventOf(card).path("interruption").path("call").path("callId").asText(), Map.of("approved", true))).isEqualTo(200);

            sessionStream.awaitCount(type("done"), 3);
            user.await(status(session, "idle"));
            assertThat(user.frames().stream().map(SseStream::eventOf)
                    .filter(event -> event.path("type").asText().equals("session_status")
                    && event.path("sessionId").asText().equals(session)).map(event -> event.path("status").asText()))
                    .as("busy while the sub-agent works, also once the lead's turn has ended")
                    .containsExactly("busy", "needs_approval", "busy", "idle");
        }
    }

    /** A frame that wraps a piece of what a sub-agent writes. */
    private static boolean wrapsPiece(JsonNode frame) {
        JsonNode event = eventOf(frame);
        String inner = event.path("event").path("type").asText();
        return event.path("type").asText().equals("sub_agent_event") && (inner.equals("token") || inner.equals("thinking"));
    }

    private static Predicate<JsonNode> status(String session, String status) {
        return frame -> eventOf(frame).path("type").asText().equals("session_status")
                && eventOf(frame).path("sessionId").asText().equals(session)
                && eventOf(frame).path("status").asText().equals(status);
    }

    /** A lead that may call {@code sub}. */
    private String lead(String sub) {
        String lead = api.createAgent("lead");
        api.updateAgent(lead, Map.of("metadata", Map.of("subAgents", List.of(api.agentName(sub)))));
        return lead;
    }

    private String runAgent(String sub, String task, boolean background) {
        return "call run_agent {\"name\":" + quoted(api.agentName(sub)) + ",\"message\":" + quoted(task)
                + (background ? ",\"background\":true" : "") + "}";
    }
}
