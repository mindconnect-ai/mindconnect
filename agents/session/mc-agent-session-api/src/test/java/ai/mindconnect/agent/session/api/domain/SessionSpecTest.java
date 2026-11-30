package ai.mindconnect.agent.session.api.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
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

    @Test
    void inDirectoryKeepsTheDirectoryUnderTheStoredKeyBesideTheOtherMetadata() {
        AgentDefinition agent = new AgentDefinition("assistant", "", "", ModelSettings.NONE, List.of(), 10, Map.of());

        SessionSpec spec = new SessionSpec(UserId.of("u1"), null, agent, Map.of("title", "Owls"))
                .inDirectory(Path.of("/work/owls"));

        assertThat(spec.metadata()).isEqualTo(Map.of("workingDir", "/work/owls", "title", "Owls"));
        assertThat(spec.metadata()).containsEntry(Session.WORKING_DIRECTORY, "/work/owls");
    }
}
