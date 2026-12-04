package ai.mindconnect.agent.loop.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The calls read from the messages — runnable, running, done — and the turn
 * rule that keeps ancient dangling calls dead.
 */
class TurnHistoryTest {

    // ── message fixtures ────────────────────────────────────────────────────

    private static TurnMessage user(String text, TurnId turnId) {
        return new TurnMessage(null, turnId, TurnMessage.Type.USER,
                List.of(new ContentPart.Text(text)), List.of(), Map.of());
    }

    private static TurnMessage user(String text) {
        return user(text, null);
    }

    private static TurnMessage toolCall(String callId, String name) {
        return TurnMessage.toolCalls(List.of(ToolCall.of(callId, name, Map.of("q", "x"))));
    }

    private static TurnMessage toolResult(String callId) {
        return TurnMessage.toolResult(callId, "search", "ok", false);
    }

    private static List<String> runnable(List<TurnMessage> turn) {
        return TurnHistory.runnableToolCalls(turn).stream().map(ToolCall::callId).toList();
    }

    private static List<String> running(List<TurnMessage> turn) {
        return TurnHistory.runningToolCalls(turn).stream().map(ToolCall::callId).toList();
    }

    // ── the states ──────────────────────────────────────────────────────────

    @Test
    void a_turn_starts_at_a_user_message_of_a_new_turn_and_not_at_one_steered_into_it() {
        List<TurnMessage> history = List.of(user("first", TurnId.of("t1")), TurnMessage.assistant("one"),
                user("brief", TurnId.of("t2")), toolCall("c1", "search"), toolResult("c1"), user("steered", TurnId.of("t2")),
                user("untagged"));

        assertThat(TurnHistory.turnStarts(history)).containsExactly(0, 2, 6);
        assertThat(TurnHistory.turnStarts(List.of(TurnMessage.assistant("alone")))).isEmpty();
    }

    @Test
    void no_calls_means_all_done() {
        List<TurnMessage> turn = List.of(user("hi"), TurnMessage.assistant("hello"));

        assertThat(TurnHistory.allToolCallDone(turn)).isTrue();
        assertThat(runnable(turn)).isEmpty();
        assertThat(running(turn)).isEmpty();
    }

    @Test
    void an_unanswered_call_is_runnable_and_carries_its_name_and_arguments() {
        List<TurnMessage> turn = List.of(user("hi"), toolCall("c1", "search"));

        assertThat(runnable(turn)).containsExactly("c1");
        ToolCall call = TurnHistory.runnableToolCalls(turn).get(0);
        assertThat(call.toolName()).isEqualTo("search");
        assertThat(call.arguments()).containsEntry("q", "x");
    }

    @Test
    void a_dispatched_call_is_running_not_runnable() {
        // The marker is what keeps a resume from starting a non-idempotent tool twice.
        List<TurnMessage> turn = List.of(user("hi"), toolCall("c1", "search"), TurnMessage.dispatched("c1"));

        assertThat(running(turn)).containsExactly("c1");
        assertThat(runnable(turn)).isEmpty();
    }

    @Test
    void a_result_closes_the_call() {
        List<TurnMessage> turn = List.of(
                user("hi"), toolCall("c1", "search"), TurnMessage.dispatched("c1"), toolResult("c1"));

        assertThat(runnable(turn)).isEmpty();
        assertThat(running(turn)).isEmpty();
        assertThat(TurnHistory.allToolCallDone(turn)).isTrue();
    }

    @Test
    void several_calls_of_one_message_are_tracked_apart() {
        TurnMessage twoCalls = TurnMessage.toolCalls(List.of(
                ToolCall.of("c1", "search", Map.of()),
                ToolCall.of("c2", "fetch", Map.of())));

        List<TurnMessage> turn = List.of(user("hi"), twoCalls, toolResult("c1"));

        assertThat(twoCalls.metadata()).containsEntry("callIds", List.of("c1", "c2"));
        assertThat(runnable(turn)).containsExactly("c2");
        assertThat(running(turn)).isEmpty();
    }

    @Test
    void a_null_argument_value_survives_into_the_call() {
        Map<String, Object> arguments = new HashMap<>();
        arguments.put("limit", null);

        List<TurnMessage> turn = List.of(user("hi"),
                TurnMessage.toolCalls(List.of(ToolCall.of("c1", "search", arguments))));

        assertThat(TurnHistory.runnableToolCalls(turn).get(0).arguments()).containsEntry("limit", null);
    }

