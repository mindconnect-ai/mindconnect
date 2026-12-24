package ai.mindconnect.agent.api.rest.about;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import java.util.Properties;

import ai.mindconnect.agent.api.service.about.AboutView;
import org.junit.jupiter.api.Test;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.info.GitProperties;

/** What the server answers about its build: what the build carries, and nothing where it carries nothing. */
class AboutApiControllerTest {

    @Test
    void aPackagedBuildAnswersItsVersionCommitAndBranch() {
        Properties build = new Properties();
        build.setProperty("version", "1.2.3");
        build.setProperty("time", "2026-12-24T10:15:00Z");
        Properties git = new Properties();
        git.setProperty("commit.id.abbrev", "abc1234");
        git.setProperty("branch", "next");

        AboutView about = new AboutApiController(Optional.of(new BuildProperties(build)),
                Optional.of(new GitProperties(git))).getAbout();

        assertThat(about.version()).isEqualTo("1.2.3");
        assertThat(about.builtAt()).isEqualTo("2026-12-24 10:15 UTC");
        assertThat(about.commit()).isEqualTo("abc1234");
        assertThat(about.branch()).isEqualTo("next");
    }

    @Test
    void aServerThatIsNoPackagedBuildAnswersNothingOfIt() {
        AboutView about = new AboutApiController(Optional.empty(), Optional.empty()).getAbout();

        assertThat(about.version()).isNull();
        assertThat(about.builtAt()).isNull();
        assertThat(about.changelog()).isNull();
    }
}
