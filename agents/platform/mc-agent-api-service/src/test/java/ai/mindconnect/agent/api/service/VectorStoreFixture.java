package ai.mindconnect.agent.api.service;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

import static org.mockito.Mockito.mock;

/** The vector stores in memory, as the plugin installs them; nothing is embedded. */
public final class VectorStoreFixture {

    private VectorStoreFixture() {
    }

    public static VectorStoreService inMemory() {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(new Namespace("test")));
        registry.provide(LlmEmbeddingGateway.class, () -> mock(LlmEmbeddingGateway.class));
        registry.provide(LlmConfigRepository.class, () -> mock(LlmConfigRepository.class));
        registry.install(new VectorStorePlugin());
        return registry.get(VectorStoreService.class);
    }
}
