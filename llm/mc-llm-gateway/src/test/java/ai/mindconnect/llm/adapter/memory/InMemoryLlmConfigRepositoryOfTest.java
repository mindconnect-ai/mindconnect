package ai.mindconnect.llm.adapter.memory;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.management.api.domain.LlmConfig;

class InMemoryLlmConfigRepositoryOfTest {

    @Test
    void holdsTheConfigsItIsMadeWith() {
        InMemoryLlmConfigRepository repository = InMemoryLlmConfigRepository.of(
                LlmConfig.openAi("mini", "gpt-5.4-mini", "${OPENAI_API_KEY}"),
                LlmConfig.alias("default", "mini"));

        assertThat(repository.findAll()).extracting(LlmConfig::name).containsExactlyInAnyOrder("mini", "default");
        assertThat(repository.findByName("mini")).get()
                .extracting(LlmConfig::apiKey).isEqualTo("${OPENAI_API_KEY}");
    }
}
