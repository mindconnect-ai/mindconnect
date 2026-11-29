package ai.mindconnect.llm.management.api.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LlmConfigTest {

    @Test
    void an_openai_config_points_at_openai_and_leaves_the_context_window_unknown() {
        LlmConfig config = LlmConfig.builder()
                .name("agent-default")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey("${OPENAI_API_KEY}")
                .build();

        assertThat(config.provider()).isEqualTo(StandardLlmModelProvider.OPENAI);
        assertThat(config.baseUrl()).isEqualTo("https://api.openai.com");
        assertThat(config.model()).isEqualTo("gpt-5.4-mini");
        assertThat(config.apiKey()).isEqualTo("${OPENAI_API_KEY}");
        assertThat(config.contextWindowTokens()).isNull();
        assertThat(config.isAlias()).isFalse();
    }
}
