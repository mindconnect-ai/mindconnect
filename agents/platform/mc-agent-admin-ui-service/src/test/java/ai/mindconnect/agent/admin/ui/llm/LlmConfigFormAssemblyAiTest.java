package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.agent.admin.ui.llm.LlmConfigFormComponent.BaseSetting;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigFormComponent.ModelChoice;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.catalog.ModelListing;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiFieldGroup;
import ai.mindconnect.ui.model.UiNode;
import okhttp3.OkHttpClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AssemblyAI in the config form: offered as a provider of speech-to-text configs only, without a
 * prefilled endpoint since the model picks it, its models in a dropdown, and only the language among its parameters.
 */
class LlmConfigFormAssemblyAiTest {

    private static final String FORM = "llm-config-new";

    private static UiField field(UiFieldGroup group, String id) {
        for (UiNode node : group.getContent()) {
            if (node instanceof UiField f && id.equals(f.getId())) return f;
        }
        return null;
    }

    private static List<String> optionValues(UiField field) {
        return field.getOptions().stream().map(UiField.Option::getValue).toList();
    }

    @Test
    void assemblyAiIsOfferedForSpeechToTextOnly() {
        UiFieldGroup speech = LlmConfigFormComponent.baseGroup(new BaseSetting("SPEECH_TO_TEXT", null,
                null, null, null), FORM, null, ModelChoice.none());
        UiFieldGroup chat = LlmConfigFormComponent.baseGroup(new BaseSetting("CHAT", null,
                null, null, null), FORM, null, ModelChoice.none());

        assertThat(optionValues(field(speech, "provider"))).contains("ASSEMBLYAI", "OPENAI");
        assertThat(optionValues(field(chat, "provider"))).contains("OPENAI").doesNotContain("ASSEMBLYAI");
    }

    @Test
    void aPickedAssemblyAiStaysSelectableWhenTheTypeChanges() {
        UiFieldGroup chat = LlmConfigFormComponent.baseGroup(new BaseSetting("CHAT", "ASSEMBLYAI",
                null, null, null), FORM, null, ModelChoice.none());

        assertThat(optionValues(field(chat, "provider"))).contains("ASSEMBLYAI");
    }

    @Test
    void assemblyAiComesWithItsEndpointAndItsModels() {
        ModelListing<ProviderModelCatalog.Model> models = new ProviderModelCatalog(new OkHttpClient(), new ObjectMapper())
                .fetch(LlmConfig.of("assemblyai", StandardLlmModelProvider.ASSEMBLYAI, "assemblyai-stt-3-7")
                        .withType(LlmConfigType.SPEECH_TO_TEXT));

        UiFieldGroup group = LlmConfigFormComponent.baseGroup(new BaseSetting("SPEECH_TO_TEXT", "ASSEMBLYAI",
                null, null, null), FORM, null, ModelChoice.ofRemote(models));

        assertThat(field(group, "baseUrl").getValue()).as("the model's interface decides the host").isNull();
        assertThat(optionValues(field(group, "model"))).contains("universal-3-6-pro", "assemblyai-stt-3-7", "universal-2");
        assertThat(field(group, "apiKey")).as("a key is needed for the calls").isNotNull();
        assertThat(StandardLlmModelProvider.ASSEMBLYAI.additionalParams(LlmConfigType.SPEECH_TO_TEXT))
                .extracting(spec -> spec.key()).containsExactly("language");
    }
}
