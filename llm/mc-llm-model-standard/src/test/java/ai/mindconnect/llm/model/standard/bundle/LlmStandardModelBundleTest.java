package ai.mindconnect.llm.model.standard.bundle;

import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.standard.anthropic.ClaudeChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiCompatibleChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiResponsesChatModel;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class LlmStandardModelBundleTest {

    private final LlmStandardModelBundle standard = new LlmStandardModelBundle(new OkHttpClient(), TestJson.MAPPER);

    @Test
    void everyProviderHasAChatModel() {
        assertThat(standard.chatModel()).containsOnlyKeys(everyStandardProvider());
    }

    @Test
    void openAiSpeaksTheResponsesApiAndAProviderWithoutItsOwnProtocolTheCompatibleOne() {
        assertThat(standard.chatModel().get(StandardLlmModelProviderId.OPENAI.id())).isInstanceOf(OpenAiResponsesChatModel.class);
        assertThat(standard.chatModel().get(StandardLlmModelProviderId.ANTHROPIC.id())).isInstanceOf(ClaudeChatModel.class);
        assertThat(standard.chatModel().get(StandardLlmModelProviderId.LM_STUDIO.id())).isInstanceOf(OpenAiCompatibleChatModel.class);
    }

    @Test
    void closeShutsTheClientDown() {
        OkHttpClient http = new OkHttpClient();
        LlmStandardModelBundle own = new LlmStandardModelBundle(http, TestJson.MAPPER);

        own.close();

        assertThat(http.dispatcher().executorService().isShutdown()).isTrue();
    }

    @Test
    void createNeedsNothingFromTheCaller() {
        try (LlmStandardModelBundle created = LlmStandardModelBundle.create()) {
            assertThat(created.chatModel()).containsOnlyKeys(everyStandardProvider());
        }
    }

    private static LlmModelProviderId[] everyStandardProvider() {
        return Arrays.stream(StandardLlmModelProviderId.values()).map(StandardLlmModelProviderId::id)
                .toArray(LlmModelProviderId[]::new);
    }
}
