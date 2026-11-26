package ai.mindconnect.llm.providers.standard;

import ai.mindconnect.llm.management.api.domain.StandardLlmProvider;
import ai.mindconnect.llm.providers.TestJson;
import ai.mindconnect.llm.providers.anthropic.ClaudeGateway;
import ai.mindconnect.llm.providers.openai.OpenAiCompatibleGateway;
import ai.mindconnect.llm.providers.openai.OpenAiResponsesGateway;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LlmStandardProvidersTest {

    private final LlmStandardProviders standard = new LlmStandardProviders(new OkHttpClient(), TestJson.MAPPER);

    @Test
    void everyProviderHasAChatGateway() {
        assertThat(standard.chatGateway()).containsOnlyKeys(StandardLlmProvider.values());
    }

    @Test
    void openAiSpeaksTheResponsesApiAndAProviderWithoutItsOwnProtocolTheCompatibleOne() {
        assertThat(standard.chatGateway().get(StandardLlmProvider.OPENAI)).isInstanceOf(OpenAiResponsesGateway.class);
        assertThat(standard.chatGateway().get(StandardLlmProvider.ANTHROPIC)).isInstanceOf(ClaudeGateway.class);
        assertThat(standard.chatGateway().get(StandardLlmProvider.LM_STUDIO)).isInstanceOf(OpenAiCompatibleGateway.class);
    }

    @Test
    void closeShutsTheClientDown() {
        OkHttpClient http = new OkHttpClient();
        LlmStandardProviders own = new LlmStandardProviders(http, TestJson.MAPPER);

        own.close();

        assertThat(http.dispatcher().executorService().isShutdown()).isTrue();
    }

    @Test
    void createNeedsNothingFromTheCaller() {
        try (LlmStandardProviders created = LlmStandardProviders.create()) {
            assertThat(created.chatGateway()).containsOnlyKeys(StandardLlmProvider.values());
        }
    }
}
