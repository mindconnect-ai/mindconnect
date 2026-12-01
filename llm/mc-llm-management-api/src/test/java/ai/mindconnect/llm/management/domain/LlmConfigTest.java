package ai.mindconnect.llm.management.domain;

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

    /** A picker named the alias agent-default "agent-default (null / null)". */
    @Test
    void a_config_is_labelled_by_provider_and_model_and_an_alias_by_what_it_points_at() {
        LlmConfig openai = LlmConfig.builder()
                .name("openai-default")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-6-luna")
                .build();

        assertThat(openai.label()).isEqualTo("openai-default (" + StandardLlmModelProvider.OPENAI.id() + " / gpt-6-luna)");
        assertThat(LlmConfig.alias("agent-default", "openai-default").label())
                .isEqualTo("agent-default \u2192 openai-default");
        assertThat(LlmConfig.alias("agent-default", null).label()).isEqualTo("agent-default");
    }

    @Test
    void the_api_key_is_not_in_the_text_a_config_prints_itself_as() {
        LlmConfig config = LlmConfig.builder()
                .name("openai-default")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-6-luna")
                .apiKey("sk-not-for-a-log")
                .build();

        assertThat(config.toString()).doesNotContain("sk-not-for-a-log").contains("apiKey=(set)", "name=openai-default");
        assertThat(config.withApiKey(null).toString()).contains("apiKey=null");
    }
}
