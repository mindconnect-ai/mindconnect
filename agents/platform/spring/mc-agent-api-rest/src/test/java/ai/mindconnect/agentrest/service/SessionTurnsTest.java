package ai.mindconnect.agentrest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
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
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;
import ai.mindconnect.agent.session.port.in.TurnListener;

/** A session's turn is addressed by the session, an approval by its tool call. */
class SessionTurnsTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");
    private static final SessionId SUB_SESSION = SessionId.of("s1-operator");
    private static final TurnId SUB_TURN = TurnId.of("t2");

    private final TurnService turns = mock(TurnService.class);
    private final SessionTurns sessionTurns = new SessionTurns(runtimeWith(turns));

    @Test
    void an_approval_is_answered_in_the_session_under_its_tool_call_and_names_the_turn_that_took_it() {
        when(turns.answer(SESSION, List.of(InterruptionAnswer.approve("c1")), TurnListener.NOBODY))
                .thenReturn(new AnswerDelivery(List.of(SUB_TURN), List.of()));
        when(turns.answer(SESSION, List.of(InterruptionAnswer.approveForSession("c2")), TurnListener.NOBODY))
                .thenReturn(new AnswerDelivery(List.of(TURN), List.of()));
        when(turns.answer(SESSION, List.of(InterruptionAnswer.reject("c3", "")), TurnListener.NOBODY))
                .thenReturn(new AnswerDelivery(List.of(TURN), List.of()));

        assertThat(sessionTurns.answerApproval(SESSION, "c1", true, false)).contains(SUB_TURN);
        assertThat(sessionTurns.answerApproval(SESSION, "c2", true, true)).contains(TURN);
        assertThat(sessionTurns.answerApproval(SESSION, "c3", false, false)).contains(TURN);
    }

    @Test
    void a_card_nothing_waits_for_is_stale() {
        InterruptionAnswer late = InterruptionAnswer.approve("unknown");
        when(turns.answer(SESSION, List.of(late), TurnListener.NOBODY))
                .thenReturn(new AnswerDelivery(List.of(), List.of(late)));

        assertThat(sessionTurns.answerApproval(SESSION, "unknown", true, false)).isEmpty();
    }

    @Test
    void the_open_approvals_include_those_of_a_sub_session() {
        Interruption background = asked(SUB_TURN, SUB_SESSION, "b1");
        when(turns.openInterruptions(SESSION)).thenReturn(List.of(background));

        assertThat(sessionTurns.open(SESSION)).containsExactly(background);
    }

    @Test
    void a_session_without_a_running_turn_has_nothing_to_cancel() {
        when(turns.unfinishedTurn(SESSION)).thenReturn(Optional.empty());

        assertThat(sessionTurns.cancel(SESSION)).isFalse();
        assertThat(sessionTurns.open(SESSION)).isEmpty();
    }

    private static Interruption asked(TurnId turnId, SessionId sessionId, String callId) {
        return new Interruption(turnId, sessionId, Interruption.TOOL_APPROVAL,
                ToolCall.of(callId, "bash", Map.of()), Map.of());
    }

    private static PluginRegistry runtimeWith(TurnService turns) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(TurnService.class, () -> turns);
        registry.provide(SessionStore.class, () -> mock(SessionStore.class));
        registry.provide(SessionManagement.class, () -> mock(SessionManagement.class));
        registry.start();
        return registry;
    }
}
