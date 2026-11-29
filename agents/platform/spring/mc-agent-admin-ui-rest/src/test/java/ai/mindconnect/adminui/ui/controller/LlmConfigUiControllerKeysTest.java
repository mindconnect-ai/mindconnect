package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.component.LlmConfigFormComponent;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The LM Studio form has no API-key field, so the controller decides what an
 * LM Studio config stores as its key — and a model picked from the catalog
 * suggests a name for a config that has none.
 */
class LlmConfigUiControllerKeysTest {

    @Test
    void aNewLmStudioConfigGetsThePlaceholderKey() {
        assertThat(LlmConfigForm.apiKey(null, StandardLlmModelProvider.LM_STUDIO, null))
                .isEqualTo(LlmConfigService.LM_STUDIO_KEY);
        assertThat(LlmConfigForm.apiKey(null, StandardLlmModelProvider.LM_STUDIO, "  "))
                .isEqualTo(LlmConfigService.LM_STUDIO_KEY);
        assertThat(LlmConfigForm.apiKey(null, StandardLlmModelProvider.OPENAI, null)).isNull();
        assertThat(LlmConfigForm.apiKey(null, StandardLlmModelProvider.OPENAI, "sk-x")).isEqualTo("sk-x");
    }

    @Test
    void anUpdatedLmStudioConfigKeepsItsOwnKeyButNotAnotherProviders() {
        LlmConfig lm = LlmConfig.builder()
                .name("lm")
                .provider(StandardLlmModelProvider.LM_STUDIO)
                .model("openai/gpt-oss-120b")
                .baseUrl("http://localhost:1234")
                .build()
                .withApiKey("${LM_KEY}");
        assertThat(LlmConfigForm.apiKey(lm, StandardLlmModelProvider.LM_STUDIO, null))
                .as("a placeholder on an LM Studio config stays")
                .isEqualTo("${LM_KEY}");

        LlmConfig claude = LlmConfig.builder()
                .name("c")
                .provider(StandardLlmModelProvider.ANTHROPIC)
                .model("claude-sonnet-4-6")
                .apiKey("sk-ant-secret")
                .build();
        assertThat(LlmConfigForm.apiKey(claude, StandardLlmModelProvider.LM_STUDIO, null))
                .as("switching to LM Studio does not carry the cloud key along")
                .isEqualTo(LlmConfigService.LM_STUDIO_KEY);

        assertThat(LlmConfigForm.apiKey(claude, StandardLlmModelProvider.ANTHROPIC, "••••••••"))
                .as("the mask means: keep the stored key")
                .isEqualTo("sk-ant-secret");
        assertThat(LlmConfigForm.apiKey(claude, StandardLlmModelProvider.ANTHROPIC, "sk-new"))
                .isEqualTo("sk-new");
    }

    @Test
    void aPickedModelSuggestsAName() {
        assertThat(LlmConfigFormComponent.suggestedName("openai/gpt-oss-120b")).isEqualTo("gpt-oss-120b");
        assertThat(LlmConfigFormComponent.suggestedName("qwen3.8-27b-mlx")).isEqualTo("qwen3.8-27b-mlx");
        assertThat(LlmConfigFormComponent.suggestedName(" ")).isNull();
        assertThat(LlmConfigFormComponent.suggestedName(null)).isNull();
    }
}
