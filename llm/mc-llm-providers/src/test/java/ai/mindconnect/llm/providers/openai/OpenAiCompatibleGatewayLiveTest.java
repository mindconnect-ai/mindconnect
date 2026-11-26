package ai.mindconnect.llm.providers.openai;

import ai.mindconnect.llm.providers.TestJson;
import ai.mindconnect.llm.providers.LiveChatGatewayContract;
import ai.mindconnect.llm.providers.LiveTestEnvironment;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmProvider;
import ai.mindconnect.llm.provider.spi.port.out.LlmGateway;
import org.junit.jupiter.api.condition.EnabledIf;

import java.util.Map;

/**
 * {@link OpenAiCompatibleGateway} against api.openai.com over Chat Completions —
 * see {@link LiveTestEnvironment}. Reasoning stays low so the answer fits the token budget.
 */
@EnabledIf("enabled")
class OpenAiCompatibleGatewayLiveTest extends LiveChatGatewayContract {

    static boolean enabled() {
        return LiveTestEnvironment.enabled("OPENAI_API_KEY");
    }

    @Override
    protected LlmGateway gateway() {
        return new OpenAiCompatibleGateway(httpClient(), TestJson.MAPPER);
    }

    @Override
    protected LlmConfig config() {
        return config(StandardLlmProvider.OPENAI_CHAT_COMPLETIONS, LiveTestEnvironment.openAiModel(),
                LiveTestEnvironment.apiKey("OPENAI_API_KEY"), Map.of("reasoning_effort", "low"));
    }
}
