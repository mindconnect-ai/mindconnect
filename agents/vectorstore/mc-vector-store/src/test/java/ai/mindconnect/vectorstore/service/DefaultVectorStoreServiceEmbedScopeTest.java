package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A store takes its embedding config from the namespace the call works in. A store of one namespace must
 * never be filled with vectors of another namespace's model.
 */
class DefaultVectorStoreServiceEmbedScopeTest {

    @Test
    void the_config_is_looked_up_in_the_namespace_of_the_call() {
        ThreadBoundScopeSupplier bound = ThreadBoundScopeSupplier.strict();
        AtomicReference<Namespace> lookedUpIn = new AtomicReference<>();
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, () -> bound);
        registry.provide(LlmEmbeddingGateway.class, FakeEmbeddings::gateway);
        registry.provide(LlmConfigRepository.class,
                () -> FakeEmbeddings.configs(() -> lookedUpIn.set(bound.get().namespace())));
        registry.install(new VectorStorePlugin());
        VectorStoreService stores = registry.get(VectorStoreService.class);

        long chunks = bound.runIn(Scope.of(new Namespace("acme")), () -> {
            VectorStore docs = stores.get("docs");
            return docs.index(docs.documentRef("hello"), "1", List.of(TextChunk.of("hello")));
        });

        assertThat(chunks).isEqualTo(1);
        assertThat(lookedUpIn.get()).isEqualTo(new Namespace("acme"));
        assertThat(bound.isBound()).as("the thread is unbound again, as it was before").isFalse();
    }
}
