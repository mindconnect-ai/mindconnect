package ai.mindconnect.demo.loop.tools;

import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/** The model every demo here asks: one OpenAI config, through our models. */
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
