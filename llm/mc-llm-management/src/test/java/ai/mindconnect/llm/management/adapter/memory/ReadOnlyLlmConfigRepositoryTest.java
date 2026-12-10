package ai.mindconnect.llm.management.adapter.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

class ReadOnlyLlmConfigRepositoryTest {

    private final LlmConfig luna = LlmConfig.of("luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna");

    @Test
    void reads_the_configs_it_is_given_in_their_order() {
        LlmConfig alias = LlmConfig.alias("agent-default", "luna");
        ReadOnlyLlmConfigRepository repository = new ReadOnlyLlmConfigRepository(List.of(alias, luna));

        assertThat(repository.findAll()).containsExactly(alias, luna);
        assertThat(repository.findByName("luna")).contains(luna);
        assertThat(repository.findById(luna.id())).contains(luna);
        assertThat(repository.findResolvedByName("agent-default")).contains(luna);
    }

    @Test
    void writes_nothing() {
        ReadOnlyLlmConfigRepository repository = new ReadOnlyLlmConfigRepository(List.of(luna));

        assertThatThrownBy(() -> repository.save(luna)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> repository.deleteById(luna.id())).isInstanceOf(UnsupportedOperationException.class);
        assertThat(repository.findAll()).containsExactly(luna);
    }

    @Test
    void refuses_two_configs_of_one_name() {
        LlmConfig twin = LlmConfig.of("luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna-mini");

        assertThatThrownBy(() -> new ReadOnlyLlmConfigRepository(List.of(luna, twin)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'luna'");
    }
}