    @Test
    void every_open_call_gets_a_failed_result_in_the_order_it_was_requested() {
        TurnMessage threeCalls = TurnMessage.toolCalls(List.of(
                ToolCall.of("c1", "search", Map.of()),
                ToolCall.of("c2", "fetch", Map.of()),
                ToolCall.of("c3", "read", Map.of())));
        List<TurnMessage> turn = List.of(user("hi"), threeCalls, TurnMessage.dispatched("c1"), toolResult("c2"));

        List<TurnMessage> closing = TurnHistory.failedResultsForOpenToolCalls(turn, "Error: cancelled");

        assertThat(closing).extracting(m -> m.metadata().get("callId")).containsExactly("c1", "c3");
        assertThat(TurnHistory.allToolCallDone(new java.util.ArrayList<TurnMessage>(turn) {{ addAll(closing); }}))
                .isTrue();
    }

    @Test
    void a_failed_result_belongs_to_the_turn_of_its_call_and_closing_twice_adds_nothing() {
        List<TurnMessage> history = new ArrayList<>(List.of(user("A", TurnId.of("t1")),
                toolCall("old", "search").inTurn(TurnId.of("t1")), user("B", TurnId.of("t2")),
                toolCall("new", "fetch").inTurn(TurnId.of("t2"))));

        List<TurnMessage> closing = TurnHistory.failedResultsForOpenToolCalls(history, "Error: no result");
        history.addAll(closing);

        assertThat(closing).extracting(TurnMessage::turnId).containsExactly(TurnId.of("t1"), TurnId.of("t2"));
        assertThat(closing).extracting(m -> m.toolName().orElseThrow()).containsExactly("search", "fetch");
        assertThat(TurnHistory.failedResultsForOpenToolCalls(history, "Error: no result")).isEmpty();
    }

    // ── the history as the model reads it ───────────────────────────────────

    private static final TurnId T1 = TurnId.of("t1");
    private static final TurnId T2 = TurnId.of("t2");
    private static final TurnId T3 = TurnId.of("t3");

    private static TurnMessage callsIn(TurnId turnId, String... callIds) {
        return TurnMessage.toolCalls(Arrays.stream(callIds).map(id -> ToolCall.of(id, "search", Map.of())).toList())
                .inTurn(turnId);
    }

    private static TurnMessage resultIn(TurnId turnId, String callId, String text) {
        return TurnMessage.toolResult(callId, "search", text, false).inTurn(turnId);
    }

    /** Each message read back as one word: its type, and the call it answers. */
    private static List<String> shape(List<TurnMessage> history) {
        return history.stream().map(m -> switch (m.type()) {
            case USER -> "user";
            case ASSISTANT -> "assistant";
            case TOOL_CALL -> "call " + String.join(",", m.toolCalls().stream().map(ToolCall::callId).toList());
            case TOOL_RESULT -> (m.failed() && TurnHistory.NO_RESULT.equals(m.text()) ? "none " : "result ")
                    + m.callId().orElseThrow();
            case TOOL_DISPATCHED -> "dispatched " + m.callId().orElseThrow();
            case INTERRUPTION -> "asked " + m.callId().orElseThrow();
        }).toList();
    }

    private static TurnMessage askedIn(TurnId turnId, String id, String callId, String kind) {
        return TurnMessage.interruption(callId, "search", kind, Map.of("why", kind)).inTurn(turnId).stored(id);
    }

    private static TurnMessage answered(TurnMessage question, InterruptionAnswer answer) {
        return question.withInterruptionAnswer("a1", answer, Instant.parse("2026-12-01T10:00:00Z"), false);
    }

    @Test
    void a_question_is_open_until_its_answer_is_written_onto_it_and_the_open_ones_stand_in_the_order_of_the_calls() {
        TurnMessage second = askedIn(T1, "q2", "c2", Interruption.TOOL_APPROVAL);
        TurnMessage first = askedIn(T1, "q1", "c1", Interruption.USER_INPUT);
        List<TurnMessage> turn = List.of(user("A", T1), callsIn(T1, "c1", "c2"), second, first);

        assertThat(TurnHistory.openInterruptions(SessionId.of("s1"), turn)).extracting(Interruption::id)
                .containsExactly("c1", "c2");
        assertThat(TurnHistory.openInterruptions(SessionId.of("s1"), turn).getFirst()).satisfies(open -> {
            assertThat(open.turnId()).isEqualTo(T1);
            assertThat(open.sessionId()).isEqualTo(SessionId.of("s1"));
            assertThat(open.kind()).isEqualTo(Interruption.USER_INPUT);
            assertThat(open.call()).isEqualTo(ToolCall.of("c1", "search", Map.of()));
            assertThat(open.details()).isEqualTo(Map.of("why", Interruption.USER_INPUT));
        });

        TurnMessage secondAnswered = answered(second, InterruptionAnswer.approve("c2"));
        List<TurnMessage> afterwards = List.of(user("A", T1), callsIn(T1, "c1", "c2"), secondAnswered, first);

        assertThat(TurnHistory.openInterruptions(SessionId.of("s1"), afterwards)).extracting(Interruption::id).containsExactly("c1");
        assertThat(secondAnswered.interruptionAnswer()).contains(InterruptionAnswer.approve("c2"));
        assertThat(first.interruptionAnswer()).isEmpty();
    }

