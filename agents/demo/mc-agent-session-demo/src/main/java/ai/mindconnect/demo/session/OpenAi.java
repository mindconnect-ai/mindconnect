package ai.mindconnect.demo.session;

import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmGatewayBundle;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle;
import ai.mindconnect.llm.builder.LlmGatewayBuilder;

/** The model every demo here asks: one OpenAI config, {@value #CONFIG}, through our models. */
final class OpenAi {

    static final String CONFIG = "openai-mini";

    private OpenAi() {
    }

    /** The key from {@code OPENAI_API_KEY} in the environment or the repository's {@code mc.env}. */
    static LlmGatewayBundle llmGatewayBundle() {
        return new LlmGatewayBuilder()
                .modelBundle(LlmStandardModelBundle.create())
                .configRepository(InMemoryLlmConfigRepository.of(
                        LlmConfig.builder()
                                .name(CONFIG)
                                .provider(StandardLlmModelProvider.OPENAI)
                                .model("gpt-5.4-mini")
                                .apiKey(McEnv.get("OPENAI_API_KEY", ""))
                                .build()))
                .build();
    }
}
