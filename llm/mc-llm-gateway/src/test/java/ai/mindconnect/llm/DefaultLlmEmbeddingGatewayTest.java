package ai.mindconnect.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.adapter.secret.LlmConfigResolver;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.domain.LlmEmbeddingGatewayRequest;
import ai.mindconnect.llm.gateway.service.DefaultLlmEmbeddingGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The config type an embedding accepts: an embedding config, and a CHAT one as old or hand-made
 * data may carry it; a speech-to-text config is refused before the provider is called.
 */
class DefaultLlmEmbeddingGatewayTest {

    private LlmConfigRepository repository;
    private DefaultLlmEmbeddingGateway gateway;
    private final List<String> models = new ArrayList<>();

    @BeforeEach
    void setUp() {
        repository = new InMemoryLlmConfigRepository(TenantScope.local());
        LlmEmbeddingModel model = (endpoint, request) -> {
            models.add(request.model());
            return request.texts().stream().map(text -> new float[] {1f}).toList();
        };
        gateway = new DefaultLlmEmbeddingGateway(repository, DefaultLlmSpeechGatewayTest.forEveryProvider(model),
                new LlmConfigResolver(EnvVarResolver.of(Map.of()), SecretCipher.noEncryption()));
    }

    private void save(String name, LlmConfigType type) {
        repository.save(LlmConfig.of(name, StandardLlmModelProvider.OPENAI, name + "-model")
                .withType(type)
                .withBaseUrl("https://api.openai.com")
                .withApiKey("key"));
    }

    @Test
    void an_embedding_config_embeds() {
        save("embeddings", LlmConfigType.EMBEDDING);

        assertThat(gateway.embed(LlmEmbeddingGatewayRequest.of("embeddings", List.of("a", "b")))).hasSize(2);
        assertThat(models).containsExactly("embeddings-model");
    }

    @Test
    void a_chat_config_still_embeds_because_old_data_reads_as_chat() {
        save("old-embeddings", LlmConfigType.CHAT);

        gateway.embed(LlmEmbeddingGatewayRequest.of("old-embeddings", List.of("a")));
        gateway.embed(LlmEmbeddingGatewayRequest.of("old-embeddings", List.of("b")));

        assertThat(models).containsExactly("old-embeddings-model", "old-embeddings-model");
    }

    @Test
    void a_speech_to_text_config_is_refused_before_the_call() {
        save("whisper", LlmConfigType.SPEECH_TO_TEXT);

        assertThatThrownBy(() -> gateway.embed(LlmEmbeddingGatewayRequest.of("whisper", List.of("a"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("whisper")
                .hasMessageContaining("not an embedding one");
        assertThat(models).isEmpty();
    }
}
