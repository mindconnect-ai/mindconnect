package ai.mindconnect.demo.sdk;

import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

/** The model every demo here asks: one OpenAI config, {@value #CONFIG}, through our providers. */
final class OpenAi {

    static final String CONFIG = "openai-mini";

    private OpenAi() {
    }

    /** The key from {@code OPENAI_API_KEY} in the environment or the repository's {@code mc.env}. */
    static String key() {
        return McEnv.get("OPENAI_API_KEY", "");
    }

    /** The runtime assembled by hand, for the demos that show the long way. */
    static LlmRuntime llmRuntime() {
        return LlmRuntime.builder()
                .gatewayProvider(LlmStandardProviders.create())
                .configRepository(InMemoryLlmConfigRepository.of(LlmConfig.openAi(CONFIG, "gpt-5.4-mini", key())))
                .build();
    }
}
