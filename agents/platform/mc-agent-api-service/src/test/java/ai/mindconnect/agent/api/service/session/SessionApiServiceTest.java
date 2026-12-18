package ai.mindconnect.agent.api.service.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.api.service.SessionFixture;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * A session starts only on an agent the runtime shows, and an answer to what a turn waits for comes back as the
 * runtime delivered it, one of the wrong kind as a conflict that names what the call asks for.
 */
class SessionApiServiceTest {

    private final SessionFixture sessions = new SessionFixture();
    private final TurnService turnService = mock(TurnService.class);
    private final RunningTurnApiService running = new RunningTurnApiService(sessions.runtime());

    SessionApiServiceTest() {
        when(sessions.runtime().turnService()).thenReturn(turnService);
    }

    @Test
    void an_agent_that_does_not_exist_is_refused_and_no_session_is_opened() {
        AgentManagement agents = mock(AgentManagement.class);
        when(agents.findAgentById(AgentId.of("unknown"))).thenReturn(Optional.empty());
        when(sessions.runtime().agentManagement()).thenReturn(agents);
        SessionApiService service = new SessionApiService(sessions.runtime(), null);

        assertThatThrownBy(() -> service.startSession(new StartSessionRequest("unknown", null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(sessions.runtime(), never()).openSession(any(SessionSpec.class));
    }

    @Test
    void an_answer_that_was_taken_or_reached_nothing_comes_back_as_it_was_delivered() {
        ManagedSession session = sessions.open("alice", null);
        AnswerDelivery taken = new AnswerDelivery(List.of(TurnId.of("t1")), List.of());
        AnswerDelivery late = new AnswerDelivery(List.of(), List.of(new NotDelivered(InterruptionAnswer.approve("c1"),
                NotDelivered.Reason.NOT_WAITING)));
        when(turnService.submitResume(any(SessionId.class), any())).thenReturn(taken, late);

        assertThat(running.answerInterruption(session.id(), "c1", new AnswerInterruptionRequest(true, null, null))).isEqualTo(taken);
        assertThat(running.answerInterruption(session.id(), "c1", new AnswerInterruptionRequest(true, null, null))).isEqualTo(late);
    }

    @Test
    void an_answer_of_the_wrong_kind_is_a_conflict_that_names_what_the_call_asks_for() {
        ManagedSession session = sessions.open("alice", null);
        InterruptionAnswer words = InterruptionAnswer.text("b1", "go ahead");
        when(turnService.submitResume(any(SessionId.class), any())).thenReturn(new AnswerDelivery(List.of(),
                List.of(new NotDelivered(words, NotDelivered.Reason.WRONG_KIND))));

        assertThatThrownBy(() -> running.answerInterruption(session.id(), "b1", new AnswerInterruptionRequest(null, null, "go ahead")))
                .isInstanceOfSatisfying(ConflictException.class,
                        conflict -> assertThat(conflict.code()).isEqualTo(ApiError.Code.WRONG_KIND))
                .hasMessage("Call b1 asks for a decision, not for a reply in words");
    }
}
