package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.vectorstore.adapter.memory.InMemoryIndexDefinitionRepository;
import ai.mindconnect.vectorstore.adapter.memory.InMemoryVectorStoreDefinitionRepository;
import ai.mindconnect.vectorstore.adapter.memory.InMemoryVectorStoreMemberRepository;
import ai.mindconnect.vectorstore.adapter.memory.InMemoryVectorStoreTemplateRepository;
import ai.mindconnect.vectorstore.domain.ChunkPage;
import ai.mindconnect.vectorstore.domain.EmbeddingChunk;
import ai.mindconnect.vectorstore.domain.EmbeddingHit;
import ai.mindconnect.vectorstore.domain.EmbeddingQuery;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.IndexedEntity;
import ai.mindconnect.vectorstore.domain.MetadataField;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.port.out.EmbeddingIndex;
import ai.mindconnect.vectorstore.port.out.EntryStore;
import ai.mindconnect.vectorstore.service.LegacyStoreSource.LegacyChunk;
import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a namespace kept before 0.9 is read into the embedding index as documents of its store, once, and a
 * store is listed only when all of it is in.
 */
class LegacyImportTest {

    private static final Namespace NS = new Namespace("legacy-vs");
    private static final List<LegacyChunk> TWO_DOCUMENTS = List.of(
            new LegacyChunk("a:0", "a.md", 0, "podman is a container engine", Map.of(), new float[]{1f, 0f, 0f}),
            new LegacyChunk("b:0", "b.md", 0, "the finance report", Map.of(), new float[]{0f, 0f, 1f}));

    private final ScopeSupplier scope = ScopeSupplier.withHome(NS);
    private final RepositorySet repositories = new RepositorySet(new InMemoryVectorStoreTemplateRepository(scope),
            new InMemoryVectorStoreDefinitionRepository(scope), new InMemoryIndexDefinitionRepository(scope),
            new InMemoryVectorStoreMemberRepository(scope));
    private final TemplateCatalog templates = TemplateCatalog.of("embeddings", repositories.templateRepository());

    private LegacyImport legacy(String store, List<LegacyChunk> chunks) {
        return new LegacyImport(List.of(namespace -> Map.of(store, () -> chunks)), repositories, templates);
    }

    @Test
    void an_import_that_breaks_off_lists_nothing_and_the_next_start_imports_the_whole_store() {
        EmbeddingIndex index = new MemoryEmbeddingIndex(EntryStore.NONE);
        EmbeddingIndex breaksOnTheSecond = new BreaksOnTheSecondWrite(index, new AtomicInteger());
        LegacyImport legacy = legacy("kb", TWO_DOCUMENTS);

        legacy.importInto(NS, d -> breaksOnTheSecond, d -> "fake-model");
        assertThat(repositories.memberRepository().findAll("kb")).as("half a store is not listed").isEmpty();

        legacy.importInto(NS, d -> index, d -> "fake-model");
        assertThat(repositories.memberRepository().findAll("kb")).containsExactlyInAnyOrder(
                EntityRef.of(EntityType.DOCUMENT, "kb", "a.md"), EntityRef.of(EntityType.DOCUMENT, "kb", "b.md"));
    }

    @Test
    void a_document_the_index_refuses_is_skipped_the_rest_is_imported() {
        List<LegacyChunk> chunks = new ArrayList<>(TWO_DOCUMENTS);
        chunks.add(new LegacyChunk("z:0", "zero.md", 0, "nothing", Map.of(), new float[]{0f, 0f, 0f}));
        chunks.add(new LegacyChunk("e:0", "empty.md", 0, "", Map.of(), new float[]{1f, 0f, 0f}));
        EmbeddingIndex index = new MemoryEmbeddingIndex(EntryStore.NONE);

        legacy("kb", chunks).importInto(NS, d -> index, d -> "fake-model");

        assertThat(repositories.memberRepository().findAll("kb")).extracting(EntityRef::id).containsExactlyInAnyOrder("a.md", "b.md");
    }

    @Test
    void a_session_store_nobody_registered_becomes_that_chats_store_and_a_listed_one_is_left_alone() {
        EmbeddingIndex index = new MemoryEmbeddingIndex(EntryStore.NONE);

        legacy("session-s1", TWO_DOCUMENTS).importInto(NS, d -> index, d -> "fake-model");

        assertThat(repositories.definitionRepository().findById("session-s1").orElseThrow().scope())
                .isInstanceOf(StoreScope.Session.class);
        assertThat(index.search(EmbeddingQuery.of("fake-model", repositories.memberRepository().findAll("session-s1")),
                new float[]{1f, 0f, 0f}, 1)).extracting(h -> h.ref().id()).containsExactly("a.md");

        legacy("session-s1", List.of(new LegacyChunk("c:0", "c.md", 0, "more", Map.of(), new float[]{0f, 1f, 0f})))
                .importInto(NS, d -> index, d -> "fake-model");
        assertThat(repositories.memberRepository().findAll("session-s1")).hasSize(2);
    }

    /** The index, whose connection is lost at the second entity written. */
    private record BreaksOnTheSecondWrite(EmbeddingIndex index, AtomicInteger writes) implements EmbeddingIndex {

        @Override
        public void replace(EntityRef ref, Optional<UserId> owner, String version, String embeddingModel,
                            List<EmbeddingChunk> chunks) {
            if (writes.incrementAndGet() == 2) {
                throw new IllegalStateException("connection lost");
            }
            index.replace(ref, owner, version, embeddingModel, chunks);
        }

        @Override
        public void delete(EntityRef ref) {
            index.delete(ref);
        }

        @Override
        public void relocate(EntityRef from, EntityRef to) {
            index.relocate(from, to);
        }

        @Override
        public Optional<String> indexedVersion(EntityRef ref, String embeddingModel) {
            return index.indexedVersion(ref, embeddingModel);
        }

        @Override
        public long chunkCount(EntityRef ref, String embeddingModel) {
            return index.chunkCount(ref, embeddingModel);
        }

        @Override
        public List<EmbeddingHit> search(EmbeddingQuery query, float[] queryEmbedding, int topK) {
            return index.search(query, queryEmbedding, topK);
        }

        @Override
        public List<IndexedEntity> list(EmbeddingQuery query) {
            return index.list(query);
        }

        @Override
        public ChunkPage chunks(EmbeddingQuery query, String text, int offset, int limit) {
            return index.chunks(query, text, offset, limit);
        }

        @Override
        public void declareField(MetadataField field) {
            index.declareField(field);
        }

        @Override
        public List<MetadataField> fields() {
            return index.fields();
        }
    }
}
