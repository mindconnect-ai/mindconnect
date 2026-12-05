package ai.mindconnect.agentrest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered.Reason;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agentrest.dto.AnswerDeliveryJson;
import ai.mindconnect.agentrest.dto.ConflictJson;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

/** A session's turn is addressed by the session, what a tool call asks by that call. */
class SessionTurnsTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");
    private static final SessionId SUB_SESSION = SessionId.of("s1-operator");
    private static final TurnId SUB_TURN = TurnId.of("t2");

    private final TurnService turns = mock(TurnService.class);
    private final SessionManagement management = mock(SessionManagement.class);
    private final SessionTurns sessionTurns = new SessionTurns(runtimeWith(turns, management));

    @Test
    void an_answer_is_given_in_the_session_under_its_tool_call_and_names_the_turns_that_took_it() {
        when(turns.submitResume(SESSION, List.of(InterruptionAnswer.approve("c1"))))
                .thenReturn(new AnswerDelivery(List.of(SUB_TURN), List.of()));
        when(turns.submitResume(SESSION, List.of(InterruptionAnswer.approveForSession("c2"))))
                .thenReturn(new AnswerDelivery(List.of(TURN, SUB_TURN), List.of()));
        when(turns.submitResume(SESSION, List.of(InterruptionAnswer.text("q1", "Berlin"))))
                .thenReturn(new AnswerDelivery(List.of(TURN), List.of()));

        assertThat(sessionTurns.submitResume(SESSION, InterruptionAnswer.approve("c1")))
                .isEqualTo(new AnswerDeliveryJson(true, List.of("t2")));
        assertThat(sessionTurns.submitResume(SESSION, InterruptionAnswer.approveForSession("c2")))
                .isEqualTo(new AnswerDeliveryJson(true, List.of("t1", "t2")));
        assertThat(sessionTurns.submitResume(SESSION, InterruptionAnswer.text("q1", "Berlin")))
                .isEqualTo(new AnswerDeliveryJson(true, List.of("t1")));
    }

    @Test
    void an_answer_nothing_waits_for_finds_nothing_open() {
        InterruptionAnswer late = InterruptionAnswer.approve("unknown");
        when(turns.submitResume(SESSION, List.of(late)))
                .thenReturn(new AnswerDelivery(List.of(), List.of(new NotDelivered(late, Reason.NOT_WAITING))));

        assertThat(sessionTurns.submitResume(SESSION, late))
                .isEqualTo(AnswerDeliveryJson.notDelivered());
    }

    @Test
    void an_answer_of_the_wrong_kind_is_a_conflict_said_by_the_delivery_alone() {
        InterruptionAnswer words = InterruptionAnswer.text("b1", "go ahead");
        when(turns.submitResume(SESSION, List.of(words)))
                .thenReturn(new AnswerDelivery(List.of(), List.of(new NotDelivered(words, Reason.WRONG_KIND))));

        assertThatThrownBy(() -> sessionTurns.submitResume(SESSION, words))
                .isInstanceOfSatisfying(ConflictException.class,
                        conflict -> assertThat(conflict.code()).isEqualTo(ConflictJson.Code.WRONG_KIND));
        verify(turns, never()).getOpenInterruptions(SESSION);
    }

    @Test
    void a_question_was_asked_when_its_message_was_kept_in_the_session_of_its_call() {
        Instant first = Instant.parse("2026-01-01T10:00:00Z");
        Instant second = Instant.parse("2026-01-01T10:05:00Z");
        when(management.getMessages(SUB_SESSION)).thenReturn(List.of(
                kept(1, first, TurnMessage.interruption("b1", "bash", Interruption.TOOL_APPROVAL, Map.of())),
                kept(2, second, TurnMessage.interruption("b1", "bash", Interruption.USER_INPUT, Map.of())),
                kept(3, second.plusSeconds(1), TurnMessage.interruption("b2", "bash", Interruption.TOOL_APPROVAL, Map.of()))));

        assertThat(sessionTurns.requestedAt(asked(SUB_TURN, SUB_SESSION, "b1"))).as("what the call asked last").contains(second);
        assertThat(sessionTurns.requestedAt(asked(SUB_TURN, SUB_SESSION, "b9"))).isEmpty();
    }

    @Test
    void the_open_interruptions_include_those_of_a_sub_session() {
        Interruption background = asked(SUB_TURN, SUB_SESSION, "b1");
        when(turns.getOpenInterruptions(SESSION)).thenReturn(List.of(background));

        assertThat(sessionTurns.open(SESSION)).containsExactly(background);
    }

    @Test
    void a_session_without_a_running_turn_has_nothing_to_cancel() {
        when(turns.findUnfinishedTurn(SESSION)).thenReturn(Optional.empty());

        assertThat(sessionTurns.cancel(SESSION)).isFalse();
        assertThat(sessionTurns.open(SESSION)).isEmpty();
    }

    private static Interruption asked(TurnId turnId, SessionId sessionId, String callId) {
        return new Interruption(turnId, sessionId, Interruption.TOOL_APPROVAL,
                ToolCall.of(callId, "bash", Map.of()), Map.of(), null);
    }

    private static ManagedMessage kept(long sequence, Instant at, TurnMessage message) {
        return new ManagedMessage("m" + sequence, sequence, at, message, OptionalLong.empty(), OptionalInt.empty());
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
