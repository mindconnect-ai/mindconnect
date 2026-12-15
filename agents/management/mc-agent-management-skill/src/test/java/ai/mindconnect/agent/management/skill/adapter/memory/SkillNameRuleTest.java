package ai.mindconnect.agent.management.skill.adapter.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.DomainException;

/**
 * The name rules every store of skills keeps, whoever saves and whether or not access is checked: a name no model
 * could type is invalid, one another stored skill has, whatever its case, is taken.
 */
class SkillNameRuleTest {

    private final SkillRepository skills = new InMemorySkillRepository(ScopeSupplier.withHome(new Namespace("test")));

    private static Skill skill(String name) {
        return Skill.create(name, "Use when " + name, "Do it.", List.of());
    }

    @Test
    void a_name_no_model_could_type_is_invalid() {
        assertCode(() -> skills.save(skill("weekly report")), "INVALID");
        assertCode(() -> skills.save(skill(null)), "INVALID");
        assertCode(() -> skills.save(skill(" ")), "INVALID");
        assertThat(skills.findAll()).isEmpty();
    }

    @Test
    void a_name_another_stored_skill_has_whatever_its_case_is_taken_on_create_and_on_rename() {
        skills.save(skill("release"));
        Skill hotfix = skills.save(skill("hotfix"));

        assertCode(() -> skills.save(skill("RELEASE")), "NAME_TAKEN");
        assertCode(() -> skills.save(hotfix.withFields("release", hotfix.description(), hotfix.instructions(),
                hotfix.tools(), true)), "NAME_TAKEN");
        assertThat(skills.findAll()).extracting(Skill::name).containsExactly("hotfix", "release");
    }

    @Test
    void a_skill_keeping_its_own_name_breaks_no_rule() {
        Skill saved = skills.save(skill("release"));

        Skill changed = skills.save(saved.withFields("release", "Use when cutting a release", saved.instructions(),
                saved.tools(), true));

        assertThat(changed.description()).isEqualTo("Use when cutting a release");
    }

    private static void assertCode(ThrowingCallable save, String code) {
        assertThatThrownBy(save).isInstanceOfSatisfying(DomainException.class,
                refusal -> assertThat(refusal.code()).isEqualTo(code));
    }
}
