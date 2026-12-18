package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.assemblyai.AssemblyAiModelBundle;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.standard.bundle.StandardLlmModelBundle;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The providers an admin picks from and the providers our models serve are two lists
 * in two modules, since the models know nothing of the management API; the gateway,
 * which knows both, holds them together. A provider that only transcribes and speaks (AssemblyAI) has
 * no chat model; its transcription and speech models are in a module of its own.
 */
class StandardProviderModelTest {

    @Test
    void every_provider_an_admin_can_pick_for_chat_has_one_of_our_chat_models() {
        try (StandardLlmModelBundle bundle = new StandardLlmModelBundle(new OkHttpClient(),
                new ObjectMapper())) {
            assertThat(bundle.chatModels().keySet()).extracting(Object::toString)
                    .containsExactlyInAnyOrder(chatProviderIds());
        }
    }

    @Test
    void both_lists_name_the_same_chat_providers() {
        assertThat(Arrays.stream(StandardLlmModelProviderId.values()).map(Enum::name))
                .containsExactlyInAnyOrder(chatProviderIds());
    }

    @Test
    void the_provider_that_only_transcribes_and_speaks_has_its_models_in_the_assemblyai_bundle() {
        assertThat(StandardLlmModelProvider.ASSEMBLYAI.serves(LlmConfigType.CHAT)).isFalse();
        assertThat(StandardLlmModelProvider.ASSEMBLYAI.serves(LlmConfigType.EMBEDDING)).isFalse();
        assertThat(StandardLlmModelProvider.ASSEMBLYAI.serves(LlmConfigType.SPEECH_TO_TEXT)).isTrue();
        assertThat(StandardLlmModelProvider.ASSEMBLYAI.serves(LlmConfigType.TEXT_TO_SPEECH)).isTrue();
        try (AssemblyAiModelBundle bundle = AssemblyAiModelBundle.create()) {
            assertThat(bundle.transcriptionModels())
                    .containsOnlyKeys(new LlmModelProviderId(StandardLlmModelProvider.ASSEMBLYAI.id()));
            assertThat(bundle.speechModels())
                    .containsOnlyKeys(new LlmModelProviderId(StandardLlmModelProvider.ASSEMBLYAI.id()));
            assertThat(bundle.chatModels()).isEmpty();
        }
    }

    private static String[] chatProviderIds() {
        return Arrays.stream(StandardLlmModelProvider.values())
                .filter(provider -> provider.serves(LlmConfigType.CHAT))
                .map(StandardLlmModelProvider::id).toArray(String[]::new);
    }
}
