package ai.mindconnect.agent.quarkus.admin.app;

import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.plugin.Plugin;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/** Embeds without a model: a text about containers points one way, every other text another. */
@Singleton
public class FixedVectorEmbedding {

    @Produces
    @Singleton
    Plugin fixedVectorEmbeddingGateway() {
        return Plugin.of("test-fixed-vector-embedding", registry -> registry.decorate(LlmEmbeddingGateway.class,
                gateway -> request -> request.texts().stream()
                        .map(text -> text.contains("container") ? new float[]{1f, 0f, 0f} : new float[]{0f, 0f, 1f})
                        .toList()));
    }
}
