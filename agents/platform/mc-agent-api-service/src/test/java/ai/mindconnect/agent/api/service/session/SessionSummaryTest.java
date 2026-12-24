package ai.mindconnect.agent.api.service.session;

import ai.mindconnect.agent.session.domain.Session;
import java.util.HashMap;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.api.service.SessionFixture;

/**
 * A client that opens while a turn runs has heard none of its events: the
 * session itself has to say that it is busy.
 */
class SessionSummaryTest {

    private final ManagedSession session = new SessionFixture().open("alice", null);

    @Test
    void a_session_with_a_turn_underway_names_it_and_where_it_stands() {
        Turn asking = new Turn(TurnId.of("t1"), Optional.empty(), session.id(), null, TurnStatus.INTERRUPTED, List.of(), Optional.empty(), Optional.empty());

        SessionSummary answered = SessionSummary.of(session, Optional.of(asking));

        assertThat(answered.turnId()).isEqualTo("t1");
        assertThat(answered.turnStatus()).isEqualTo(TurnStatus.INTERRUPTED);
    }

    @Test
    void a_session_says_whether_its_agent_changed_since_it_began_and_whether_it_changed_its_copy() {
        assertThat(SessionSummary.of(session, Optional.empty()))
                .satisfies(fresh -> assertThat(fresh.agentOutdated()).isNull())
                .satisfies(fresh -> assertThat(fresh.agentChangedInSession()).isFalse());

        ManagedSession outdated = new ManagedSession(session.id(), session.userId(), session.parentId(),
                Optional.of(new SessionAgent(session.agent().orElseThrow().definition(), true,
                        Optional.of(SessionAgent.Outdated.AGENT_CHANGED))),
                session.title(), session.type(), session.status(), session.directories(), session.createdAt(),
                session.metadata());
        SessionSummary answered = SessionSummary.of(outdated, Optional.empty());

        assertThat(answered.agentOutdated()).isEqualTo(SessionAgent.Outdated.AGENT_CHANGED);
        assertThat(answered.agentChangedInSession()).isTrue();
    }

    @Test
    void a_sub_agents_session_names_the_call_that_started_it_and_no_other_session_does() {
        Map<String, Object> metadata = new HashMap<>(session.metadata());
        metadata.put(Session.PARENT_TOOL_CALL_ID, "call_1");
        ManagedSession started = new ManagedSession(session.id(), session.userId(), session.parentId(), session.agent(),
                session.title(), session.type(), session.status(), session.directories(), session.createdAt(), metadata);

        assertThat(SessionSummary.of(started, Optional.empty()).parentToolCallId()).isEqualTo("call_1");
        assertThat(SessionSummary.of(session, Optional.empty()).parentToolCallId()).isNull();
    }

    @Test
    void an_idle_session_names_no_turn() {
        SessionSummary answered = SessionSummary.of(session, Optional.empty());

        assertThat(answered.turnId()).isNull();
        assertThat(answered.turnStatus()).isNull();
    }
}
