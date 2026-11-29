package ai.mindconnect.demo.mcp;

import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/** The model the demo asks: one OpenAI config, {@value #CONFIG}, through our models. */
final class OpenAi {

    private OpenAi() {
    }

    /** The key from {@code OPENAI_API_KEY} in the environment or the repository's {@code mc.env}. */
    static LlmConfig config() {
        return LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(McEnv.get("OPENAI_API_KEY", ""))
                .build();
    }
}
