package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

/**
 * The LM Studio form has no API-key field, so the form decides what an
 * LM Studio config stores as its key — and a model picked from the catalog
 * suggests a name for a config that has none.
 */
class LlmConfigFormKeysTest {

    @Test
    void aNewLmStudioConfigGetsThePlaceholderKey() {
        assertThat(LlmConfigForm.storedKeyWhenMaskSent(null, StandardLlmModelProvider.LM_STUDIO, null))
                .isEqualTo(LlmConfigService.LM_STUDIO_KEY);
        assertThat(LlmConfigForm.storedKeyWhenMaskSent(null, StandardLlmModelProvider.LM_STUDIO, "  "))
                .isEqualTo(LlmConfigService.LM_STUDIO_KEY);
        assertThat(LlmConfigForm.storedKeyWhenMaskSent(null, StandardLlmModelProvider.OPENAI, null)).isNull();
        assertThat(LlmConfigForm.storedKeyWhenMaskSent(null, StandardLlmModelProvider.OPENAI, "sk-x")).isEqualTo("sk-x");
    }

    @Test
    void anUpdatedLmStudioConfigKeepsItsOwnKeyButNotAnotherProviders() {
        LlmConfig lm = LlmConfig.of("lm", StandardLlmModelProvider.LM_STUDIO, "openai/gpt-oss-120b")
                .withBaseUrl("http://localhost:1234")
                .withApiKey("${LM_KEY}");
        assertThat(LlmConfigForm.storedKeyWhenMaskSent(lm, StandardLlmModelProvider.LM_STUDIO, null))
                .as("a placeholder on an LM Studio config stays")
                .isEqualTo("${LM_KEY}");

        LlmConfig claude = LlmConfig.of("c", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-4-6")
                .withApiKey("sk-ant-secret");
        assertThat(LlmConfigForm.storedKeyWhenMaskSent(claude, StandardLlmModelProvider.LM_STUDIO, null))
                .as("switching to LM Studio does not carry the cloud key along")
                .isEqualTo(LlmConfigService.LM_STUDIO_KEY);

        assertThat(LlmConfigForm.storedKeyWhenMaskSent(claude, StandardLlmModelProvider.ANTHROPIC, "••••••••"))
                .as("the mask means: keep the stored key")
                .isEqualTo("sk-ant-secret");
        assertThat(LlmConfigForm.storedKeyWhenMaskSent(claude, StandardLlmModelProvider.ANTHROPIC, "sk-new"))
                .isEqualTo("sk-new");
    }

    @Test
    void aPickedModelSuggestsAName() {
        assertThat(LlmConfigFormComponent.suggestedName("openai/gpt-oss-120b")).isEqualTo("gpt-oss-120b");
        assertThat(LlmConfigFormComponent.suggestedName("qwen3.8-27b-mlx")).isEqualTo("qwen3.8-27b-mlx");
        assertThat(LlmConfigFormComponent.suggestedName(" ")).isNull();
        assertThat(LlmConfigFormComponent.suggestedName(null)).isNull();
    }

    @Test
    void theMaskedKeyIsKeptOnlyForTheBaseUrlItWasSavedWith() {
        LlmConfig saved = LlmConfig.of("main", StandardLlmModelProvider.OPENAI, "gpt")
                .withBaseUrl("https://api.openai.com/v1").withApiKey("enc:v2:stored");
        Map<String, Object> sameHost = Map.of("name", "main", "provider", "OPENAI", "model", "gpt",
                "baseUrl", "https://api.openai.com/v1/", "apiKey", LlmConfigForm.MASK_MEANING_KEEP_THE_KEY);
        Map<String, Object> newHost = Map.of("name", "main", "provider", "OPENAI", "model", "gpt",
                "baseUrl", "https://attacker.example/v1", "apiKey", LlmConfigForm.MASK_MEANING_KEEP_THE_KEY);
        Map<String, Object> newHostNewKey = Map.of("name", "main", "provider", "OPENAI", "model", "gpt",
                "baseUrl", "https://attacker.example/v1", "apiKey", "sk-typed");

        assertThat(LlmConfigForm.toConfig(saved, sameHost).apiKey()).isEqualTo("enc:v2:stored");
        assertThatThrownBy(() -> LlmConfigForm.toConfig(saved, newHost))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(LlmConfigService.KEY_FOR_NEW_BASE_URL);
        assertThat(LlmConfigForm.toConfig(saved, newHostNewKey).apiKey()).isEqualTo("sk-typed");

        LlmConfig atDefault = LlmConfig.of("claude", StandardLlmModelProvider.ANTHROPIC, "claude").withApiKey("enc:v2:k");
        assertThat(LlmConfigForm.toConfig(atDefault, Map.of("name", "claude", "provider", "ANTHROPIC",
                "model", "claude", "apiKey", LlmConfigForm.MASK_MEANING_KEEP_THE_KEY)).apiKey())
                .as("a blank base URL is the provider's default, where the key went before").isEqualTo("enc:v2:k");
        assertThatThrownBy(() -> LlmConfigForm.toConfig(atDefault, Map.of("name", "claude", "provider", "OPENAI",
                "model", "gpt", "apiKey", LlmConfigForm.MASK_MEANING_KEEP_THE_KEY)))
                .as("another provider is another host").hasMessage(LlmConfigService.KEY_FOR_NEW_BASE_URL);
    }
}
