package ai.mindconnect.agent.session.directory;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.session.domain.Session;

/** An agent's skills from the user's files and the project's files; the project's win a name. */
class SkillFilesTest {

    @TempDir
    Path dir;

    @Test
    void theProjectsSkillWinsOverTheUsers_andEachUserHasTheirOwn() throws Exception {
        Path users = Files.createDirectories(dir.resolve("skills-of").resolve("ada"));
        Files.writeString(users.resolve("report.md"), "Write it the user's way.");
        Files.writeString(users.resolve("mine.md"), "Ada's own.");
        Path project = Files.createDirectories(dir.resolve("project"));
        Path projectSkills = Files.createDirectories(project.resolve(".mindconnect").resolve("skills"));
        Files.writeString(projectSkills.resolve("report.md"), "Write it the project's way.");

        SkillFiles files = new SkillFiles(UserSkillDirectory.of(dir.resolve("skills-of").resolve("{user}").toString()));
        Session session = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null,
                Map.of(Session.WORKING_DIRECTORY, project.toString()), Instant.EPOCH);

        assertThat(files.forSession(session).all()).extracting(SkillDefinition::name).containsExactly("mine", "report");
        assertThat(files.forSession(session).resolve("report").orElseThrow().instructions())
                .contains("the project's way");
        // Each says where it was found, so nobody has to read its directory for it.
        assertThat(files.forSession(session).all()).extracting(SkillDefinition::origin)
                .containsExactly("the user's home", "this project");
        // Somebody else, working nowhere: none.
        Session other = new Session(SessionId.of("s2"), UserId.of("bob"), Optional.empty(), null, Map.of(), Instant.EPOCH);
        assertThat(files.forSession(other).all()).isEmpty();
    }

    @Test
    void theUsersFilesCanBeSwitchedOff() throws Exception {
        Path users = Files.createDirectories(dir.resolve("skills"));
        Files.writeString(users.resolve("mine.md"), "Ada's own.");
        Session session = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.EPOCH);

        assertThat(new SkillFiles(UserSkillDirectory.of(users.toString())).forSession(session).all())
                .extracting(SkillDefinition::name).containsExactly("mine");
        assertThat(new SkillFiles(UserSkillDirectory.of(UserSkillDirectory.OFF)).forSession(session).all()).isEmpty();
    }
}
