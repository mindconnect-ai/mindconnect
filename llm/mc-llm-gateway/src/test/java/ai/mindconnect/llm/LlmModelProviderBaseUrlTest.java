package ai.mindconnect.llm;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmModelProvider;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Every provider knows where it lives, so nobody has to type it from memory. */
class LlmModelProviderBaseUrlTest {

    @Test
    void everyProviderButAzureHasAnEndpointOfItsOwn() {
        for (LlmModelProvider provider : StandardLlmModelProvider.values()) {
            if (provider == StandardLlmModelProvider.AZURE_OPENAI) {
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
        assertThat(StandardLlmModelProvider.OPENAI.defaultBaseUrl()).isEqualTo("https://api.openai.com");
        assertThat(StandardLlmModelProvider.OPENAI_CHAT_COMPLETIONS.defaultBaseUrl()).isEqualTo("https://api.openai.com");
        assertThat(StandardLlmModelProvider.ANTHROPIC.defaultBaseUrl()).isEqualTo("https://api.anthropic.com");
        assertThat(StandardLlmModelProvider.MISTRAL.defaultBaseUrl()).isEqualTo("https://api.mistral.ai");
        assertThat(StandardLlmModelProvider.GROQ.defaultBaseUrl()).isEqualTo("https://api.groq.com/openai");
        assertThat(StandardLlmModelProvider.DEEPSEEK.defaultBaseUrl()).isEqualTo("https://api.deepseek.com");
        assertThat(StandardLlmModelProvider.TOGETHER.defaultBaseUrl()).isEqualTo("https://api.together.xyz");
        assertThat(StandardLlmModelProvider.OPENROUTER.defaultBaseUrl()).isEqualTo("https://openrouter.ai/api");
        assertThat(StandardLlmModelProvider.PERPLEXITY.defaultBaseUrl()).isEqualTo("https://api.perplexity.ai");
        assertThat(StandardLlmModelProvider.FIREWORKS.defaultBaseUrl()).isEqualTo("https://api.fireworks.ai/inference");
        assertThat(StandardLlmModelProvider.OLLAMA.defaultBaseUrl()).isEqualTo("http://localhost:11434");
        assertThat(StandardLlmModelProvider.LM_STUDIO.defaultBaseUrl()).isEqualTo("http://localhost:1234");
        assertThat(StandardLlmModelProvider.XAI.defaultBaseUrl()).isEqualTo("https://api.x.ai");
        assertThat(StandardLlmModelProvider.MOONSHOT.defaultBaseUrl()).isEqualTo("https://api.moonshot.ai");
        assertThat(StandardLlmModelProvider.GOOGLE_GEMINI.defaultBaseUrl())
                .isEqualTo("https://generativelanguage.googleapis.com");
    }

    @Test
    void aVendorWhoseModelsGoByAnotherNameSaysBoth() {
        assertThat(StandardLlmModelProvider.XAI.label()).isEqualTo("XAI (Grok)");
        assertThat(StandardLlmModelProvider.MOONSHOT.label()).isEqualTo("MOONSHOT (Kimi)");
        assertThat(StandardLlmModelProvider.MISTRAL.label())
                .as("a vendor named after its models needs no second name")
                .isEqualTo("MISTRAL");
        for (LlmModelProvider provider : StandardLlmModelProvider.values()) {
            assertThat(provider.label()).as("%s", provider).isNotBlank().contains(provider.id());
        }
    }

    @Test
    void grokAndKimiAreReachedThroughTheOpenAiApi() {
        assertThat(LlmConfig.builder()
                .name("grok")
                .provider(StandardLlmModelProvider.XAI)
                .model("grok-4")
                .apiKey("k")
                .build().baseUrl()).isEqualTo("https://api.x.ai");
        assertThat(LlmConfig.builder()
                .name("kimi")
                .provider(StandardLlmModelProvider.MOONSHOT)
                .model("kimi-k2-turbo-preview")
                .apiKey("k")
                .build().baseUrl())
                .isEqualTo("https://api.moonshot.ai");
        assertThat(ai.mindconnect.llm.model.catalog.ProviderModelCatalog.supports(StandardLlmModelProvider.XAI))
                .as("their model lists are OpenAI-compatible too").isTrue();
        assertThat(ai.mindconnect.llm.model.catalog.ProviderModelCatalog.supports(StandardLlmModelProvider.MOONSHOT))
                .isTrue();
    }

    @Test
    void aConfigWithoutABaseUrlFallsBackToTheProvidersOwn() {
        assertThat(StandardLlmModelProvider.MISTRAL.baseUrlOr(null)).isEqualTo("https://api.mistral.ai");
        assertThat(StandardLlmModelProvider.MISTRAL.baseUrlOr("  ")).isEqualTo("https://api.mistral.ai");
        assertThat(StandardLlmModelProvider.MISTRAL.baseUrlOr("http://my-proxy:8080"))
                .as("an endpoint someone chose is never replaced")
                .isEqualTo("http://my-proxy:8080");
    }

    @Test
    void aDefaultUrlIsRecognisedAsOneSoSwitchingProviderMayReplaceIt() {
        assertThat(StandardLlmModelProvider.isADefaultBaseUrl("https://api.openai.com")).isTrue();
        assertThat(StandardLlmModelProvider.isADefaultBaseUrl(null)).isTrue();
        assertThat(StandardLlmModelProvider.isADefaultBaseUrl("")).isTrue();
        assertThat(StandardLlmModelProvider.isADefaultBaseUrl("https://my-gateway.internal")).isFalse();
    }

    @Test
    void theFactoriesUseTheSameEndpointsRatherThanTheirOwnCopies() {
        assertThat(LlmConfig.builder()
                .name("c")
                .provider(StandardLlmModelProvider.ANTHROPIC)
                .model("m")
                .apiKey("k")
                .build().baseUrl())
                .isEqualTo(StandardLlmModelProvider.ANTHROPIC.defaultBaseUrl());
        assertThat(LlmConfig.builder()
                .provider(StandardLlmModelProvider.MISTRAL)
                .model("m")
                .apiKey("k")
                .build().baseUrl())
                .isEqualTo(StandardLlmModelProvider.MISTRAL.defaultBaseUrl());
        assertThat(LlmConfig.builder()
                .name("g")
                .provider(StandardLlmModelProvider.GOOGLE_GEMINI)
                .model("m")
                .apiKey("k")
                .build().baseUrl())
                .isEqualTo(StandardLlmModelProvider.GOOGLE_GEMINI.defaultBaseUrl());
    }
}
