package ai.mindconnect.agent.session.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;

class TurnTest {

    @Test
    void a_turn_stands_still_when_it_is_over_or_waits_for_an_answer() {
        assertThat(turn(TurnStatus.QUEUED).standsStill()).isFalse();
        assertThat(turn(TurnStatus.RUNNING).standsStill()).isFalse();
        assertThat(turn(TurnStatus.WAITING).standsStill()).isFalse();
        assertThat(turn(TurnStatus.INTERRUPTED).standsStill()).isTrue();
        assertThat(turn(TurnStatus.COMPLETED).standsStill()).isTrue();
        assertThat(turn(TurnStatus.FAILED).standsStill()).isTrue();
        assertThat(turn(TurnStatus.CANCELLED).standsStill()).isTrue();
    }

    private static Turn turn(TurnStatus status) {
        return new Turn(TurnId.of("t1"), Optional.empty(), SessionId.of("s1"),
                AgentDefinition.of("helper", "", "You help."), status, List.of(), Optional.empty(), Optional.empty());
    }
}
