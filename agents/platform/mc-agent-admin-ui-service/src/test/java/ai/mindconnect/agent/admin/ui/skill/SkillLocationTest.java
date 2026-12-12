package ai.mindconnect.agent.admin.ui.skill;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import org.junit.jupiter.api.Test;

/** Where a skill read off disk lies is shown as its owner knows the place, never as a path of the server. */
class SkillLocationTest {

    @Test
    void a_users_skill_is_shown_under_the_home_and_a_stored_one_nowhere() {
        String directory = Path.of(System.getProperty("user.home"), ".mindconnect", "skills", "invoices").toString();
        Skill fromFile = Skill.of(SkillDefinition.fromMarkdown("invoices", "You check invoices.", directory)
                .orElseThrow(), null, SkillSource.USER);

        assertThat(SkillDetailPage.location(fromFile)).contains("~/.mindconnect/skills/invoices");
        assertThat(fromFile.directory()).as("kept as it is, for loading").isEqualTo(directory);
        assertThat(SkillDetailPage.location(fromFile.from(SkillSource.MANAGED, null))).isEmpty();
    }
}
