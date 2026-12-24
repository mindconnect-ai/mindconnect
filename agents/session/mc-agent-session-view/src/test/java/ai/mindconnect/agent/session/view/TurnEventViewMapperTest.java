package ai.mindconnect.agent.session.view;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.view.TurnEventView.InterruptionResolved.Resolution;
import ai.mindconnect.agent.session.domain.TurnStatus;

class TurnEventViewMapperTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final SessionId CHILD = SessionId.of("child");
    private static final TurnId TURN = TurnId.of("t1");
    private static final TurnId SUB_TURN = TurnId.of("t2");
    private static final String SUB_TASK =
            UUID.nameUUIDFromBytes("t2".getBytes(StandardCharsets.UTF_8)).toString();

    private static final Optional<Duration> RAN = Optional.of(Duration.ofMillis(12));

    private final TurnEventViewMapper mapper = new TurnEventViewMapper(TURN);

    @Test
    void what_the_model_says_and_does_in_the_own_turn_is_shown_as_it_is() {
        assertThat(view(own(new TurnStreamEvent.AskingLlm()))).contains(new TurnEventView.AskingLlm());
        assertThat(mapper.view(new TurnDelta(TurnDelta.Kind.TEXT, SESSION, TURN, Optional.empty(), "Hi")))
                .isEqualTo(new TurnEventView.TextDelta("Hi"));
        assertThat(mapper.view(new TurnDelta(TurnDelta.Kind.THINKING, SESSION, TURN, Optional.empty(), "hm")))
                .isEqualTo(new TurnEventView.Thinking("hm"));
        assertThat(view(own(new TurnStreamEvent.ToolCallStarted("c1", "bash", Map.of("command", "ls")))))
                .contains(new TurnEventView.ToolCallStarted("c1", "bash", Map.of("command", "ls")));
        assertThat(view(own(new TurnStreamEvent.ToolCallResult("c1", "bash", "a.txt", RAN))))
                .contains(new TurnEventView.ToolCallResult("c1", "bash", "a.txt", RAN));
        assertThat(view(own(new TurnStreamEvent.ToolCallFailed("c1", "bash", "boom", Optional.empty()))))
                .contains(new TurnEventView.ToolCallFailed("c1", "bash", "boom", Optional.empty()));
    }

    @Test
    void the_end_the_cost_and_a_steering_message_of_the_own_turn_are_shown() {
        assertThat(view(own(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "ok", Optional.empty(), Optional.empty()))))
                .contains(new TurnEventView.Done(TurnStatus.COMPLETED, "ok", Optional.empty(), Optional.empty()));
        assertThat(view(own(new TurnStreamEvent.TurnUsage(10, 20, 0, 0)))).contains(new TurnEventView.TurnUsage(10, 20));
        assertThat(view(own(new SessionStreamEvent.Steered("m1", "Skip vendor C."))))
                .contains(new TurnEventView.Steered("m1", "Skip vendor C."));
    }

    @Test
    void every_call_of_a_request_for_several_is_told_as_started_under_its_own_id() {
        List<TurnStreamEvent> told = TurnStreamEvent.toolEventsOf(TurnMessage.toolCalls(
                List.of(ToolCall.of("c1", "bash", Map.of()), ToolCall.of("c2", "bash", Map.of()))));

        assertThat(told).extracting(event -> view(own(event)).orElseThrow()).containsExactly(
                new TurnEventView.ToolCallStarted("c1", "bash", Map.of()),
                new TurnEventView.ToolCallStarted("c2", "bash", Map.of()));
    }

    @Test
    void a_result_is_told_with_the_time_its_stored_message_says_the_call_ran() {
        TurnMessage stored = TurnMessage.toolResult("c1", "bash", "a.txt", false).withDuration(RAN.orElseThrow());

        assertThat(TurnStreamEvent.toolEventsOf(stored)).extracting(event -> view(own(event)).orElseThrow())
                .containsExactly(new TurnEventView.ToolCallResult("c1", "bash", "a.txt", RAN));
    }

    @Test
    void what_a_sub_agent_does_is_wrapped_under_the_task_its_turn_runs_as() {
        assertThat(view(sub(new TurnStreamEvent.AskingLlm())))
                .contains(new TurnEventView.SubAgentEvent(SUB_TASK, new TurnEventView.AskingLlm()));
        assertThat(mapper.view(new TurnDelta(TurnDelta.Kind.THINKING, CHILD, SUB_TURN, Optional.of(TURN), "hm")))
                .isEqualTo(new TurnEventView.SubAgentEvent(SUB_TASK, new TurnEventView.Thinking("hm")));
        assertThat(view(sub(new TurnStreamEvent.ToolCallResult("c1", "grep", "Main.java", Optional.empty()))))
                .contains(new TurnEventView.SubAgentEvent(SUB_TASK,
                        new TurnEventView.ToolCallResult("c1", "grep", "Main.java", Optional.empty())));
    }

    @Test
    void a_sub_agent_starts_and_ends_under_its_task_with_its_own_session() {
        assertThat(view(sub(new SessionStreamEvent.SubAgentStarted("explorer", Optional.of("this project")))))
                .contains(new TurnEventView.SubAgentStarted(SUB_TASK, "explorer", CHILD));
        assertThat(view(sub(new SessionStreamEvent.SubAgentDone("explorer", TurnStatus.COMPLETED, "found", null))))
                .contains(new TurnEventView.SubAgentDone(SUB_TASK, "explorer", CHILD, TurnStatus.COMPLETED, "found", null));
    }

    @Test
    void the_own_turn_is_no_sub_agent_of_itself() {
        assertThat(view(own(new SessionStreamEvent.SubAgentStarted("explorer", Optional.empty())))).isEmpty();
        assertThat(view(own(new SessionStreamEvent.SubAgentDone("explorer", TurnStatus.COMPLETED, "found", null)))).isEmpty();
    }

    @Test
    void the_end_the_cost_and_steering_of_a_sub_agent_are_not_shown() {
        assertThat(view(sub(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "ok", Optional.empty(), Optional.empty())))).isEmpty();
        assertThat(view(sub(new TurnStreamEvent.TurnUsage(1, 2, 0, 0)))).isEmpty();
        assertThat(view(sub(new SessionStreamEvent.Steered("m1", "Skip.")))).isEmpty();
    }

    @Test
    void a_question_of_any_kind_is_shown_from_its_message_with_what_it_asks() {
        TurnMessage approval = TurnMessage.interruption(ToolCall.of("b1", "bash", Map.of("command", "ls")),
                Interruption.TOOL_APPROVAL,
                Map.of(Interruption.ARGUMENTS, Map.of("command", "ls"), Interruption.FOR_SESSION, true)).inTurn(TURN);
        TurnMessage question = TurnMessage.interruption(ToolCall.of("q1", "ask_user", Map.of()), Interruption.USER_INPUT,
                Map.of(Interruption.QUESTION, "Which city?")).inTurn(TURN);

        assertThat(view(own(new TurnStreamEvent.MessageWritten(approval))))
                .contains(new TurnEventView.InterruptionRequested(new Interruption(TURN, SESSION,
                        Interruption.TOOL_APPROVAL, ToolCall.of("b1", "bash", Map.of("command", "ls")),
                        Map.of(Interruption.ARGUMENTS, Map.of("command", "ls"), Interruption.FOR_SESSION, true), null, null)));
        assertThat(view(own(new TurnStreamEvent.MessageWritten(question))))
                .contains(asked(TURN, SESSION, Interruption.USER_INPUT, "q1", "ask_user",
                        Map.of(Interruption.QUESTION, "Which city?")));
    }

    @Test
    void a_question_carries_its_call_with_the_arguments_as_the_open_interruptions_list_it() {
        TurnMessage approval = TurnMessage.interruption(ToolCall.of("b1", "bash", Map.of("command", "ls")),
                Interruption.TOOL_APPROVAL, Map.of()).inTurn(TURN);

        assertThat(view(own(new TurnStreamEvent.MessageWritten(approval)))).get()
                .isInstanceOfSatisfying(TurnEventView.InterruptionRequested.class, asked ->
                        assertThat(asked.interruption().call()).isEqualTo(ToolCall.of("b1", "bash", Map.of("command", "ls"))));
    }

    @Test
    void a_question_a_sub_agent_asks_stands_with_the_turn_and_names_the_session_and_turn_that_wait() {
        TurnMessage question = TurnMessage.interruption(ToolCall.of("q1", "ask_user", Map.of()), Interruption.USER_INPUT,
                Map.of(Interruption.QUESTION, "Which city?")).inTurn(SUB_TURN);

        assertThat(view(sub(new TurnStreamEvent.MessageWritten(question))))
                .contains(asked(SUB_TURN, CHILD, Interruption.USER_INPUT, "q1", "ask_user",
                        Map.of(Interruption.QUESTION, "Which city?")));
    }

    @Test
    void a_question_told_again_with_its_answer_is_shown_as_resolved_and_says_how() {
        TurnMessage approval = TurnMessage.interruption(ToolCall.of("b1", "bash", Map.of()), Interruption.TOOL_APPROVAL, Map.of()).inTurn(TURN);
        TurnMessage question = TurnMessage.interruption(ToolCall.of("q1", "ask_user", Map.of()), Interruption.USER_INPUT, Map.of()).inTurn(SUB_TURN);

        assertThat(view(own(written(approval, InterruptionAnswer.approve("b1"), false))))
                .contains(new TurnEventView.InterruptionResolved("b1", Interruption.TOOL_APPROVAL, Resolution.APPROVED));
        assertThat(view(own(written(approval, InterruptionAnswer.reject("b1", "no"), false))))
                .contains(new TurnEventView.InterruptionResolved("b1", Interruption.TOOL_APPROVAL, Resolution.REJECTED));
        assertThat(view(own(written(approval, InterruptionAnswer.reject("b1", null), true))))
                .contains(new TurnEventView.InterruptionResolved("b1", Interruption.TOOL_APPROVAL, Resolution.TIMED_OUT));
        assertThat(view(sub(written(question, InterruptionAnswer.text("q1", "Berlin"), false))))
                .contains(new TurnEventView.InterruptionResolved("q1", Interruption.USER_INPUT, Resolution.ANSWERED));
    }

    @Test
    void a_turn_that_breaks_off_ends_with_a_view_of_how_so_a_client_of_the_session_learns_it_is_over() {
        assertThat(view(own(new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.OTHER, "broken")))))
                .contains(new TurnEventView.Failed("broken"));
        assertThat(view(own(new SessionStreamEvent.Cancelled("cancelled")))).contains(new TurnEventView.Cancelled());
    }

    @Test
    void what_a_client_does_not_show_has_no_view() {
        assertThat(view(own(new SessionStreamEvent.Waiting()))).isEmpty();
        assertThat(view(own(new SessionStreamEvent.Resumed()))).isEmpty();
        assertThat(view(sub(new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.OTHER, "broken"))))).isEmpty();
        assertThat(view(sub(new SessionStreamEvent.Cancelled("cancelled")))).isEmpty();
        // A question is shown from its message; the events that tell of it beside are passed by.
        assertThat(view(own(new TurnInterruptionEvent.InputRequested("q1", "user_input", "ask_user", Map.of()))))
                .isEmpty();
        assertThat(view(own(new TurnInterruptionEvent.ApprovalRequested("b1", "bash", Map.of(), SESSION, TURN, true))))
                .isEmpty();
        assertThat(view(own(new SessionStreamEvent.ApprovalResolved("b1", SESSION, TURN,
                SessionStreamEvent.ApprovalResolved.Resolution.APPROVED)))).isEmpty();
        assertThat(view(own(new TurnStreamEvent.MessageWritten(TurnMessage.assistant("Hi").inTurn(TURN))))).isEmpty();
    }

    @Test
    void an_event_of_a_plugins_kind_is_passed_on_with_its_details_under_its_task_when_a_sub_agent_tells_it() {
        Map<String, Object> details = Map.of("reviewer", "critic");

        assertThat(view(new TurnEvent("review.started", SESSION, Optional.of(TURN), Optional.empty(), details)))
                .contains(new TurnEventView.PluginEvent("review.started", details));
        assertThat(view(new TurnEvent("review.started", SESSION, Optional.of(TurnId.of("sub-turn")), Optional.empty(),
                details))).get().isInstanceOfSatisfying(TurnEventView.SubAgentEvent.class,
                        wrapped -> assertThat(wrapped.inner())
                                .isEqualTo(new TurnEventView.PluginEvent("review.started", details)));
    }

    private Optional<TurnEventView> view(TurnEvent event) {
        return mapper.view(event);
    }

    /** The question told again once it has its answer. */
    private static TurnStreamEvent.MessageWritten written(TurnMessage question, InterruptionAnswer answer, boolean timedOut) {
        return new TurnStreamEvent.MessageWritten(question.withInterruptionAnswer("a1", answer, Instant.EPOCH, timedOut));
    }

    private static TurnEvent own(StreamEvent event) {
        return TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(), event);
    }

    private static TurnEvent sub(StreamEvent event) {
        return TurnEvent.of(CHILD, Optional.of(SUB_TURN), Optional.of(TURN), event);
    }

    private static TurnEventView.InterruptionRequested asked(TurnId turn, SessionId session, String kind, String callId,
                                                            String toolName, Map<String, Object> details) {
        return new TurnEventView.InterruptionRequested(new Interruption(turn, session, kind,
                ai.mindconnect.agent.loop.domain.ToolCall.of(callId, toolName, Map.of()), details, null, null));
    }
}
