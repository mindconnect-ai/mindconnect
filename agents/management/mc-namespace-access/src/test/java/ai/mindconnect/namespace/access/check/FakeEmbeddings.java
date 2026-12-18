package ai.mindconnect.namespace.access.check;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.vectorstore.service.EmbeddingModelResolver;

import java.util.List;
import java.util.Optional;

/** Embedding services without a model: every config exists, a text about containers points one way, any other another. */
public final class FakeEmbeddings {

    private FakeEmbeddings() {
    }

    public static LlmEmbeddingGateway gateway() {
        return request -> request.texts().stream()
                .map(t -> t.contains("container") ? new float[]{1f, 0f, 0f} : new float[]{0f, 0f, 1f})
                .toList();
    }

    public static LlmConfigRepository configs(Runnable onLookup) {
        return new LlmConfigRepository() {
            @Override public Optional<LlmConfig> findById(LlmConfigId id) { return Optional.empty(); }
            @Override public Optional<LlmConfig> findByName(String name) {
                onLookup.run();
                return Optional.of(LlmConfig.of(name, StandardLlmModelProvider.LM_STUDIO, "fake-model")
                        .withBaseUrl("http://unused"));
            }
            @Override public List<LlmConfig> findAll() { return List.of(); }
            @Override public void save(LlmConfig config) { }
            @Override public void deleteById(LlmConfigId id) { }
        };
    }

    public static EmbeddingModelResolver resolver() {
        LlmEmbeddingGateway gateway = gateway();
        LlmConfigRepository configs = configs(() -> { });
        return new EmbeddingModelResolver(() -> gateway, () -> configs, EnvVarResolver::system);
    }
}
