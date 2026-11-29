package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.standard.LiveChatModelContract;
import ai.mindconnect.llm.model.standard.LiveTestEnvironment;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import org.junit.jupiter.api.condition.EnabledIf;

import java.util.Map;

/**
 * {@link OpenAiResponsesChatModel} against api.openai.com over the Responses API —
 * see {@link LiveTestEnvironment}. Reasoning stays low so the answer fits the token budget.
 */
@EnabledIf("enabled")
class OpenAiResponsesChatModelLiveTest extends LiveChatModelContract {

    static boolean enabled() {
        return LiveTestEnvironment.enabled("OPENAI_API_KEY");
    }

    @Override
    protected LlmChatModel chatModel() {
        return new OpenAiResponsesChatModel(httpClient(), TestJson.MAPPER);
    }

    @Override
    protected Target target() {
        return target("https://api.openai.com", LiveTestEnvironment.openAiModel(), LiveTestEnvironment.apiKey("OPENAI_API_KEY"),
                Map.of("reasoning_effort", "low"));
    }
}
