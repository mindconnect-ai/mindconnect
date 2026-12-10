package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** The version a text is ingested at names the chunker: a new chunk size cuts and embeds the text again. */
class DirectIngestionTest {

    private static final String TEXT = "podman is a container engine";

    private final AtomicInteger embedded = new AtomicInteger();
    private VectorStore store;

    @BeforeEach
    void setUp() {
        LlmEmbeddingGateway counting = (config, texts) -> {
            embedded.addAndGet(texts.size());
            return FakeEmbeddings.gateway().embed(config, texts);
        };
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.fixed(new Namespace("test")));
        registry.provide(LlmEmbeddingGateway.class, () -> counting);
        registry.provide(LlmConfigRepository.class, () -> FakeEmbeddings.configs(() -> { }));
        registry.install(new VectorStorePlugin());
        store = registry.get(VectorStoreService.class)
                .getOrCreate("kb", VectorStoreSpec.of());
    }

    @Test
    void an_unchanged_text_is_embedded_again_when_the_chunker_changes() {
        EntityRef ref = store.documentRef("notes.md");
        DirectIngestion large = DirectIngestion.of(DefaultChunker.of(TokenCounter.ESTIMATE));
        DirectIngestion small = DirectIngestion.of(DefaultChunker.of(TokenCounter.ESTIMATE).withMaxTokens(200));

        large.ingest(store, ref, large.versionFor(ref, TEXT), "notes.md", TEXT);
        large.ingest(store, ref, large.versionFor(ref, TEXT), "notes.md", TEXT);
        assertThat(embedded.get()).as("the same text by the same chunker").isEqualTo(1);

        assertThat(small.versionFor(ref, TEXT)).isNotEqualTo(large.versionFor(ref, TEXT));
        small.ingest(store, ref, small.versionFor(ref, TEXT), "notes.md", TEXT);
        assertThat(embedded.get()).as("the same text by another chunker").isEqualTo(2);
    }

    /** A stored file never changes: its version names the chunker alone, so it is embedded once until the chunker changes. */
    @Test
    void a_stored_file_is_embedded_once_and_again_when_the_chunker_changes() {
        EntityRef ref = EntityRef.file("file-1");
        DirectIngestion large = DirectIngestion.of(DefaultChunker.of(TokenCounter.ESTIMATE));
        DirectIngestion small = DirectIngestion.of(DefaultChunker.of(TokenCounter.ESTIMATE).withMaxTokens(200));

        assertThat(large.versionFor(ref, TEXT)).isEqualTo(large.versionFor(ref, "another text"));
        large.ingest(store, ref, large.versionFor(ref, TEXT), "podman.md", TEXT);
        large.ingest(store, ref, large.versionFor(ref, TEXT), "podman.md", TEXT);
        assertThat(embedded.get()).as("by the same chunker").isEqualTo(1);
        assertThat(store.isIngested(ref)).as("at the version the store's own ingestion uses").isTrue();

        small.ingest(store, ref, small.versionFor(ref, TEXT), "podman.md", TEXT);
        assertThat(embedded.get()).as("by another chunker").isEqualTo(2);
    }
}
