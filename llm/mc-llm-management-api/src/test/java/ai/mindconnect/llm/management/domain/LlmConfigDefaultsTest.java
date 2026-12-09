package ai.mindconnect.llm.management.domain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmConfigDefaultsTest {

    @Test
    void name_provider_and_model_are_required_and_the_message_names_each_missing_one() {
        assertThatThrownBy(() -> LlmConfig.of(null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("LlmConfig is missing: name, provider, model");
        assertThatThrownBy(() -> LlmConfig.of("m", null, "gpt-5.4-mini"))
                .hasMessage("LlmConfig is missing: provider");
        assertThatThrownBy(() -> LlmConfig.of("m", StandardLlmModelProvider.OPENAI, " "))
                .hasMessage("LlmConfig is missing: model");
    }

    @Test
    void a_provider_without_a_default_base_url_leaves_it_to_be_set() {
        LlmConfig config = LlmConfig.of("azure", StandardLlmModelProvider.AZURE_OPENAI, "my-deployment");

        assertThat(config.baseUrl()).isNull();
        assertThat(config.withBaseUrl("https://res.openai.azure.com").baseUrl()).isEqualTo("https://res.openai.azure.com");
    }

    @Test
    void openai_defaults() {
        LlmConfig config = LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini");

        assertThat(config.name()).isEqualTo("mini");
        assertThat(config.baseUrl()).isEqualTo("https://api.openai.com");
        assertThat(config.apiKey()).isNull();
        assertThat(config.defaultTemperature()).isEqualTo(0.7);
        assertThat(config.maxOutputTokens()).isEqualTo(4096);
        assertThat(config.contextWindowTokens()).isNull();
        assertThat(config.type()).isEqualTo(LlmConfigType.CHAT);
        assertThat(config.capabilities()).isNull();
        assertThat(config.additionalParams()).isEmpty();
        assertThat(config.retry()).isNull();
        assertThat(config.rateLimit()).isNull();
        assertThat(config.fallbackModels()).isEmpty();
        assertThat(config.isAlias()).isFalse();
        assertThat(config.delegatesTo()).isNull();
        assertThat(config.version()).isNull();
        assertThat(config.id()).isNotNull();
    }

    @Test
    void claude_defaults() {
        LlmConfig config = LlmConfig.of("sonnet", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-4-6");

        assertThat(config.baseUrl()).isEqualTo("https://api.anthropic.com");
        assertThat(config.apiKey()).isNull();
        assertThat(config.maxOutputTokens()).isEqualTo(8192);
        assertThat(config.contextWindowTokens()).isEqualTo(200_000);
    }

    @Test
    void lm_studio_defaults() {
        LlmConfig config = LlmConfig.of("qwen", StandardLlmModelProvider.LM_STUDIO, "qwen");

        assertThat(config.baseUrl()).isEqualTo("http://localhost:1234");
        assertThat(config.apiKey()).isEqualTo("lm-studio");
        assertThat(config.maxOutputTokens()).isEqualTo(2048);
        assertThat(config.contextWindowTokens()).isEqualTo(131_072);
    }

    @Test
    void ollama_defaults() {
        LlmConfig config = LlmConfig.of("llama3", StandardLlmModelProvider.OLLAMA, "llama3");

        assertThat(config.baseUrl()).isEqualTo("http://localhost:11434");
        assertThat(config.apiKey()).isEqualTo("ollama");
        assertThat(config.maxOutputTokens()).isEqualTo(4096);
        assertThat(config.contextWindowTokens()).isNull();
    }

    @Test
    void azure_defaults() {
        LlmConfig config = LlmConfig.of("azure", StandardLlmModelProvider.AZURE_OPENAI, "my-deployment")
                .withBaseUrl("https://res.openai.azure.com");

        assertThat(config.model()).isEqualTo("my-deployment");
        assertThat(config.baseUrl()).isEqualTo("https://res.openai.azure.com");
        assertThat(config.maxOutputTokens()).isEqualTo(4096);
        assertThat(config.contextWindowTokens()).isEqualTo(128_000);
    }

    @Test
    void a_model_of_another_type_has_no_sampling_settings_and_no_window() {
        LlmConfig config = LlmConfig.of("whisper", StandardLlmModelProvider.ANTHROPIC, "whisper-1")
                .withType(LlmConfigType.SPEECH_TO_TEXT);

        assertThat(config.defaultTemperature()).isEqualTo(0.0);
        assertThat(config.maxOutputTokens()).isZero();
        assertThat(config.contextWindowTokens()).isNull();
    }

    @Test
    void back_to_chat_the_type_brings_the_chat_defaults_again() {
        LlmConfig config = LlmConfig.of("sonnet", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-4-6")
                .withType(LlmConfigType.EMBEDDING).withType(LlmConfigType.CHAT);

        assertThat(config).isEqualTo(LlmConfig.of("sonnet", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-4-6")
                .withId(config.id()));
    }

    @Test
    void an_alias_is_set_with_its_target_and_undone_with_none() {
        LlmConfig alias = LlmConfig.of("default", StandardLlmModelProvider.OPENAI, "m").withDelegatesTo("luna");

        assertThat(alias.isAlias()).isTrue();
        assertThat(alias.delegatesTo()).isEqualTo("luna");
        assertThat(alias.withDelegatesTo(null).isAlias()).isFalse();
    }

    @Test
    void the_key_is_taken_as_given_a_placeholder_included() {
        LlmConfig config = LlmConfig.of("m", StandardLlmModelProvider.OPENAI, "m").withApiKey("${OPENAI_API_KEY}");

        assertThat(config.apiKey()).isEqualTo("${OPENAI_API_KEY}");
    }

    @Test
    void every_with_method_wins_over_the_default() {
        RetryConfig retry = new RetryConfig(true, 3, 1000, 20000);
        RateLimitConfig rateLimit = new RateLimitConfig(2);

        LlmConfig config = LlmConfig.of("local", StandardLlmModelProvider.LM_STUDIO, "qwen")
                .withType(LlmConfigType.EMBEDDING)
                .withBaseUrl("http://gpu-box:1234")
                .withApiKey("secret")
                .withDefaultTemperature(0.2)
                .withMaxOutputTokens(1000)
                .withContextWindowTokens(null)
                .withAdditionalParams(Map.of("reasoning_effort", "low"))
                .withRetry(retry)
                .withRateLimit(rateLimit)
                .withCapabilities(Set.of(LlmCapability.VISION))
                .withFallbackModels(List.of("other", " other ", ""));

        assertThat(config.name()).isEqualTo("local");
        assertThat(config.provider()).isEqualTo(StandardLlmModelProvider.LM_STUDIO);
        assertThat(config.model()).isEqualTo("qwen");
        assertThat(config.baseUrl()).isEqualTo("http://gpu-box:1234");
        assertThat(config.apiKey()).isEqualTo("secret");
        assertThat(config.defaultTemperature()).isEqualTo(0.2);
        assertThat(config.maxOutputTokens()).isEqualTo(1000);
        assertThat(config.contextWindowTokens()).isNull();
        assertThat(config.additionalParams()).containsEntry("reasoning_effort", "low");
        assertThat(config.retry()).isEqualTo(retry);
        assertThat(config.rateLimit()).isEqualTo(rateLimit);
        assertThat(config.type()).isEqualTo(LlmConfigType.EMBEDDING);
        assertThat(config.capabilities()).containsExactly(LlmCapability.VISION);
        assertThat(config.fallbackModels()).containsExactly("other");
    }

    @Test
    void each_config_gets_a_fresh_id() {
        assertThat(LlmConfig.of("m", StandardLlmModelProvider.OPENAI, "m").id())
                .isNotEqualTo(LlmConfig.of("m", StandardLlmModelProvider.OPENAI, "m").id());
    }
}
