package ai.mindconnect.llm.management.adapter.memory;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

class InMemoryLlmConfigRepositoryOfTest {

    @Test
    void holdsTheConfigsItIsMadeWith() {
        InMemoryLlmConfigRepository repository = InMemoryLlmConfigRepository.of(
                LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")
                        .withApiKey("${OPENAI_API_KEY}"),
                LlmConfig.alias("default", "mini"));

        assertThat(repository.findAll()).extracting(LlmConfig::name).containsExactlyInAnyOrder("mini", "default");
        assertThat(repository.findByName("mini")).get()
                .extracting(LlmConfig::apiKey).isEqualTo("${OPENAI_API_KEY}");
    }
}
