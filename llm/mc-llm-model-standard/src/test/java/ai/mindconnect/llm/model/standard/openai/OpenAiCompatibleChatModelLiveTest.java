package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.standard.LiveChatModelContract;
import ai.mindconnect.llm.model.standard.LiveTestEnvironment;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import org.junit.jupiter.api.condition.EnabledIf;

import java.util.Map;

/**
 * {@link OpenAiCompatibleChatModel} against api.openai.com over Chat Completions —
 * see {@link LiveTestEnvironment}. Reasoning stays low so the answer fits the token budget.
 */
@EnabledIf("enabled")
class OpenAiCompatibleChatModelLiveTest extends LiveChatModelContract {

    static boolean enabled() {
        return LiveTestEnvironment.enabled("OPENAI_API_KEY");
    }

    @Override
    protected LlmChatModel chatModel() {
        return new OpenAiCompatibleChatModel(httpClient(), TestJson.MAPPER,
                StandardLlmModelProviderId.OPENAI_CHAT_COMPLETIONS.id());
    }

    @Override
    protected Target target() {
        return target("https://api.openai.com", LiveTestEnvironment.openAiModel(),
                LiveTestEnvironment.apiKey("OPENAI_API_KEY"), Map.of("reasoning_effort", "low"));
    }
}
