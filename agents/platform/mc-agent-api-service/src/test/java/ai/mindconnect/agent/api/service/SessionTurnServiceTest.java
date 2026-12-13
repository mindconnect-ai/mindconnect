package ai.mindconnect.agent.api.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered.Reason;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

/** A session's turn is addressed by the session, what a tool call asks by that call. */
class SessionTurnServiceTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");
    private static final SessionId SUB_SESSION = SessionId.of("s1-operator");
    private static final TurnId SUB_TURN = TurnId.of("t2");

    private final TurnService turns = mock(TurnService.class);
    private final SessionManagement management = mock(SessionManagement.class);
    private final SessionTurnService sessionTurnService = new SessionTurnService(runtimeWith(turns, management));

    @Test
    void an_answer_is_given_in_the_session_under_its_tool_call_and_names_the_turns_that_took_it() {
        when(turns.submitResume(SESSION, List.of(InterruptionAnswer.approve("c1"))))
                .thenReturn(new AnswerDelivery(List.of(SUB_TURN), List.of()));
        when(turns.submitResume(SESSION, List.of(InterruptionAnswer.approveForSession("c2"))))
                .thenReturn(new AnswerDelivery(List.of(TURN, SUB_TURN), List.of()));
        when(turns.submitResume(SESSION, List.of(InterruptionAnswer.text("q1", "Berlin"))))
                .thenReturn(new AnswerDelivery(List.of(TURN), List.of()));

        assertThat(sessionTurnService.submitResume(SESSION, InterruptionAnswer.approve("c1")))
                .isEqualTo(new AnswerDelivery(List.of(SUB_TURN), List.of()));
        assertThat(sessionTurnService.submitResume(SESSION, InterruptionAnswer.approveForSession("c2")))
                .isEqualTo(new AnswerDelivery(List.of(TURN, SUB_TURN), List.of()));
        assertThat(sessionTurnService.submitResume(SESSION, InterruptionAnswer.text("q1", "Berlin")))
                .isEqualTo(new AnswerDelivery(List.of(TURN), List.of()));
    }

    @Test
    void an_answer_nothing_waits_for_finds_nothing_open() {
        InterruptionAnswer late = InterruptionAnswer.approve("unknown");
        when(turns.submitResume(SESSION, List.of(late)))
                .thenReturn(new AnswerDelivery(List.of(), List.of(new NotDelivered(late, Reason.NOT_WAITING))));

        assertThat(sessionTurnService.submitResume(SESSION, late))
                .isEqualTo(new AnswerDelivery(List.of(), List.of(new NotDelivered(late, Reason.NOT_WAITING))));
    }

    @Test
    void an_answer_of_the_wrong_kind_is_a_conflict_said_by_the_delivery_alone() {
        InterruptionAnswer words = InterruptionAnswer.text("b1", "go ahead");
        when(turns.submitResume(SESSION, List.of(words)))
                .thenReturn(new AnswerDelivery(List.of(), List.of(new NotDelivered(words, Reason.WRONG_KIND))));

        assertThatThrownBy(() -> sessionTurnService.submitResume(SESSION, words))
                .isInstanceOfSatisfying(ConflictException.class,
                        conflict -> assertThat(conflict.code()).isEqualTo(ApiError.Code.WRONG_KIND));
        verify(turns, never()).getOpenInterruptions(SESSION);
    }

    @Test
    void the_open_interruptions_include_those_of_a_sub_session() {
        Interruption background = asked(SUB_TURN, SUB_SESSION, "b1");
        when(turns.getOpenInterruptions(SESSION)).thenReturn(List.of(background));

        assertThat(sessionTurnService.getOpenInterruptions(SESSION)).containsExactly(background);
    }

    @Test
    void a_session_without_a_running_turn_has_nothing_to_cancel() {
        when(turns.findUnfinishedTurn(SESSION)).thenReturn(Optional.empty());

        assertThat(sessionTurnService.cancel(SESSION)).isFalse();
        assertThat(sessionTurnService.getOpenInterruptions(SESSION)).isEmpty();
    }

    @Test
    void a_message_is_said_into_the_sessions_running_turn_and_comes_back_when_none_runs() {
        List<ai.mindconnect.agent.loop.domain.ContentPart> said =
                List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text("Shorter."));
        ai.mindconnect.agent.session.domain.Turn running = mock(ai.mindconnect.agent.session.domain.Turn.class);
        when(running.id()).thenReturn(TURN);
        when(turns.findUnfinishedTurn(SESSION)).thenReturn(Optional.of(running), Optional.empty());
        when(turns.steer(TURN, said)).thenReturn(ai.mindconnect.agent.session.domain.Steering.ACCEPTED);

        assertThat(sessionTurnService.steer(SESSION, said)).isEqualTo(ai.mindconnect.agent.session.domain.Steering.ACCEPTED);
        assertThat(sessionTurnService.steer(SESSION, said))
                .isEqualTo(ai.mindconnect.agent.session.domain.Steering.TURN_NOT_RUNNING);
    }

    @Test
    void a_request_is_submitted_with_its_metadata() {
        TurnRequest request = TurnRequest.text(SESSION, "Hello").withMetadata("inputMode", "voice");
        when(turns.submit(request, TurnListener.NOBODY)).thenReturn(TURN);

        assertThat(sessionTurnService.submit(request, TurnListener.NOBODY))
                .isEqualTo(TURN);
    }

    private static Interruption asked(TurnId turnId, SessionId sessionId, String callId) {
        return new Interruption(turnId, sessionId, Interruption.TOOL_APPROVAL,
                ToolCall.of(callId, "bash", Map.of()), Map.of(), null, null);
    }

    private static PluginRegistry runtimeWith(TurnService turns, SessionManagement management) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(TurnService.class, () -> turns);
        registry.provide(SessionStore.class, () -> mock(SessionStore.class));
        registry.provide(SessionManagement.class, () -> management);
        registry.start();
        return registry;
    }
}
