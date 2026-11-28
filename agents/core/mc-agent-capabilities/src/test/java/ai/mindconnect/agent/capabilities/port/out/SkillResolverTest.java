package ai.mindconnect.agent.capabilities.port.out;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.capabilities.domain.SkillDefinition;

class SkillResolverTest {

    private static final SkillDefinition COMMIT = SkillDefinition.of("commit-message", "Our commit style.",
            "Write the subject in the imperative.");

    @Test
    void listsAFixedSetAndResolvesBySkillName() {
        SkillResolver resolver = SkillResolver.of(COMMIT);

        assertThat(resolver.all()).containsExactly(COMMIT);
        assertThat(resolver.resolve("commit-message")).contains(COMMIT);
        assertThat(resolver.resolve("release-notes")).isEmpty();
    }
}
