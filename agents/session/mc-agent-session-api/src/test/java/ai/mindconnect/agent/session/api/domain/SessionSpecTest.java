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

    @Test
    void aChildWithFurtherDirectoriesKeepsThemUnderTheStoredKeysAsText() {
        SessionSpec spec = SessionSpec.of(UserId.of("u1"))
                .childOf(ai.mindconnect.agent.SessionId.of("parent"))
                .inDirectory(Path.of("/work/owls"))
                .withAdditionalDirectories(List.of(Path.of("/work/mice"), Path.of("/work/voles")));

        assertThat(spec.parentId()).isEqualTo(ai.mindconnect.agent.SessionId.of("parent"));
        assertThat(spec.agent()).isNull();
        // What a stored session holds: "workingDir" and "additionalDirs" as strings.
        assertThat(spec.metadata()).isEqualTo(Map.of("workingDir", "/work/owls",
                "additionalDirs", List.of("/work/mice", "/work/voles")));
    }
}
