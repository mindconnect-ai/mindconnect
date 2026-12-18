package ai.mindconnect.llm.builder;

import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmGatewayBundle;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmGatewayBuilderTest {

    private final AtomicReference<LlmModelEndpoint> seen = new AtomicReference<>();

    /** Answers with the model it was called with, and remembers the endpoint it got. */
    private final LlmChatModel echo = (endpoint, request, handler, cancellation, listener) -> {
        seen.set(endpoint);
        handler.accept(new LlmChatStreamChunk.TextDelta(request.model()));
        handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
    };

    private static LlmChatGatewayRequest ask(String configName) {
        return LlmChatGatewayRequest.of(configName, List.of(LlmMessage.user("Hi")));
    }

    @Test
    void aConfigGivenToTheBuilderAnswersThroughItsProvider() {
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .chatModel(StandardLlmModelProvider.OPENAI, echo)
                .configRepository(InMemoryLlmConfigRepository.of(
                        LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")
                                .withApiKey("key"), LlmConfig.alias("default", "mini")))
                .build();

        assertThat(llm.chatGateway().chat(ask("default")).text()).isEqualTo("gpt-5.4-mini");
    }

    @Test
    void secretsResolveFromTheProcessEnvironmentByDefault() {
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .chatModel(StandardLlmModelProvider.OPENAI, echo)
                .configRepository(InMemoryLlmConfigRepository.of(
                        LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")
                                .withApiKey("${MC_LLM_RUNTIME_TEST_UNSET_KEY:from-default}")))
                .build();

        llm.chatGateway().chat(ask("mini"));

        assertThat(seen.get().apiKey()).isEqualTo("from-default");
    }

    @Test
    void anOwnSecretResolverTakesOver() {
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .chatModel(StandardLlmModelProvider.OPENAI, echo)
                .configRepository(InMemoryLlmConfigRepository.of(LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")
                        .withApiKey("${KEY}")))
                .secretResolver(config -> config.withApiKey("from-vault"))
                .build();

        llm.chatGateway().chat(ask("mini"));

        assertThat(seen.get().apiKey()).isEqualTo("from-vault");
    }

    @Test
    void configsSavedThroughTheRuntimeLandInTheRepositoryGivenAndKeepTheirPlaceholder() {
        InMemoryLlmConfigRepository repository = new InMemoryLlmConfigRepository(TenantScope.fixed("tenant"));

        new LlmGatewayBuilder()
                .configRepository(repository)
                .build()
                .configService().save(LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")
                        .withApiKey("${OPENAI_API_KEY}"));

        assertThat(repository.findByName("mini")).get()
                .extracting(LlmConfig::apiKey).isEqualTo("${OPENAI_API_KEY}");
    }

    @Test
    void embeddingWithoutAModelSaysSo() {
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .chatModel(StandardLlmModelProvider.OPENAI, (endpoint, request, handler, cancellation, listener) -> { })
                .build();

        assertThatThrownBy(llm::embeddingGateway).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("embedding model");
    }

    @Test
    void speechWithoutAModelSaysSo() {
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .chatModel(StandardLlmModelProvider.OPENAI, (endpoint, request, handler, cancellation, listener) -> { })
                .build();

        assertThatThrownBy(llm::speechGateway).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("speech model");
    }

    @Test
    void aSpeechModelGivenToTheBuilderSpeaksForATextToSpeechConfig() {
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .speechModel(StandardLlmModelProvider.OPENAI, (endpoint, request) -> new LlmSpeechResult(request.model().getBytes(), "audio/mpeg"))
                .config(LlmConfig.of("voice", StandardLlmModelProvider.OPENAI, "gpt-4o-mini-tts")
                        .withType(LlmConfigType.TEXT_TO_SPEECH).withApiKey("key"))
                .build();

        assertThat(llm.speechGateway().synthesize(LlmSpeechGatewayRequest.of("voice", "Hi")).audio())
                .asString().isEqualTo("gpt-4o-mini-tts");
    }

    @Test
    void aModelBundleWithATranscriptionModelOfOneProviderTranscribesForThatProvidersConfig() {
        LlmTranscriptionModel assemblyAi = (endpoint, request) -> LlmTranscriptionResult.of(request.model());
        LlmModelBundle assemblyAiBundle = new LlmModelBundle() {
            @Override
            public Map<LlmModelProviderId, LlmChatModel> chatModels() {
                return Map.of();
            }

            @Override
            public Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModels() {
                return Map.of(new LlmModelProviderId(StandardLlmModelProvider.ASSEMBLYAI.id()), assemblyAi);
            }
        };
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .modelBundle(assemblyAiBundle)
                .config(LlmConfig.of("assemblyai", StandardLlmModelProvider.ASSEMBLYAI, "assemblyai-stt-3-7")
                        .withType(LlmConfigType.SPEECH_TO_TEXT).withApiKey("key"))
                .build();

        assertThat(llm.transcriptionGateway().transcribe(LlmTranscriptionGatewayRequest.of("assemblyai",
                new byte[]{1}, "speech.webm", "audio/webm")).text()).isEqualTo("assemblyai-stt-3-7");
    }

    @Test
    void aModelBundleWithASpeechModelOfOneProviderSpeaksForThatProvidersConfigAndTheOtherModelForTheRest() {
        LlmSpeechModel assemblyAi = (endpoint, request) -> new LlmSpeechResult("assemblyai".getBytes(), "audio/mpeg");
        LlmModelBundle assemblyAiBundle = new LlmModelBundle() {
            @Override
            public Map<LlmModelProviderId, LlmChatModel> chatModels() {
                return Map.of();
            }

            @Override
            public Map<LlmModelProviderId, LlmSpeechModel> speechModels() {
                return Map.of(new LlmModelProviderId(StandardLlmModelProvider.ASSEMBLYAI.id()), assemblyAi);
            }
        };
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .modelBundle(assemblyAiBundle)
                .speechModel(StandardLlmModelProvider.OPENAI, (endpoint, request) -> new LlmSpeechResult("openai".getBytes(), "audio/mpeg"))
                .config(LlmConfig.of("assemblyai", StandardLlmModelProvider.ASSEMBLYAI, "assemblyai-tts-1-1")
                        .withType(LlmConfigType.TEXT_TO_SPEECH).withApiKey("key"))
                .config(LlmConfig.of("voice", StandardLlmModelProvider.OPENAI, "gpt-4o-mini-tts")
                        .withType(LlmConfigType.TEXT_TO_SPEECH).withApiKey("key"))
                .build();

        assertThat(llm.speechGateway().synthesize(LlmSpeechGatewayRequest.of("assemblyai", "Hi")).audio())
                .asString().isEqualTo("assemblyai");
        assertThat(llm.speechGateway().synthesize(LlmSpeechGatewayRequest.of("voice", "Hi")).audio())
                .asString().isEqualTo("openai");
    }

    @Test
    void theChatModelsOfAModelBundleAnswerAndItIsClosedWithTheRuntime() {
        List<String> closed = new ArrayList<>();
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .modelBundle(modelBundle("standard", closed))
                .configRepository(InMemoryLlmConfigRepository.of(LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")
                        .withApiKey("key")))
                .build();

        assertThat(llm.chatGateway().chat(ask("mini")).text()).isEqualTo("gpt-5.4-mini");
        llm.close();

        assertThat(closed).containsExactly("standard");
    }

    @Test
    void closingClosesTheModelBundlesLastGivenFirst() {
        List<String> closed = new ArrayList<>();
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .modelBundle(modelBundle("standard", closed), modelBundle("own", closed))
                .build();

        llm.close();

        assertThat(closed).containsExactly("own", "standard");
    }

    @Test
    void aFailingCloseStillClosesTheRestAndIsReported() {
        List<String> closed = new ArrayList<>();
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .modelBundle(modelBundle("standard", closed), new LlmModelBundle() {
                    @Override
                    public Map<LlmModelProviderId, LlmChatModel> chatModels() {
                        return Map.of();
                    }

                    @Override
                    public void close() {
                        throw new IllegalStateException("broken");
                    }
                })
                .build();

        assertThatThrownBy(llm::close).isInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("broken");
        assertThat(closed).containsExactly("standard");
    }

    @Test
    void configsGivenToTheBuilderAreKeptInMemory() {
        LlmGatewayBundle llm = new LlmGatewayBuilder()
                .chatModel(StandardLlmModelProvider.OPENAI, echo)
                .config(LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")
                        .withApiKey("key"))
                .build();

        assertThat(llm.chatGateway().chat(ask("mini")).text()).isEqualTo("gpt-5.4-mini");
    }

    @Test
    void configsInMemoryTogetherWithAnotherStoreAreRefused() {
        LlmGatewayBuilder builder = new LlmGatewayBuilder()
                .config(LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")
                        .withApiKey("key"))
                .configRepository(InMemoryLlmConfigRepository.of());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("configService()");
    }

    @Test
    void configsSavedThroughARuntimeOnAConfigDirectoryLandInItsFiles(@TempDir Path directory) {
        new LlmGatewayBuilder().configDirectory(directory).build()
                .configService().save(LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")
                        .withApiKey("key"));

        LlmGatewayBundle reopened = new LlmGatewayBuilder().chatModel(StandardLlmModelProvider.OPENAI, echo)
                .configDirectory(directory).build();
        assertThat(reopened.chatGateway().chat(ask("mini")).text()).isEqualTo("gpt-5.4-mini");
    }

    /**
     * A config file as the stores have always written it — the shape of
     * {@code agents/doc/registry-example/llm-configs/example-default.json}, the provider by its id —
     * reads back unchanged and reaches the model of that provider as an endpoint and a resolved request.
     */
    @Test
    void aStoredConfigFileOfTheFormerFormatReadsAndRoutesTheSame(@TempDir Path directory) throws Exception {
        Path configs = Files.createDirectories(directory.resolve("local/system/llm-configs"));
        Files.writeString(configs.resolve("5b0d6c39-0c4e-4a43-9a43-6f2b3c0e7d11.json"), """
                {
                  "id": "5b0d6c39-0c4e-4a43-9a43-6f2b3c0e7d11",
                  "name": "example-default",
                  "provider": "ANTHROPIC",
                  "model": "claude-sonnet-5",
                  "baseUrl": "https://api.anthropic.com",
                  "apiKey": "${MC_LLM_RUNTIME_TEST_UNSET_KEY:sk-stored}",
                  "defaultTemperature": 0.7,
                  "maxOutputTokens": 8192,
                  "additionalParams": {"thinking": "adaptive"},
                  "contextWindowTokens": 200000,
                  "capabilities": ["TOOL_CALLING", "VISION", "DOCUMENTS"]
                }
                """);
        AtomicReference<LlmChatModelRequest> asked = new AtomicReference<>();
        LlmChatModel anthropic = (endpoint, request, handler, cancellation, listener) -> {
            seen.set(endpoint);
            asked.set(request);
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        };

        try (LlmGatewayBundle llm = new LlmGatewayBuilder().chatModel(StandardLlmModelProvider.ANTHROPIC, anthropic)
                .configDirectory(directory).build()) {
            // Only Anthropic's model is registered: reaching it proves the provider read back by its id.
            llm.chatGateway().chat(ask("example-default"));
        }

        assertThat(seen.get().baseUrl()).isEqualTo("https://api.anthropic.com");
        assertThat(seen.get().apiKey()).isEqualTo("sk-stored");
        assertThat(asked.get().model()).isEqualTo("claude-sonnet-5");
        assertThat(asked.get().temperature()).isEqualTo(0.7);
        assertThat(asked.get().maxOutputTokens()).isEqualTo(8192);
        assertThat(asked.get().additionalParams().text("thinking")).isEqualTo("adaptive");
    }

    @Test
    void ourModelsAreTakenWhenTheirModuleIsThereAndNoOtherModelWasGiven() {
        assertThat(LlmGatewayBuilder.STANDARD_MODEL.isPresent()).as("an optional dependency of this module").isTrue();

        try (LlmGatewayBundle llm = new LlmGatewayBuilder().standardModelBundle()
                .config(LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")
                        .withApiKey("key")).build()) {
            assertThat(llm.chatGateway()).isNotNull();
        }
    }

    /** Serves OpenAI with the echo chat model and notes its name when it is closed. */
    private LlmModelBundle modelBundle(String name, List<String> closed) {
        return new LlmModelBundle() {
            @Override
            public Map<LlmModelProviderId, LlmChatModel> chatModels() {
                return Map.of(new LlmModelProviderId(StandardLlmModelProvider.OPENAI.id()), echo);
            }

            @Override
            public void close() {
                closed.add(name);
            }
        };
    }
}
