package ai.mindconnect.agent.runtime.capabilities.skill;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class SkillResolverOfTest {

    private static final SkillDefinition COMMIT = new SkillDefinition("commit-message", "Our commit style.",
            "Write the subject in the imperative.", List.of());

    @Test
    void listsAFixedSetAndResolvesBySkillName() {
        SkillResolver resolver = SkillResolver.of(List.of(COMMIT));

        assertThat(resolver.skills(null)).containsExactly(new SkillSummary("commit-message", "Our commit style."));
        assertThat(resolver.resolve("commit-message", null)).contains(COMMIT);
        assertThat(resolver.resolve("release-notes", null)).isEmpty();
    }
}
