package ai.mindconnect.agent.session.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;

class SessionSpecTest {

    @Test
    void ofIsASessionOfItsOwnWithoutParentOrMetadata() {
        AgentDefinition agent = AgentDefinition.of("assistant", "any").withMaxRounds(10);

        SessionSpec spec = SessionSpec.of(UserId.of("u1"), agent);

        assertThat(spec).isEqualTo(new SessionSpec(UserId.of("u1"), Optional.empty(), agent, Map.of(), Optional.empty()));
    }

    @Test
    void inDirectoryKeepsTheDirectoryUnderTheStoredKeyBesideTheOtherMetadata() {
        AgentDefinition agent = AgentDefinition.of("assistant", "any").withMaxRounds(10);

        SessionSpec spec = new SessionSpec(UserId.of("u1"), Optional.empty(), agent, Map.of("title", "Owls"), Optional.empty())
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
        AgentDefinition agent = AgentDefinition.of("assistant", "any").withMaxRounds(10);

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

    @Test
    void a_fork_has_its_sources_user_agent_metadata_and_parent_and_names_the_source_it_starts_from() {
        AgentDefinition agent = AgentDefinition.of("assistant", "any").withMaxRounds(10);
        Session source = new Session(SessionId.of("s1"), UserId.of("u1"), Optional.of(SessionId.of("parent")), agent,
                Map.of("title", "Owls", Session.SUB_AGENT_SESSION_NAMES, List.of("researcher-1")),
                Instant.parse("2026-12-03T10:00:00Z"));

        SessionSpec fork = SessionSpec.forkOf(source);

        assertThat(fork).isEqualTo(new SessionSpec(UserId.of("u1"), Optional.of(SessionId.of("parent")), agent,
                Map.of("title", "Owls"), Optional.of(SessionId.of("s1"))));
    }

    @Test
    void a_fork_taken_as_a_child_stands_under_its_source_and_still_starts_from_it() {
        AgentDefinition agent = AgentDefinition.of("assistant", "any").withMaxRounds(10);
        Session source = new Session(SessionId.of("s1"), UserId.of("u1"), Optional.empty(), agent, Map.of(),
                Instant.parse("2026-12-03T10:00:00Z"));

        SessionSpec child = SessionSpec.forkOf(source).childOf(source.id()).withMetadata("title", "Owls");

        assertThat(child.parentId()).contains(SessionId.of("s1"));
        assertThat(child.source()).contains(SessionId.of("s1"));
    }

    @Test
    void a_spec_for_nobody_or_the_local_user_is_taken_on_behalf_of_the_current_user_and_any_other_stays() {
        AgentDefinition agent = AgentDefinition.of("assistant", "any");
        UserId ada = UserId.of("ada");

        assertThat(SessionSpec.of(agent).onBehalfOf(ada).userId()).isEqualTo(ada);
        assertThat(new SessionSpec(null, Optional.empty(), agent, Map.of(), Optional.empty()).onBehalfOf(ada)
                .userId()).isEqualTo(ada);
        assertThat(SessionSpec.of(UserId.of("ben"), agent).onBehalfOf(ada).userId()).isEqualTo(UserId.of("ben"));
        assertThat(SessionSpec.of(agent).onBehalfOf(null).userId()).isEqualTo(SessionSpec.LOCAL_USER);
    }
}
