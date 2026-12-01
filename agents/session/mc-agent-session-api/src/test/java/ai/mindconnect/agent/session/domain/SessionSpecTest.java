package ai.mindconnect.agent.session.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;

class SessionSpecTest {

    @Test
    void ofIsASessionOfItsOwnWithoutParentOrMetadata() {
        AgentDefinition agent = new AgentDefinition("assistant", "", "", ModelSettings.NONE, List.of(), 10, Map.of());

        SessionSpec spec = SessionSpec.of(UserId.of("u1"), agent);

        assertThat(spec).isEqualTo(new SessionSpec(UserId.of("u1"), Optional.empty(), agent, Map.of()));
    }

    @Test
    void inDirectoryKeepsTheDirectoryUnderTheStoredKeyBesideTheOtherMetadata() {
        AgentDefinition agent = new AgentDefinition("assistant", "", "", ModelSettings.NONE, List.of(), 10, Map.of());

        SessionSpec spec = new SessionSpec(UserId.of("u1"), Optional.empty(), agent, Map.of("title", "Owls"))
                .inDirectory(Path.of("/work/owls"));

        assertThat(spec.metadata()).isEqualTo(Map.of("workingDirectory", "/work/owls", "title", "Owls"));
        assertThat(spec.metadata()).containsEntry(Session.WORKING_DIRECTORY, "/work/owls");
    }

    @Test
    void thereIsNoSpecWithoutAnAgent() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> SessionSpec.of(UserId.of("u1"), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aChildWithFurtherDirectoriesKeepsThemUnderTheStoredKeysAsText() {
        AgentDefinition agent = new AgentDefinition("assistant", "", "", ModelSettings.NONE, List.of(), 10, Map.of());

        SessionSpec spec = SessionSpec.of(UserId.of("u1"), agent)
                .childOf(ai.mindconnect.agent.SessionId.of("parent"))
                .withDirectories(new ai.mindconnect.agent.loop.domain.SessionDirectories(java.util.Optional.of(Path.of("/work/owls")),
                        List.of(Path.of("/work/mice"), Path.of("/work/voles"))))
                .inDirectory(Path.of("/work/owls"));

        assertThat(spec.directories().additionalDirectories()).as("moving keeps the further directories")
                .containsExactly(Path.of("/work/mice"), Path.of("/work/voles"));
        assertThat(spec.parentId()).contains(ai.mindconnect.agent.SessionId.of("parent"));
        assertThat(spec.agent()).isEqualTo(agent);
        // What a stored session holds: "workingDirectory" and "additionalDirectories" as strings.
        assertThat(spec.metadata()).isEqualTo(Map.of("workingDirectory", "/work/owls",
                "additionalDirectories", List.of("/work/mice", "/work/voles")));
    }
}
