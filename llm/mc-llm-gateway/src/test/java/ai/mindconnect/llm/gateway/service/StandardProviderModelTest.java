package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The providers an admin picks from and the providers our models serve are two lists
 * in two modules, since the models know nothing of the management API; the gateway,
 * which knows both, holds them together.
 */
class StandardProviderModelTest {

    @Test
    void every_provider_an_admin_can_pick_has_one_of_our_chat_models() {
        try (LlmStandardModelBundle bundle = new LlmStandardModelBundle(new OkHttpClient(),
                new ObjectMapper())) {
            assertThat(bundle.chatModel().keySet()).extracting(Object::toString)
                    .containsExactlyInAnyOrder(Arrays.stream(StandardLlmModelProvider.values())
                            .map(StandardLlmModelProvider::id).toArray(String[]::new));
        }
    }

    @Test
    void both_lists_name_the_same_providers() {
        assertThat(Arrays.stream(StandardLlmModelProviderId.values()).map(Enum::name))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(StandardLlmModelProvider.values())
                        .map(StandardLlmModelProvider::id).toList());
    }
}
