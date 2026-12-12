package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** What the form's Base URL shows when the form re-renders. */
class LlmConfigBaseUrlPrefillTest {

    @Test
    void anEmptyBaseUrlIsFilledInWithTheProvidersOwn() {
        assertThat(LlmConfigFormUiService.baseUrlFor(StandardLlmModelProvider.MISTRAL, null, true))
                .isEqualTo("https://api.mistral.ai");
        assertThat(LlmConfigFormUiService.baseUrlFor(StandardLlmModelProvider.GROQ, "", false))
                .isEqualTo("https://api.groq.com/openai");
    }

    @Test
    void switchingProviderReplacesTheOldProvidersDefault() {
        assertThat(LlmConfigFormUiService.baseUrlFor(StandardLlmModelProvider.MISTRAL, "https://api.openai.com", true))
                .as("what sits in the field right after switching is the old default")
                .isEqualTo("https://api.mistral.ai");
    }

    @Test
    void anotherProvidersDefaultStaysWhenTheProviderDidNotChange() {
        assertThat(LlmConfigFormUiService.baseUrlFor(StandardLlmModelProvider.OPENAI, "http://localhost:11434", false))
                .as("an OpenAI-compatible config aimed at a local Ollama means it")
                .isEqualTo("http://localhost:11434");
    }

    @Test
    void anEndpointSomebodyTypedIsNeverOverwritten() {
        assertThat(LlmConfigFormUiService.baseUrlFor(StandardLlmModelProvider.MISTRAL, "https://my-proxy.internal", true))
                .isEqualTo("https://my-proxy.internal");
        assertThat(LlmConfigFormUiService.baseUrlFor(StandardLlmModelProvider.OPENAI, "http://localhost:8080/v1", false))
                .isEqualTo("http://localhost:8080/v1");
    }

    @Test
    void azureKeepsWhateverIsThereBecauseItHasNoDefault() {
        assertThat(LlmConfigFormUiService.baseUrlFor(StandardLlmModelProvider.AZURE_OPENAI, null, true)).isNull();
        assertThat(LlmConfigFormUiService.baseUrlFor(StandardLlmModelProvider.AZURE_OPENAI,
                "https://mine.openai.azure.com", true)).isEqualTo("https://mine.openai.azure.com");
    }

    @Test
    void withoutAProviderTheFieldIsLeftAlone() {
        assertThat(LlmConfigFormUiService.baseUrlFor(null, "https://api.openai.com", true))
                .isEqualTo("https://api.openai.com");
        assertThat(LlmConfigFormUiService.baseUrlFor(null, null, false)).isNull();
    }
}