    @Test
    void an_answered_question_takes_no_second_answer() {
        TurnMessage answered = answered(askedIn(T1, "q1", "c1", Interruption.TOOL_APPROVAL), InterruptionAnswer.reject("c1", "no"));

        TurnMessage again = answered.withInterruptionAnswer("a2", InterruptionAnswer.approve("c1"),
                Instant.parse("2026-12-01T10:00:01Z"), true);

        assertThat(again).isSameAs(answered);
        assertThat(again.interruptionAnswer()).contains(InterruptionAnswer.reject("c1", "no"));
        assertThat(again.interruptionAnswerId()).contains("a1");
        assertThat(again.interruptionAnsweredAt()).contains(Instant.parse("2026-12-01T10:00:00Z"));
        assertThat(again.interruptionTimedOut()).isFalse();
    }

    @Test
    void a_refusal_counts_for_the_same_call_later_in_the_turn_and_a_time_limits_rejection_does_not() {
        TurnMessage refused = answered(askedIn(T1, "q1", "c1", Interruption.TOOL_APPROVAL), InterruptionAnswer.reject("c1", "no"));
        TurnMessage unanswered = askedIn(T1, "q2", "c2", Interruption.TOOL_APPROVAL).withInterruptionAnswer("a2",
                InterruptionAnswer.reject("c2", "Nobody answered"), Instant.parse("2026-12-01T10:00:00Z"), true);
        ToolCall again = ToolCall.of("c3", "search", Map.of());

        assertThat(TurnHistory.refusalOf(List.of(user("A", T1), callsIn(T1, "c1"), refused), again))
                .contains(InterruptionAnswer.reject("c1", "no"));
        assertThat(TurnHistory.refusalOf(List.of(user("A", T1), callsIn(T1, "c2"), unanswered), again)).isEmpty();
    }

    @Test
    void no_model_reads_what_a_call_asked_somebody_outside() {
        List<TurnMessage> history = List.of(user("A", T1), callsIn(T1, "c1"), TurnMessage.dispatched("c1").inTurn(T1),
                answered(askedIn(T1, "q1", "c1", Interruption.TOOL_APPROVAL), InterruptionAnswer.approve("c1")),
                resultIn(T1, "c1", "ok"), TurnMessage.assistant("Done.").inTurn(T1));

        assertThat(TurnHistory.asModelReadsIt(history)).extracting(TurnMessage::type).containsExactly(
                TurnMessage.Type.USER, TurnMessage.Type.TOOL_CALL, TurnMessage.Type.TOOL_RESULT, TurnMessage.Type.ASSISTANT);
    }

    @Test
    void a_call_that_asks_again_after_its_answer_is_open_with_what_it_asked_last() {
        TurnMessage approval = answered(askedIn(T1, "q1", "c1", Interruption.TOOL_APPROVAL), InterruptionAnswer.approve("c1"));
        TurnMessage question = askedIn(T1, "q2", "c1", Interruption.USER_INPUT);
        List<TurnMessage> turn = List.of(user("A", T1), callsIn(T1, "c1"), approval, question);

        assertThat(TurnHistory.lastInterruption(turn, "c1")).contains(question);
        assertThat(TurnHistory.lastInterruption(turn, "c9")).isEmpty();
        assertThat(TurnHistory.openInterruptions(SessionId.of("s1"), turn)).singleElement()
                .extracting(Interruption::kind).isEqualTo(Interruption.USER_INPUT);
    }

    @Test
    void a_whole_history_reaches_the_model_as_it_was_but_for_the_dispatch_markers() {
        List<TurnMessage> history = List.of(user("A", T1), callsIn(T1, "c1", "c2"), TurnMessage.dispatched("c1"),
                resultIn(T1, "c2", "two"), resultIn(T1, "c1", "one"), TurnMessage.assistant("done"), user("B", T2));

        List<TurnMessage> read = TurnHistory.asModelReadsIt(history);

        assertThat(read).containsExactly(history.get(0), history.get(1), history.get(3), history.get(4),
                history.get(5), history.get(6));
        assertThat(TurnHistory.asModelReadsIt(read)).isEqualTo(read);
    }

    @Test
    void a_result_stored_turns_after_its_call_moves_up_to_it() {
        List<TurnMessage> history = List.of(user("A", T1), callsIn(T1, "old"), user("B", T2),
                TurnMessage.assistant("b"), resultIn(T1, "old", "late"), user("C", T3));

        assertThat(shape(TurnHistory.asModelReadsIt(history)))
                .containsExactly("user", "call old", "result old", "user", "assistant", "user");
    }

