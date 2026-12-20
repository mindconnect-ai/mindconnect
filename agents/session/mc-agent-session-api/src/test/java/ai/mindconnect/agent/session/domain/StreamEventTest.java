package ai.mindconnect.agent.session.domain;

import static org.assertj.core.api.Assertions.assertThat;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.StreamEvent;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** An event is a kind and plain values; what the runtime tells itself reads back as what was told. */
class StreamEventTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");

    private record Told<T extends StreamEvent>(EventType<T> type, T payload) {
        TurnEvent event() {
            return TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(), payload);
        }
    }

    static Stream<Told<?>> everyKind() {
        return Stream.of(
                new Told<>(EventType.ASKING_LLM, new TurnStreamEvent.AskingLlm()),
                new Told<>(EventType.TOOL_CALL_STARTED,
                        new TurnStreamEvent.ToolCallStarted("c1", "bash", Map.of("command", "ls"))),
                new Told<>(EventType.TOOL_CALL_RESULT, new TurnStreamEvent.ToolCallResult("c1", "bash", "a.txt", Optional.of(Duration.ofMillis(12)))),
                new Told<>(EventType.TOOL_CALL_FAILED, new TurnStreamEvent.ToolCallFailed("c1", "bash", "no such file", Optional.empty())),
                new Told<>(EventType.APPROVAL_REQUESTED, new TurnInterruptionEvent.ApprovalRequested("c1", "bash",
                        Map.of("command", "rm"), SessionId.of("s2"), TurnId.of("t2"), true)),
                new Told<>(EventType.APPROVAL_RESOLVED, new SessionStreamEvent.ApprovalResolved("c1", SessionId.of("s2"), TurnId.of("t2"),
                        SessionStreamEvent.ApprovalResolved.Resolution.TIMED_OUT)),
                new Told<>(EventType.INPUT_REQUESTED, new TurnInterruptionEvent.InputRequested("c2", "user_input",
                        "ask_user", Map.of("question", "Which one?"))),
                new Told<>(EventType.WAITING, new SessionStreamEvent.Waiting()),
                new Told<>(EventType.RESUMED, new SessionStreamEvent.Resumed()),
                new Told<>(EventType.TURN_USAGE, new TurnStreamEvent.TurnUsage(1200, 340, 0, 0)),
                new Told<>(EventType.DONE, new SessionStreamEvent.Done(TurnStatus.INCOMPLETE, "",
                        Optional.of(TurnOutcome.IncompleteReason.MAX_ROUNDS), Optional.empty())),
                new Told<>(EventType.DONE, new SessionStreamEvent.Done(TurnStatus.COMPLETED, "So far.",
                        Optional.empty(), Optional.of(5))),
                new Told<>(EventType.FAILED, new SessionStreamEvent.Failed(
                        new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "The model did not answer"))),
                new Told<>(EventType.CANCELLED, new SessionStreamEvent.Cancelled("The turn was cancelled")),
                new Told<>(EventType.STEERED, new SessionStreamEvent.Steered("m7", "Skip vendor C.")),
                new Told<>(EventType.SUB_AGENT_STARTED,new SessionStreamEvent.SubAgentStarted("researcher", Optional.of("this project"))),
                new Told<>(EventType.SUB_AGENT_DONE, new SessionStreamEvent.SubAgentDone("researcher", TurnStatus.COMPLETED, "Paris.", null)));
    }

    @ParameterizedTest
    @MethodSource("everyKind")
    void a_kind_of_the_runtime_reads_back_as_what_was_told(Told<?> told) {
        assertThat(told.event().event()).isEqualTo(told.payload());
        assertThat(told.event().kind()).isEqualTo(told.type().kind());
    }

    @Test
    void the_list_of_kinds_is_the_one_the_test_knows() {
        // A kind that is added gets a line above, so that it is read back too.
        assertThat(EventType.TYPES).extracting(EventType::kind)
                .containsExactlyInAnyOrderElementsOf(Stream.concat(
                        everyKind().map(told -> told.type().kind()).distinct(), Stream.of("message")).toList());
    }

    @Test
    void an_approval_stored_under_both_names_of_its_id_reads_back_and_goes_out_under_call_id_alone() {
        // As stored and sent before the id went out once: requestId and callId with one value.
        Map<String, Object> stored = Map.of("requestId", "c1", "callId", "c1", "toolName", "bash",
                "arguments", Map.of("command", "rm"), "originSessionId", "s2", "turnId", "t2", "forSession", true);
        TurnEvent event = new TurnEvent("approval_requested", SESSION, Optional.of(TURN), Optional.empty(), stored);

        TurnInterruptionEvent.ApprovalRequested read = event.as(EventType.APPROVAL_REQUESTED).orElseThrow();

        assertThat(read.interruptionId()).isEqualTo("c1");
        assertThat(read.forSession()).isTrue();
        Map<String, Object> written = new HashMap<>(stored);
        written.remove("requestId");
        assertThat(read.toDetails()).containsAllEntriesOf(written).doesNotContainKey("requestId")
                .containsEntry("forSession", true);
        assertThat(new SessionStreamEvent.ApprovalResolved("c1", SessionId.of("s2"), TurnId.of("t2"),
                SessionStreamEvent.ApprovalResolved.Resolution.APPROVED).toDetails())
                .isEqualTo(Map.of("callId", "c1", "originSessionId", "s2", "turnId", "t2",
                        "resolution", "APPROVED"));
        assertThat(new TurnInterruptionEvent.InputRequested("c2", "user_input", "ask_user",
                Map.of("question", "Which one?")).toDetails())
                .containsEntry("callId", "c2").doesNotContainKey("requestId");
    }

    @Test
    void the_end_of_a_turn_is_stored_and_sent_in_the_shape_it_always_had() {
        // As stored and sent while the reason was a string and the broken-off end was the record Error.
        Map<String, Object> incomplete = new java.util.LinkedHashMap<>();
        incomplete.put("status", "INCOMPLETE");
        incomplete.put("text", "");
        incomplete.put("incompleteReason", "MAX_OUTPUT_TOKENS");
        Map<String, Object> completed = new java.util.LinkedHashMap<>();
        completed.put("status", "COMPLETED");
        completed.put("text", "Paris.");
        completed.put("incompleteReason", null);
        Map<String, Object> failed = Map.of("status", "FAILED", "message", "The model did not answer");
        Map<String, Object> cancelled = Map.of("status", "CANCELLED", "message", "The turn was cancelled");

        SessionStreamEvent.Done readIncomplete = new TurnEvent("done", SESSION, Optional.of(TURN), Optional.empty(), incomplete)
                .as(EventType.DONE).orElseThrow();
        SessionStreamEvent.Done readCompleted = new TurnEvent("done", SESSION, Optional.of(TURN), Optional.empty(), completed)
                .as(EventType.DONE).orElseThrow();
        SessionStreamEvent.Failed readFailed = new TurnEvent("error", SESSION, Optional.of(TURN), Optional.empty(), failed)
                .as(EventType.FAILED).orElseThrow();
        SessionStreamEvent.Cancelled readCancelled = new TurnEvent("cancelled", SESSION, Optional.of(TURN), Optional.empty(), cancelled)
                .as(EventType.CANCELLED).orElseThrow();

        assertThat(readIncomplete.incompleteReason()).contains(TurnOutcome.IncompleteReason.MAX_OUTPUT_TOKENS);
        assertThat(readIncomplete.toDetails()).isEqualTo(incomplete);
        assertThat(readCompleted.incompleteReason()).isEmpty();
        assertThat(readCompleted.toDetails()).isEqualTo(completed);
        assertThat(readFailed.kind()).isEqualTo("error");
        assertThat(readFailed).isEqualTo(new SessionStreamEvent.Failed(
                new TurnFailure(TurnFailure.Kind.OTHER, "The model did not answer")));
        assertThat(readFailed.toDetails()).isEqualTo(failed);
        assertThat(readCancelled).isEqualTo(new SessionStreamEvent.Cancelled("The turn was cancelled"));
        assertThat(readCancelled.kind()).isEqualTo("cancelled");
        assertThat(readCancelled.toDetails()).isEqualTo(cancelled);
    }

    @Test
    void a_sub_agents_answer_is_told_under_text_and_one_told_under_final_text_before_still_reads() {
        TurnEvent told = TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(),
                new SessionStreamEvent.SubAgentDone("researcher", TurnStatus.COMPLETED, "Paris.", null));
        TurnEvent toldBefore = new TurnEvent("sub_agent_done", SESSION, Optional.of(TURN), Optional.empty(),
                Map.of("agentName", "researcher", "finalText", "Paris."));

        assertThat(told.details()).containsEntry("text", "Paris.").doesNotContainKey("finalText");
        assertThat(toldBefore.event()).isEqualTo(new SessionStreamEvent.SubAgentDone("researcher", TurnStatus.COMPLETED, "Paris.", null));
    }

    @Test
    void a_sub_agent_that_broke_off_is_told_with_its_status_and_why() {
        TurnEvent told = TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(),
                new SessionStreamEvent.SubAgentDone("researcher", TurnStatus.FAILED, null, "rate limited"));

        assertThat(told.details()).containsEntry("status", "FAILED").containsEntry("error", "rate limited");
        assertThat(told.event()).isEqualTo(
                new SessionStreamEvent.SubAgentDone("researcher", TurnStatus.FAILED, null, "rate limited"));
    }

    @Test
    void a_cancelled_turn_kept_as_an_error_before_it_had_a_kind_of_its_own_still_reads_as_cancelled() {
        // As stored and sent before the kind cancelled: kind error, told apart by the status.
        TurnEvent cancelledAsError = new TurnEvent("error", SESSION, Optional.of(TURN), Optional.empty(),
                Map.of("status", "CANCELLED", "message", "The turn was cancelled"));
        TurnEvent failed = new TurnEvent("error", SESSION, Optional.of(TURN), Optional.empty(),
                Map.of("status", "FAILED", "message", "boom"));
        TurnEvent failedWithoutStatus = new TurnEvent("error", SESSION, Optional.of(TURN), Optional.empty(),
                Map.of("message", "boom"));

        assertThat(cancelledAsError.event()).isEqualTo(new SessionStreamEvent.Cancelled("The turn was cancelled"));
        assertThat(cancelledAsError.is(EventType.CANCELLED)).isTrue();
        assertThat(cancelledAsError.is(EventType.FAILED)).isFalse();
        assertThat(cancelledAsError.as(EventType.FAILED)).isEmpty();
        assertThat(failed.event()).isEqualTo(new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.OTHER, "boom")));
        assertThat(failedWithoutStatus.event())
                .isEqualTo(new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.OTHER, "boom")));
        assertThat(failedWithoutStatus.is(EventType.CANCELLED)).isFalse();
    }

    @Test
    void a_cancelled_turn_is_told_under_its_own_kind_and_a_failed_one_under_error() {
        TurnEvent cancelled = TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(),
                new SessionStreamEvent.Cancelled("stopped"));
        TurnEvent failed = TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(),
                new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.OTHER, "boom")));

        assertThat(cancelled.kind()).isEqualTo("cancelled");
        assertThat(cancelled.details()).isEqualTo(Map.of("status", "CANCELLED", "message", "stopped"));
        assertThat(failed.kind()).isEqualTo("error");
        assertThat(failed.details()).isEqualTo(Map.of("status", "FAILED", "message", "boom"));
    }

    @Test
    void a_failure_keeps_its_kind_beside_the_shape_it_always_had() {
        // The kind is one key more; a failure of no kind the runtime tells apart is kept as before.
        Map<String, Object> rateLimited = Map.of("status", "FAILED", "message", "429 from the provider",
                "failureKind", "RATE_LIMITED");

        SessionStreamEvent.Failed read = new TurnEvent("error", SESSION, Optional.of(TURN), Optional.empty(), rateLimited)
                .as(EventType.FAILED).orElseThrow();

        assertThat(read).isEqualTo(new SessionStreamEvent.Failed(
                new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "429 from the provider")));
        assertThat(read.toDetails()).isEqualTo(rateLimited);
        assertThat(new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.OTHER, "boom")).toDetails())
                .isEqualTo(Map.of("status", "FAILED", "message", "boom"));
    }

    @Test
    void a_whole_message_reads_back_with_what_was_said() {
        TurnEvent event = TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(),
                new TurnStreamEvent.MessageWritten(TurnMessage.assistant("Hello.")));

        assertThat(event.as(EventType.MESSAGE_WRITTEN).orElseThrow().message().text()).isEqualTo("Hello.");
    }

    @Test
    void a_kind_the_runtime_does_not_know_is_passed_on_as_it_is() {
        TurnEvent event = new TurnEvent("review.started", SESSION, Optional.of(TURN), Optional.empty(), Map.of("reviewer", "lenient"));

        assertThat(event.event()).isEqualTo(new SessionStreamEvent.Other(event));
        assertThat(event.as(EventType.ASKING_LLM)).isEmpty();
    }

    @Test
    void an_event_of_a_turn_another_turn_started_says_so() {
        assertThat(TurnEvent.of(SESSION, Optional.of(TURN), Optional.of(TurnId.of("t0")), new TurnStreamEvent.AskingLlm())
                .ofSubAgent()).isTrue();
        assertThat(List.of(TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(), new TurnStreamEvent.AskingLlm())))
                .noneMatch(TurnEvent::ofSubAgent);
    }

    @Test
    void a_piece_the_model_writes_is_no_kind_of_event_and_says_whether_a_sub_agent_wrote_it() {
        assertThat(EventType.TYPES).extracting(EventType::kind).doesNotContain("text_delta", "thinking");
        assertThat(new TurnDelta(TurnDelta.Kind.TEXT, SESSION, TURN, Optional.of(TurnId.of("t0")), "Hel").ofSubAgent())
                .isTrue();
        assertThat(new TurnDelta(TurnDelta.Kind.THINKING, SESSION, TURN, Optional.empty(), "hm").ofSubAgent())
                .isFalse();
    }

    @Test
    void a_session_needs_an_answer_when_it_waits_for_an_approval_or_for_input() {
        assertThat(Stream.of(SessionStatus.values()).filter(SessionStatus::needsAnswer))
                .containsExactly(SessionStatus.NEEDS_APPROVAL, SessionStatus.NEEDS_INPUT);
    }

    @ParameterizedTest
    @MethodSource("everyKind")
    void only_done_failed_and_cancelled_end_a_turn(Told<?> told) {
        boolean ends = told.type() == EventType.DONE || told.type() == EventType.FAILED
                || told.type() == EventType.CANCELLED;

        assertThat(told.event().endsTurn()).isEqualTo(ends);
    }
}
