package ai.mindconnect.llm;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import java.util.Map;
import ai.mindconnect.llm.adapter.env.LlmConfigResolver;

import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import ai.mindconnect.llm.gateway.api.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmConfigType;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.gateway.api.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.model.api.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.api.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.model.api.port.out.LlmTranscriptionModel;
import ai.mindconnect.llm.gateway.service.DefaultLlmTranscriptionGateway;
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

    private static final LlmTranscriptionGatewayRequest RECORDING = LlmTranscriptionGatewayRequest.of(
            "audio".getBytes(StandardCharsets.UTF_8), "speech.webm", "audio/webm");

    private LlmConfigRepository repository;
    private DefaultLlmTranscriptionGateway service;
    private final AtomicReference<LlmTranscriptionModelRequest> used = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        repository = new InMemoryLlmConfigRepository(LlmScopeSupplier.local());
        repository.save(LlmConfig.builder()
                .name("whisper")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("whisper-1")
                .baseUrl("https://api.openai.com")
                .apiKey("key")
                .type(LlmConfigType.SPEECH_TO_TEXT)
                .build());

        LlmTranscriptionModel transcriptionModel = (endpoint, request) -> {
            used.set(request);
            return LlmTranscriptionResult.of("what the model heard");
        };
        service = new DefaultLlmTranscriptionGateway(repository, transcriptionModel, new LlmConfigResolver(EnvVarResolver.of(Map.of()), EncryptionHelper.noEncryption()));
    }

    @Test
    void theNamedConfigReachesTheModel() {
        LlmTranscriptionResult result = service.transcribe("whisper", RECORDING);

        assertThat(result.text()).isEqualTo("what the model heard");
        assertThat(used.get().model()).isEqualTo("whisper-1");
    }

    @Test
    void anAliasIsFollowedToTheConfigBehindIt() {
        repository.save(LlmConfig.alias("speech-to-text", "whisper"));

        service.transcribe("speech-to-text", RECORDING);

        // The alias carries no provider or model — what arrives at the
        // model has to be the config it points at.
        assertThat(used.get().model()).isEqualTo("whisper-1");
    }

    @Test
    void anUnknownNameIsNotFound() {
        assertThatThrownBy(() -> service.transcribe("nobody", RECORDING))
                .isInstanceOf(UnknownLlmConfigException.class)
                .hasMessageContaining("nobody");
    }

    @Test
    void aChatConfigIsRefusedBeforeTheCall() {
        repository.save(LlmConfig.builder()
                .name("local")
                .provider(StandardLlmModelProvider.LM_STUDIO)
                .model("gpt-oss")
                .baseUrl("http://localhost:1234")
                .build());

        assertThatThrownBy(() -> service.transcribe("local", RECORDING))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not a speech-to-text one");
        assertThat(used.get()).as("nothing reached the model").isNull();
    }
}