    @Test
    void a_call_without_result_in_the_middle_of_the_history_gets_one_in_its_turn_at_its_place() {
        List<TurnMessage> history = List.of(user("A", T1), callsIn(T1, "lost", "found"), resultIn(T1, "found", "ok"),
                user("B", T2), TurnMessage.assistant("b"), user("C", T3));

        List<TurnMessage> read = TurnHistory.asModelReadsIt(history);

        assertThat(shape(read)).containsExactly("user", "call lost,found", "result found", "none lost", "user",
                "assistant", "user");
        assertThat(read.get(3).turnId()).isEqualTo(T1);
        assertThat(read.get(3).toolName()).contains("search");
    }

    @Test
    void a_result_whose_call_was_cut_off_is_left_out() {
        // A summary covers the turn of the call; the result was stored at the end of the history.
        List<TurnMessage> history = List.of(user("B", T2), TurnMessage.assistant("b"),
                TurnMessage.toolResult("summarised", "search", TurnHistory.NO_RESULT, true).inTurn(T1), user("C", T3));

        assertThat(shape(TurnHistory.asModelReadsIt(history))).containsExactly("user", "assistant", "user");
    }

    @Test
    void a_history_healed_at_its_end_reads_as_one_never_torn() {
        // Calls closed by results appended before a later question, as the trial of an earlier fix stored them.
        List<TurnMessage> history = List.of(user("A", T1), callsIn(T1, "c1"), user("B", T2), TurnMessage.assistant("b"),
                TurnMessage.toolResult("c1", "search", TurnHistory.NO_RESULT, true).inTurn(T1), user("C", T3));

        List<TurnMessage> read = TurnHistory.asModelReadsIt(history);

        assertThat(shape(read)).containsExactly("user", "call c1", "none c1", "user", "assistant", "user");
        assertThat(read.get(2)).isSameAs(history.get(4));
    }

    @Test
    void a_result_answers_one_call_and_a_second_one_is_left_out() {
        List<TurnMessage> history = List.of(user("A", T1), callsIn(T1, "c1"), resultIn(T1, "c1", "one"),
                resultIn(T1, "c1", "again"));

        List<TurnMessage> read = TurnHistory.asModelReadsIt(history);

        assertThat(read).containsExactly(history.get(0), history.get(1), history.get(2));
    }

    // ── the turn rule ───────────────────────────────────────────────────────

    @Test
    void a_dangling_call_from_a_bygone_turn_stays_dead() {
        // user A → call without result (crashed turn) → user B: the new user
        // message closes the old chapter — the call must NOT resurface.
        List<TurnMessage> history = List.of(user("A"), toolCall("old", "search"), user("B"));

        List<TurnMessage> turn = TurnHistory.currentTurn(history);

        assertThat(runnable(turn)).isEmpty();
        assertThat(TurnHistory.allToolCallDone(turn)).isTrue();
    }

    @Test
    void closed_history_before_the_turn_is_invisible_to_the_reading() {
        List<TurnMessage> history = List.of(
                user("A"), toolCall("done", "search"), TurnMessage.dispatched("done"), toolResult("done"),
                TurnMessage.assistant("here you go"),
                user("B"), toolCall("fresh", "search"));

        List<TurnMessage> turn = TurnHistory.currentTurn(history);

        assertThat(runnable(turn)).containsExactly("fresh");
        assertThat(running(turn)).isEmpty();
    }

    @Test
    void a_user_message_of_the_open_turn_does_not_start_a_new_turn() {
        // The runtime inserts a user message within a turn (an attachment
        // shown again): the call before it is still this turn's to run.
        List<TurnMessage> history = List.of(
                user("A", TurnId.of("turn-1")), toolCall("c1", "show"), user("attachment again", TurnId.of("turn-1")));

        assertThat(runnable(TurnHistory.currentTurn(history))).containsExactly("c1");
    }

    @Test
    void a_user_message_of_another_turn_starts_a_new_turn() {
        List<TurnMessage> history = List.of(
                user("A", TurnId.of("turn-1")), toolCall("old", "search"), user("B", TurnId.of("turn-2")));

        assertThat(TurnHistory.currentTurn(history)).hasSize(1);
        assertThat(runnable(TurnHistory.currentTurn(history))).isEmpty();
    }

    @Test
    void a_history_without_a_user_message_is_one_turn() {
        List<TurnMessage> history = List.of(toolCall("c1", "search"));

        assertThat(TurnHistory.currentTurn(history)).isEqualTo(history);
    }
}
