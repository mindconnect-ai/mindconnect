package ai.mindconnect.llm;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmProvider;
import ai.mindconnect.llm.management.api.domain.StandardLlmProvider;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Every provider knows where it lives, so nobody has to type it from memory. */
class LlmProviderBaseUrlTest {

    @Test
    void everyProviderButAzureHasAnEndpointOfItsOwn() {
        for (LlmProvider provider : StandardLlmProvider.values()) {
            if (provider == StandardLlmProvider.AZURE_OPENAI) {
                assertThat(provider.defaultBaseUrl())
                        .as("an Azure endpoint is the customer's own resource")
                        .isNull();
                continue;
            }
            assertThat(provider.defaultBaseUrl())
                    .as("%s must know its endpoint", provider)
                    .isNotBlank()
                    .matches("https?://.+")
                    .as("%s: the adapters append /v1/… themselves", provider)
                    .doesNotEndWith("/");
        }
    }

    @Test
    void theEndpointsAreTheOnesTheProvidersPublish() {
        assertThat(StandardLlmProvider.OPENAI.defaultBaseUrl()).isEqualTo("https://api.openai.com");
        assertThat(StandardLlmProvider.OPENAI_CHAT_COMPLETIONS.defaultBaseUrl()).isEqualTo("https://api.openai.com");
        assertThat(StandardLlmProvider.ANTHROPIC.defaultBaseUrl()).isEqualTo("https://api.anthropic.com");
        assertThat(StandardLlmProvider.MISTRAL.defaultBaseUrl()).isEqualTo("https://api.mistral.ai");
        assertThat(StandardLlmProvider.GROQ.defaultBaseUrl()).isEqualTo("https://api.groq.com/openai");
        assertThat(StandardLlmProvider.DEEPSEEK.defaultBaseUrl()).isEqualTo("https://api.deepseek.com");
        assertThat(StandardLlmProvider.TOGETHER.defaultBaseUrl()).isEqualTo("https://api.together.xyz");
        assertThat(StandardLlmProvider.OPENROUTER.defaultBaseUrl()).isEqualTo("https://openrouter.ai/api");
        assertThat(StandardLlmProvider.PERPLEXITY.defaultBaseUrl()).isEqualTo("https://api.perplexity.ai");
        assertThat(StandardLlmProvider.FIREWORKS.defaultBaseUrl()).isEqualTo("https://api.fireworks.ai/inference");
        assertThat(StandardLlmProvider.OLLAMA.defaultBaseUrl()).isEqualTo("http://localhost:11434");
        assertThat(StandardLlmProvider.LM_STUDIO.defaultBaseUrl()).isEqualTo("http://localhost:1234");
        assertThat(StandardLlmProvider.XAI.defaultBaseUrl()).isEqualTo("https://api.x.ai");
        assertThat(StandardLlmProvider.MOONSHOT.defaultBaseUrl()).isEqualTo("https://api.moonshot.ai");
        assertThat(StandardLlmProvider.GOOGLE_GEMINI.defaultBaseUrl())
                .isEqualTo("https://generativelanguage.googleapis.com");
    }

    @Test
    void aVendorWhoseModelsGoByAnotherNameSaysBoth() {
        assertThat(StandardLlmProvider.XAI.label()).isEqualTo("XAI (Grok)");
        assertThat(StandardLlmProvider.MOONSHOT.label()).isEqualTo("MOONSHOT (Kimi)");
        assertThat(StandardLlmProvider.MISTRAL.label())
                .as("a vendor named after its models needs no second name")
                .isEqualTo("MISTRAL");
        for (LlmProvider provider : StandardLlmProvider.values()) {
            assertThat(provider.label()).as("%s", provider).isNotBlank().contains(provider.id());
        }
    }

    @Test
    void grokAndKimiAreReachedThroughTheOpenAiApi() {
        assertThat(LlmConfig.xai("grok", "grok-4", "k").baseUrl()).isEqualTo("https://api.x.ai");
        assertThat(LlmConfig.moonshot("kimi", "kimi-k2-turbo-preview", "k").baseUrl())
                .isEqualTo("https://api.moonshot.ai");
        assertThat(ai.mindconnect.llm.providers.ProviderModelCatalog.supports(StandardLlmProvider.XAI))
                .as("their model lists are OpenAI-compatible too").isTrue();
        assertThat(ai.mindconnect.llm.providers.ProviderModelCatalog.supports(StandardLlmProvider.MOONSHOT))
                .isTrue();
    }

    @Test
    void aConfigWithoutABaseUrlFallsBackToTheProvidersOwn() {
        assertThat(StandardLlmProvider.MISTRAL.baseUrlOr(null)).isEqualTo("https://api.mistral.ai");
        assertThat(StandardLlmProvider.MISTRAL.baseUrlOr("  ")).isEqualTo("https://api.mistral.ai");
        assertThat(StandardLlmProvider.MISTRAL.baseUrlOr("http://my-proxy:8080"))
                .as("an endpoint someone chose is never replaced")
                .isEqualTo("http://my-proxy:8080");
    }

    @Test
    void aDefaultUrlIsRecognisedAsOneSoSwitchingProviderMayReplaceIt() {
        assertThat(StandardLlmProvider.isADefaultBaseUrl("https://api.openai.com")).isTrue();
        assertThat(StandardLlmProvider.isADefaultBaseUrl(null)).isTrue();
        assertThat(StandardLlmProvider.isADefaultBaseUrl("")).isTrue();
        assertThat(StandardLlmProvider.isADefaultBaseUrl("https://my-gateway.internal")).isFalse();
    }

    @Test
    void theFactoriesUseTheSameEndpointsRatherThanTheirOwnCopies() {
        assertThat(LlmConfig.claude("c", "m", "k").baseUrl())
                .isEqualTo(StandardLlmProvider.ANTHROPIC.defaultBaseUrl());
        assertThat(LlmConfig.mistral("m", "m", "k").baseUrl())
                .isEqualTo(StandardLlmProvider.MISTRAL.defaultBaseUrl());
        assertThat(LlmConfig.googleGemini("g", "m", "k").baseUrl())
                .isEqualTo(StandardLlmProvider.GOOGLE_GEMINI.defaultBaseUrl());
    }
}
