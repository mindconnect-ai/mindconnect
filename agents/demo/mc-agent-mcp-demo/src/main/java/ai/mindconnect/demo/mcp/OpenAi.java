package ai.mindconnect.demo.mcp;

import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.management.api.domain.LlmConfig;

/** The model the demo asks: one OpenAI config, {@value #CONFIG}, through our models. */
final class OpenAi {

    private OpenAi() {
    }

    /** The key from {@code OPENAI_API_KEY} in the environment or the repository's {@code mc.env}. */
    static LlmConfig config() {
        return LlmConfig.openAi("gpt-5.4-mini", McEnv.get("OPENAI_API_KEY", ""));
    }
}
