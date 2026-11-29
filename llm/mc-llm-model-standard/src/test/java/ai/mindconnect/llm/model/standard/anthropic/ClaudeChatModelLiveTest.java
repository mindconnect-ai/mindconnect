package ai.mindconnect.llm.model.standard.anthropic;

import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.standard.LiveChatModelContract;
import ai.mindconnect.llm.model.standard.LiveTestEnvironment;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import org.junit.jupiter.api.condition.EnabledIf;

import java.util.Map;

/** {@link ClaudeChatModel} against api.anthropic.com — see {@link LiveTestEnvironment}. */
@EnabledIf("enabled")
class ClaudeChatModelLiveTest extends LiveChatModelContract {

    static boolean enabled() {
        return LiveTestEnvironment.enabled("ANTHROPIC_API_KEY");
    }

    @Override
    protected LlmChatModel chatModel() {
        return new ClaudeChatModel(httpClient(), TestJson.MAPPER);
    }

    @Override
    protected Target target() {
        return target("https://api.anthropic.com", LiveTestEnvironment.claudeModel(), LiveTestEnvironment.apiKey("ANTHROPIC_API_KEY"),
                Map.of());
    }
}
