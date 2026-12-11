package ai.mindconnect.llm;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.gateway.service.DefaultLlmSpeechGateway;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.secret.LlmConfigResolver;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmSpeechModelRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;
import ai.mindconnect.scope.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Routing speech by config name: aliases followed, the wrong config type refused before the provider sees it. */
class DefaultLlmSpeechGatewayTest {

    private LlmConfigRepository repository;
    private DefaultLlmSpeechGateway gateway;
    private final AtomicReference<LlmSpeechModelRequest> used = new AtomicReference<>();
    private final AtomicReference<LlmModelEndpoint> endpoint = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        repository = new InMemoryLlmConfigRepository(TenantScope.local());
        repository.save(LlmConfig.of("openai-tts", StandardLlmModelProvider.OPENAI, "gpt-4o-mini-tts")
                .withType(LlmConfigType.TEXT_TO_SPEECH)
                .withBaseUrl("https://api.openai.com")
                .withApiKey("key")
                .withAdditionalParams(Map.of("voice", "nova", "instructions", "warm")));

        LlmSpeechModel speechModel = (at, request) -> {
            endpoint.set(at);
            used.set(request);
            return new LlmSpeechResult(request.text().getBytes(StandardCharsets.UTF_8), "audio/mpeg");
        };
        gateway = new DefaultLlmSpeechGateway(repository, speechModel,
                new LlmConfigResolver(EnvVarResolver.of(Map.of()), SecretCipher.noEncryption()));
    }

    @Test
    void the_config_behind_an_alias_reaches_the_model() {
        repository.save(LlmConfig.alias("text-to-speech", "openai-tts"));

        LlmSpeechResult result = gateway.synthesize(LlmSpeechGatewayRequest.of("text-to-speech", "Hallo"));

        assertThat(result.contentType()).isEqualTo("audio/mpeg");
        assertThat(used.get().model()).isEqualTo("gpt-4o-mini-tts");
        assertThat(endpoint.get().apiKey()).isEqualTo("key");
    }

    @Test
    void the_configured_voice_applies_unless_the_request_names_one() {
        gateway.synthesize(LlmSpeechGatewayRequest.of("openai-tts", "Hallo"));
        assertThat(used.get().voice()).isEqualTo("nova");
        assertThat(used.get().format()).isNull();
        assertThat(used.get().additionalParams().text("instructions")).isEqualTo("warm");

        gateway.synthesize(new LlmSpeechGatewayRequest("openai-tts", "Hallo", "onyx", "opus"));
        assertThat(used.get().voice()).isEqualTo("onyx");
        assertThat(used.get().format()).isEqualTo("opus");
    }

    @Test
    void a_config_of_another_type_is_refused_before_the_call() {
        repository.save(LlmConfig.of("gpt", StandardLlmModelProvider.OPENAI, "gpt-4o").withApiKey("key"));

        assertThatThrownBy(() -> gateway.synthesize(LlmSpeechGatewayRequest.of("gpt", "Hallo")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not a text-to-speech one");
        assertThat(used.get()).as("nothing reached the model").isNull();
    }

    @Test
    void an_unknown_name_is_not_found() {
        assertThatThrownBy(() -> gateway.synthesize(LlmSpeechGatewayRequest.of("nothing", "Hallo")))
                .isInstanceOf(UnknownLlmConfigException.class)
                .hasMessageContaining("nothing");
    }
}
