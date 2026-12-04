package ai.mindconnect.agentrest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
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
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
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

    /** The routing of an answer is the port's own: its default method runs, the rest is stubbed. */
    private final TurnService turns = mock(TurnService.class, CALLS_REAL_METHODS);
    private final SessionTurns sessionTurns = new SessionTurns(runtimeWith(turns));

    @Test
    void an_approval_is_answered_on_the_interruption_of_its_tool_call() {
        when(turns.openInterruptions(SESSION)).thenReturn(List.of(asked(TURN, SESSION, "c1")));
        when(turns.unfinishedTurn(SESSION)).thenReturn(Optional.of(waitingFor("c1")));

        assertThat(sessionTurns.answerApproval(SESSION, "c1", true, false)).contains(TURN);

        verify(turns).resume(TURN, List.of(InterruptionAnswer.approve("c1")), TurnListener.NOBODY);
    }

    @Test
    void a_card_nothing_waits_for_is_stale() {
        when(turns.openInterruptions(SESSION)).thenReturn(List.of(asked(TURN, SESSION, "c1")));

        assertThat(sessionTurns.answerApproval(SESSION, "unknown", true, false)).isEmpty();

        verify(turns, never()).resume(any(), any(), any());
    }

    @Test
    void the_open_approvals_include_those_of_a_sub_session() {
        Interruption background = asked(SUB_TURN, SUB_SESSION, "b1");
        when(turns.openInterruptions(SESSION)).thenReturn(List.of(background));

        assertThat(sessionTurns.open(SESSION)).containsExactly(background);
    }

    @Test
    void an_approval_a_background_sub_agent_asks_for_resumes_the_sub_sessions_turn() {
        when(turns.openInterruptions(SESSION)).thenReturn(List.of(asked(SUB_TURN, SUB_SESSION, "b1")));
        when(turns.unfinishedTurn(SESSION)).thenReturn(Optional.empty());

        assertThat(sessionTurns.answerApproval(SESSION, "b1", false, false)).contains(SUB_TURN);

        verify(turns).resume(SUB_TURN, List.of(InterruptionAnswer.reject("b1", "")), TurnListener.NOBODY);
    }

    @Test
    void a_background_sub_agents_approval_names_its_turn_though_the_sessions_own_turn_waits_for_another() {
        when(turns.openInterruptions(SESSION))
                .thenReturn(List.of(asked(TURN, SESSION, "c1"), asked(SUB_TURN, SUB_SESSION, "b1")));
        when(turns.unfinishedTurn(SESSION)).thenReturn(Optional.of(waitingFor("c1")));

        assertThat(sessionTurns.answerApproval(SESSION, "b1", true, true)).contains(SUB_TURN);

        verify(turns).resume(SUB_TURN, List.of(InterruptionAnswer.approveForSession("b1")), TurnListener.NOBODY);
    }

    @Test
    void an_approval_of_a_sub_agent_the_sessions_turn_waits_for_goes_through_that_turn_which_the_caller_follows() {
        Interruption handedUp = asked(SUB_TURN, SUB_SESSION, "f1");
        when(turns.openInterruptions(SESSION)).thenReturn(List.of(handedUp));
        when(turns.unfinishedTurn(SESSION)).thenReturn(Optional.of(new Turn(TURN, Optional.empty(), SESSION, null,
                TurnStatus.INTERRUPTED, List.of(handedUp), Optional.empty(), Optional.empty())));

        assertThat(sessionTurns.answerApproval(SESSION, "f1", true, false)).contains(TURN);

        verify(turns).resume(TURN, List.of(InterruptionAnswer.approve("f1")), TurnListener.NOBODY);
    }

    @Test
    void a_session_without_a_running_turn_has_nothing_to_cancel() {
        when(turns.unfinishedTurn(SESSION)).thenReturn(Optional.empty());

        assertThat(sessionTurns.cancel(SESSION)).isFalse();
        assertThat(sessionTurns.open(SESSION)).isEmpty();
    }

    private static Turn waitingFor(String callId) {
        return new Turn(TURN, Optional.empty(), SESSION, null, TurnStatus.INTERRUPTED, List.of(asked(TURN, SESSION, callId)), Optional.empty(), Optional.empty());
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
