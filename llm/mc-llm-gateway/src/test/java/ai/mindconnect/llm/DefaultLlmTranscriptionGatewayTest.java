package ai.mindconnect.llm;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import java.util.Map;
import ai.mindconnect.llm.management.adapter.secret.LlmConfigResolver;

import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.gateway.service.DefaultLlmTranscriptionGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.llm.model.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Routing a transcription by config name: the alias a caller may name, the
 * config it lands on, and the two ways a name can be wrong.
 */
class DefaultLlmTranscriptionGatewayTest {

    private static final LlmTranscriptionGatewayRequest RECORDING = LlmTranscriptionGatewayRequest.of("whisper",
            "audio".getBytes(StandardCharsets.UTF_8), "speech.webm", "audio/webm");

    private LlmConfigRepository repository;
    private DefaultLlmTranscriptionGateway service;
    private final AtomicReference<LlmTranscriptionModelRequest> used = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        repository = new InMemoryLlmConfigRepository(TenantScope.local());
        repository.save(LlmConfig.of("whisper", StandardLlmModelProvider.OPENAI, "whisper-1")
                .withType(LlmConfigType.SPEECH_TO_TEXT)
                .withBaseUrl("https://api.openai.com")
                .withApiKey("key"));

        LlmTranscriptionModel transcriptionModel = (endpoint, request) -> {
            used.set(request);
            return LlmTranscriptionResult.of("what the model heard");
        };
        service = new DefaultLlmTranscriptionGateway(repository,
                DefaultLlmSpeechGatewayTest.forEveryProvider(transcriptionModel), new LlmConfigResolver(EnvVarResolver.of(Map.of()), SecretCipher.noEncryption()));
    }

    @Test
    void theNamedConfigReachesTheModel() {
        LlmTranscriptionResult result = service.transcribe(RECORDING.withConfigName("whisper"));

        assertThat(result.text()).isEqualTo("what the model heard");
        assertThat(used.get().model()).isEqualTo("whisper-1");
    }

    @Test
    void anAliasIsFollowedToTheConfigBehindIt() {
        repository.save(LlmConfig.alias("speech-to-text", "whisper"));

        service.transcribe(RECORDING.withConfigName("speech-to-text"));

        // The alias carries no provider or model — what arrives at the
        // model has to be the config it points at.
        assertThat(used.get().model()).isEqualTo("whisper-1");
    }

    @Test
    void aConfigOfAProviderWithATranscriptionModelOfItsOwnGoesToThatModel() {
        AtomicReference<LlmTranscriptionModelRequest> usedByOwn = new AtomicReference<>();
        LlmTranscriptionModel assemblyAi = (endpoint, request) -> {
            usedByOwn.set(request);
            return LlmTranscriptionResult.of("what AssemblyAI heard");
        };
        DefaultLlmTranscriptionGateway routing = new DefaultLlmTranscriptionGateway(repository,
                Map.of(new LlmModelProviderId(StandardLlmModelProvider.ASSEMBLYAI.id()), assemblyAi),
                new LlmConfigResolver(EnvVarResolver.of(Map.of()), SecretCipher.noEncryption()));
        repository.save(LlmConfig.of("assemblyai", StandardLlmModelProvider.ASSEMBLYAI, "universal-2")
                .withType(LlmConfigType.SPEECH_TO_TEXT)
                .withApiKey("key"));

        LlmTranscriptionResult result = routing.transcribe(RECORDING.withConfigName("assemblyai"));

        assertThat(result.text()).isEqualTo("what AssemblyAI heard");
        assertThat(usedByOwn.get().model()).isEqualTo("universal-2");
        assertThatThrownBy(() -> routing.transcribe(RECORDING.withConfigName("whisper")))
                .as("no model for the other providers")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No transcription model serves provider OPENAI");
    }

    @Test
    void anUnknownNameIsNotFound() {
        assertThatThrownBy(() -> service.transcribe(RECORDING.withConfigName("nobody")))
                .isInstanceOf(UnknownLlmConfigException.class)
                .hasMessageContaining("nobody");
    }

    @Test
    void aChatConfigIsRefusedBeforeTheCall() {
        repository.save(LlmConfig.of("local", StandardLlmModelProvider.LM_STUDIO, "gpt-oss")
                .withBaseUrl("http://localhost:1234"));

        assertThatThrownBy(() -> service.transcribe(RECORDING.withConfigName("local")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not a speech-to-text one");
        assertThat(used.get()).as("nothing reached the model").isNull();
    }
}
