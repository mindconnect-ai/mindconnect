package ai.mindconnect.llm.model.standard.gemini;

import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.standard.LiveChatModelContract;
import ai.mindconnect.llm.model.standard.LiveTestEnvironment;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import org.junit.jupiter.api.condition.EnabledIf;

import java.util.Map;

/** {@link GeminiChatModel} against generativelanguage.googleapis.com — see {@link LiveTestEnvironment}. */
@EnabledIf("enabled")
class GeminiChatModelLiveTest extends LiveChatModelContract {

    static boolean enabled() {
        return LiveTestEnvironment.enabled("GEMINI_API_KEY");
    }

    @Override
    protected LlmChatModel chatModel() {
        return new GeminiChatModel(httpClient(), TestJson.MAPPER);
    }

    @Override
    protected Target target() {
        return target("https://generativelanguage.googleapis.com", LiveTestEnvironment.geminiModel(), LiveTestEnvironment.apiKey("GEMINI_API_KEY"),
                Map.of());
    }
}
