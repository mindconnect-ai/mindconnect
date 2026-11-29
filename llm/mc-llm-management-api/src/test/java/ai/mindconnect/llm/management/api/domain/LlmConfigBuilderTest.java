package ai.mindconnect.llm.management.api.domain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmConfigBuilderTest {

    @Test
    void provider_and_model_are_required_and_the_message_names_both() {
        assertThatThrownBy(() -> LlmConfig.builder().build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("LlmConfig.builder() is missing: provider, model");
        assertThatThrownBy(() -> LlmConfig.builder().model("gpt-5.4-mini").build())
                .hasMessage("LlmConfig.builder() is missing: provider");
        assertThatThrownBy(() -> LlmConfig.builder().provider(StandardLlmModelProvider.OPENAI).model(" ").build())
                .hasMessage("LlmConfig.builder() is missing: model");
    }

    @Test
    void a_provider_without_a_default_base_url_needs_one() {
        assertThatThrownBy(() -> LlmConfig.builder()
                .provider(StandardLlmModelProvider.AZURE_OPENAI).model("my-deployment").build())
                .hasMessage("LlmConfig.builder() is missing: baseUrl (AZURE_OPENAI has no default)");
        assertThatThrownBy(() -> LlmConfig.builder()
                .provider(LlmModelProvider.of("acme")).model("m").build())
                .hasMessage("LlmConfig.builder() is missing: baseUrl (acme has no default)");
    }

    @Test
    void openai_defaults() {
        LlmConfig config = LlmConfig.builder().provider(StandardLlmModelProvider.OPENAI).model("gpt-5.4-mini").build();

        assertThat(config.name()).isEqualTo("gpt-5.4-mini");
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
        LlmConfig config = LlmConfig.builder().provider(StandardLlmModelProvider.ANTHROPIC).model("claude-sonnet-4-6").build();

        assertThat(config.baseUrl()).isEqualTo("https://api.anthropic.com");
        assertThat(config.apiKey()).isNull();
        assertThat(config.maxOutputTokens()).isEqualTo(8192);
        assertThat(config.contextWindowTokens()).isEqualTo(200_000);
    }

    @Test
    void lm_studio_defaults() {
        LlmConfig config = LlmConfig.builder().provider(StandardLlmModelProvider.LM_STUDIO).model("qwen").build();

        assertThat(config.baseUrl()).isEqualTo("http://localhost:1234");
        assertThat(config.apiKey()).isEqualTo("lm-studio");
        assertThat(config.maxOutputTokens()).isEqualTo(2048);
        assertThat(config.contextWindowTokens()).isEqualTo(131_072);
    }

    @Test
    void ollama_defaults() {
        LlmConfig config = LlmConfig.builder().provider(StandardLlmModelProvider.OLLAMA).model("llama3").build();

        assertThat(config.baseUrl()).isEqualTo("http://localhost:11434");
        assertThat(config.apiKey()).isEqualTo("ollama");
        assertThat(config.maxOutputTokens()).isEqualTo(4096);
        assertThat(config.contextWindowTokens()).isNull();
    }

    @Test
    void azure_defaults() {
        LlmConfig config = LlmConfig.builder().provider(StandardLlmModelProvider.AZURE_OPENAI)
                .model("my-deployment").baseUrl("https://res.openai.azure.com").build();

        assertThat(config.model()).isEqualTo("my-deployment");
        assertThat(config.baseUrl()).isEqualTo("https://res.openai.azure.com");
        assertThat(config.maxOutputTokens()).isEqualTo(4096);
        assertThat(config.contextWindowTokens()).isEqualTo(128_000);
    }

    @Test
    void a_model_of_another_type_has_no_sampling_settings_and_no_window() {
        LlmConfig config = LlmConfig.builder().provider(StandardLlmModelProvider.ANTHROPIC).model("whisper-1")
                .type(LlmConfigType.SPEECH_TO_TEXT).build();

        assertThat(config.defaultTemperature()).isEqualTo(0.0);
        assertThat(config.maxOutputTokens()).isZero();
        assertThat(config.contextWindowTokens()).isNull();
    }

    @Test
    void the_key_is_taken_as_given_a_placeholder_included() {
        LlmConfig config = LlmConfig.builder().provider(StandardLlmModelProvider.OPENAI).model("m")
                .apiKey("${OPENAI_API_KEY}").build();

        assertThat(config.apiKey()).isEqualTo("${OPENAI_API_KEY}");
    }

    @Test
    void every_setter_wins_over_the_default() {
        RetryConfig retry = new RetryConfig(true, 3, 1000, 20000);
        RateLimitConfig rateLimit = new RateLimitConfig(2);

        LlmConfig config = LlmConfig.builder()
                .name("local")
                .provider(StandardLlmModelProvider.LM_STUDIO)
                .model("qwen")
                .baseUrl("http://gpu-box:1234")
                .apiKey("secret")
                .defaultTemperature(0.2)
                .maxOutputTokens(1000)
                .contextWindowTokens(null)
                .additionalParams(Map.of("reasoning_effort", "low"))
                .retry(retry)
                .rateLimit(rateLimit)
                .type(LlmConfigType.EMBEDDING)
                .capabilities(Set.of(LlmCapability.VISION))
                .fallbackModels(List.of("other", " other ", ""))
                .build();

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
    void each_build_gets_a_fresh_id() {
        LlmConfig.Builder builder = LlmConfig.builder().provider(StandardLlmModelProvider.OPENAI).model("m");

        assertThat(builder.build().id()).isNotEqualTo(builder.build().id());
    }
}
