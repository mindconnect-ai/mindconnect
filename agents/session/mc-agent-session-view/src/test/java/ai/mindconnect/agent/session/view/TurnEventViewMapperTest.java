package ai.mindconnect.agent.session.view;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent.ApprovalResolved.Resolution;
import ai.mindconnect.agent.session.domain.TurnStatus;

class TurnEventViewMapperTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final SessionId CHILD = SessionId.of("child");
    private static final TurnId TURN = TurnId.of("t1");
    private static final TurnId SUB_TURN = TurnId.of("t2");
    private static final String SUB_TASK =
            UUID.nameUUIDFromBytes("t2".getBytes(StandardCharsets.UTF_8)).toString();

    private final TurnEventViewMapper mapper = new TurnEventViewMapper(TURN);

    @Test
    void what_the_model_says_and_does_in_the_own_turn_is_shown_as_it_is() {
        assertThat(view(own(new TurnStreamEvent.AskingLlm()))).contains(new TurnEventView.AskingLlm());
        assertThat(mapper.view(new TurnDelta(TurnDelta.Kind.TEXT, SESSION, TURN, Optional.empty(), "Hi")))
                .isEqualTo(new TurnEventView.TextDelta("Hi"));
        assertThat(mapper.view(new TurnDelta(TurnDelta.Kind.THINKING, SESSION, TURN, Optional.empty(), "hm")))
                .isEqualTo(new TurnEventView.Thinking("hm"));
        assertThat(view(own(new TurnStreamEvent.ToolCallStarted("c1", "bash", Map.of("command", "ls"), 0))))
                .contains(new TurnEventView.ToolCallStarted("bash", Map.of("command", "ls")));
        assertThat(view(own(new TurnStreamEvent.ToolCallResult("c1", "bash", "a.txt"))))
                .contains(new TurnEventView.ToolCallResult("bash", "a.txt"));
        assertThat(view(own(new TurnStreamEvent.ToolCallFailed("c1", "bash", "boom"))))
                .contains(new TurnEventView.ToolCallFailed("bash", "boom"));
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
    void a_request_for_several_tool_calls_announces_only_the_first() {
        assertThat(view(own(new TurnStreamEvent.ToolCallStarted("c2", "read", Map.of(), 1)))).isEmpty();
        assertThat(view(sub(new TurnStreamEvent.ToolCallStarted("c2", "read", Map.of(), 1)))).isEmpty();
    }

    @Test
    void what_a_sub_agent_does_is_wrapped_under_the_task_its_turn_runs_as() {
        assertThat(view(sub(new TurnStreamEvent.AskingLlm())))
                .contains(new TurnEventView.SubAgentEvent(SUB_TASK, new TurnEventView.AskingLlm()));
        assertThat(mapper.view(new TurnDelta(TurnDelta.Kind.THINKING, CHILD, SUB_TURN, Optional.of(TURN), "hm")))
                .isEqualTo(new TurnEventView.SubAgentEvent(SUB_TASK, new TurnEventView.Thinking("hm")));
        assertThat(view(sub(new TurnStreamEvent.ToolCallResult("c1", "grep", "Main.java"))))
                .contains(new TurnEventView.SubAgentEvent(SUB_TASK,
                        new TurnEventView.ToolCallResult("grep", "Main.java")));
    }

    @Test
    void a_sub_agent_starts_and_ends_under_its_task_with_its_own_session() {
        assertThat(view(sub(new SessionStreamEvent.SubAgentStarted("explorer", Optional.of("this project")))))
                .contains(new TurnEventView.SubAgentStarted(SUB_TASK, "explorer", CHILD));
        assertThat(view(sub(new SessionStreamEvent.SubAgentDone("explorer", "found"))))
                .contains(new TurnEventView.SubAgentDone(SUB_TASK, "explorer", CHILD, "found"));
    }

    @Test
    void the_own_turn_is_no_sub_agent_of_itself() {
        assertThat(view(own(new SessionStreamEvent.SubAgentStarted("explorer", Optional.empty())))).isEmpty();
        assertThat(view(own(new SessionStreamEvent.SubAgentDone("explorer", "found")))).isEmpty();
    }

    @Test
    void the_end_the_cost_and_steering_of_a_sub_agent_are_not_shown() {
        assertThat(view(sub(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "ok", Optional.empty(), Optional.empty())))).isEmpty();
        assertThat(view(sub(new TurnStreamEvent.TurnUsage(1, 2, 0, 0)))).isEmpty();
        assertThat(view(sub(new SessionStreamEvent.Steered("m1", "Skip.")))).isEmpty();
    }

    @Test
    void an_approval_a_sub_agent_asks_for_stands_with_the_turn_and_names_the_turn_that_waits() {
        assertThat(view(sub(new TurnInterruptionEvent.ApprovalRequested("b1", "bash", Map.of(), SessionId.of("child"), TurnId.of("t2"), true))))
                .contains(new TurnEventView.ApprovalRequested("b1", "bash", Map.of(), "child", "t2", true));
    }

    @Test
    void an_approval_without_an_origin_names_the_session_of_its_event() {
        assertThat(view(own(new TurnInterruptionEvent.ApprovalRequested("b1", "bash", Map.of(), null, TurnId.of("t1"), true))))
                .contains(new TurnEventView.ApprovalRequested("b1", "bash", Map.of(), "s1", "t1", true));
        assertThat(view(sub(new SessionStreamEvent.ApprovalResolved("b1", null, TurnId.of("t2"), Resolution.TIMED_OUT))))
                .contains(new TurnEventView.ApprovalResolved("b1", "child", "t2", Resolution.TIMED_OUT));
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
        assertThat(view(own(new TurnInterruptionEvent.InputRequested("q1", "question", "ask_user", Map.of()))))
                .isEmpty();
        assertThat(view(new TurnEvent("review.started", SESSION, Optional.of(TURN), Optional.empty(), Map.of()))).isEmpty();
    }

    private Optional<TurnEventView> view(TurnEvent event) {
        return mapper.view(event);
    }

    private static TurnEvent own(StreamEvent event) {
        return TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(), event);
    }

    private static TurnEvent sub(StreamEvent event) {
        return TurnEvent.of(CHILD, Optional.of(SUB_TURN), Optional.of(TURN), event);
    }
}
