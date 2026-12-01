package ai.mindconnect.llm.gateway.app;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Puts an OpenAI chat, embedding and transcription config into one namespace on
 * start, so a fresh database has something to call. A config already there by
 * name is left as it is: an edit made through the API survives a restart. The
 * key is the placeholder {@code ${OPENAI_API_KEY}}, resolved per call from the
 * environment, so no secret lands in the database.
 */
@Component
class OpenAiConfigSeed implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OpenAiConfigSeed.class);
    private static final String KEY = "${OPENAI_API_KEY}";

    private final LlmConfigRepository llmConfigRepository;
    private final ThreadBoundLlmScopeSupplier scope;
    private final String namespace;

    OpenAiConfigSeed(LlmConfigRepository llmConfigRepository, ThreadBoundLlmScopeSupplier scope,
                     @Value("${mindconnect.llm.seed-namespace:default}") String namespace) {
        this.llmConfigRepository = llmConfigRepository;
        this.scope = scope;
        this.namespace = namespace;
    }

    @Override
    public void run(ApplicationArguments args) {
        scope.runIn(namespace, () -> {
            for (LlmConfig config : seeds()) {
                if (llmConfigRepository.findByName(config.name()).isEmpty()) {
                    llmConfigRepository.save(config);
                    log.info("Seeded LLM config '{}' ({}) in namespace '{}'", config.name(), config.model(), namespace);
                }
            }
        });
    }

    private static List<LlmConfig> seeds() {
        String baseUrl = StandardLlmModelProvider.OPENAI.defaultBaseUrl();
        return List.of(
                LlmConfig.builder()
                        .name("openai-chat")
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(KEY)
                        .build(),
                new LlmConfig(LlmConfigId.random(), "openai-embedding", StandardLlmModelProvider.OPENAI,
                        "text-embedding-3-small", baseUrl, KEY, 0.0, 0, Map.of(), null, false, null,
                        null, null, LlmConfigType.EMBEDDING, null, List.of(), null),
                LlmConfig.builder()
                        .name("openai-transcription")
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-4o-mini-transcribe")
                        .baseUrl(baseUrl)
                        .apiKey(KEY)
                        .type(LlmConfigType.SPEECH_TO_TEXT)
                        .build());
    }
}
