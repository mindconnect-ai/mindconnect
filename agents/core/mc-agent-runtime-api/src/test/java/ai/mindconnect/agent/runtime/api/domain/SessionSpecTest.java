package ai.mindconnect.agent.runtime.api.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;

class SessionSpecTest {

    @Test
    void ofIsASessionOfItsOwnWithoutParentOrMetadata() {
        AgentDefinition agent = new AgentDefinition("assistant", "", "", ModelSettings.NONE, List.of(), 10, Map.of());

        SessionSpec spec = SessionSpec.of(UserId.of("u1"), agent);

        assertThat(spec).isEqualTo(new SessionSpec(UserId.of("u1"), null, agent, Map.of()));
    }
}
