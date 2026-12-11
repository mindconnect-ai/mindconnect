package ai.mindconnect.agent.api.rest.service;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The API and the admin screen both ask this rule, so a name is refused alike in both. */
class SkillNameRuleTest {

    private final InMemorySkillRepository repository = new InMemorySkillRepository(ScopeSupplier.local());

    private static Skill skill(String name) {
        return Skill.create(name, "Use when " + name, "Do it.", List.of());
    }

    @Test
    void aNameNoModelCouldTypeIsUnusable() {
        assertThat(SkillNameRule.violation(skill("weekly report"), repository))
                .contains(SkillNameRule.Violation.UNUSABLE);
        assertThat(SkillNameRule.violation(skill(null), repository))
                .contains(SkillNameRule.Violation.UNUSABLE);
    }

    @Test
    void aNameAnotherStoredSkillHas_whateverItsCase_isTaken() {
        repository.save(skill("release"));

        assertThat(SkillNameRule.violation(skill("RELEASE"), repository))
                .contains(SkillNameRule.Violation.TAKEN);
    }

    @Test
    void aSkillKeepingItsOwnNameBreaksNoRule() {
        Skill saved = repository.save(skill("release"));

        assertThat(SkillNameRule.violation(saved.withFields("release", "Use when cutting a release",
                saved.instructions(), saved.tools(), true), repository)).isEmpty();
        assertThat(SkillNameRule.violation(skill("hotfix"), repository)).isEmpty();
    }
}
