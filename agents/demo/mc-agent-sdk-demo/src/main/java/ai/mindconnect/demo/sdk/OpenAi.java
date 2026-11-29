package ai.mindconnect.demo.sdk;

import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.management.api.domain.LlmConfig;

/** The model every demo here asks: one OpenAI config, {@value #CONFIG}, through our models. */
final class OpenAi {

    static final String CONFIG = "openai-mini";

    private OpenAi() {
    }

    /** The key from {@code OPENAI_API_KEY} in the environment or the repository's {@code mc.env}. */
    static String key() {
        return McEnv.get("OPENAI_API_KEY", "");
    }

    /** The config the agents of these demos name, {@value #CONFIG}. */
    static LlmConfig config() {
        return LlmConfig.openAi(CONFIG, "gpt-5.4-mini", key());
    }
}
