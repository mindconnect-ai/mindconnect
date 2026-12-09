package ai.mindconnect.vectorstore.tools;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.vectorstore.embedding.EmbeddingChunk;
import ai.mindconnect.vectorstore.embedding.EmbeddingIndex;
import ai.mindconnect.vectorstore.embedding.EmbeddingQuery;
import ai.mindconnect.vectorstore.embedding.FileEntryStore;
import ai.mindconnect.vectorstore.embedding.EntityRef;
import ai.mindconnect.vectorstore.embedding.EntityType;
import ai.mindconnect.vectorstore.embedding.MetadataField;
import ai.mindconnect.vectorstore.embedding.OwnerId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.jackson.IdJsonModule;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a namespace kept before 0.9 — a JSONL file per store on the memory
 * backend, a {@code vs_*} table per store on pgvector — is read into the
 * embedding index when the namespace is opened, once, and the old storage is
 * left as it was.
 */
class LegacyVectorStoresTest {

    private static final Namespace NS = new Namespace("legacy-vs");

    @TempDir
    Path dir;

    @Test
    void aMemoryStoreFileBecomesDocumentsOfItsStore() throws Exception {
        Path file = dir.resolve(NS.value()).resolve("vector-stores").resolve("session-s1.jsonl");
        Files.createDirectories(file.getParent());
        Files.writeString(file,
                "{\"id\":\"a.md:0\",\"fileId\":\"uploads/a.md\",\"ordinal\":0,\"text\":\"podman is a container engine\","
                        + "\"metadata\":{\"file\":\"uploads/a.md\"},\"embedding\":[1.0,0.0,0.0]}\n"
                        + "{\"id\":\"b.md:0\",\"fileId\":\"b.md\",\"ordinal\":0,\"text\":\"the finance report\","
                        + "\"metadata\":{},\"embedding\":[0.0,0.0,1.0]}\n");
        DataSource db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        VectorStores stores = VectorStores.fromEnvironment(TestDb.postgresEnvironment(NS, db, dir,
                Map.of("vectorStorePersistence", "file"))).orElseThrow();

        VectorStore store = stores.store("session-s1");

        assertThat(store.members()).containsExactlyInAnyOrder(
                EntityRef.of(EntityType.DOCUMENT, "session-s1", "uploads/a.md"),
                EntityRef.of(EntityType.DOCUMENT, "session-s1", "b.md"));
        assertThat(store.search("container", 1)).extracting(h -> h.ref().id()).containsExactly("uploads/a.md");
        assertThat(stores.registry().instance("session-s1").orElseThrow().scope())
                .as("a session- store is a chat's").isEqualTo(VectorStoreInstance.Scope.SESSION);
        assertThat(file).exists();

        // A second runtime of the same process finds the work done.
        VectorStores again = VectorStores.fromEnvironment(TestDb.postgresEnvironment(NS, db, dir,
                Map.of("vectorStorePersistence", "file"))).orElseThrow();
        assertThat(again.store("session-s1").members()).hasSize(2);
    }

    @Test
    void aPgvectorTableBecomesDocumentsOfItsStore() {
        DataSource db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        Sql sql = Sql.of(db);
        // An installation that kept such a table had the extension; a brand-new database does not yet.
        sql.execute("CREATE EXTENSION IF NOT EXISTS vector");
        sql.execute("CREATE TABLE vs_legacy_vs__kb (chunk_id text PRIMARY KEY, file_id text NOT NULL, ordinal int NOT NULL,"
                + " content text NOT NULL, metadata jsonb NOT NULL DEFAULT '{}', embedding vector(3) NOT NULL)");
        sql.update("INSERT INTO vs_legacy_vs__kb VALUES ('doc1:0', 'doc1', 0, 'podman is a container engine',"
                + " '{\"title\":\"Intro\"}', '[1,0,0]')");
        VectorStores stores = VectorStores.fromEnvironment(TestDb.postgresEnvironment(NS, db, dir, Map.of())).orElseThrow();

        VectorStore store = stores.store("kb");

        assertThat(store.members()).containsExactly(EntityRef.of(EntityType.DOCUMENT, "kb", "doc1"));
        assertThat(store.search("container", 1).get(0).chunk().metadata()).containsEntry("title", "Intro");
        assertThat(sql.scalar("SELECT count(*) FROM vs_legacy_vs__kb", Long.class)).isEqualTo(1L);
    }

    private static final String TWO_DOCUMENTS =
            "{\"id\":\"a:0\",\"fileId\":\"a.md\",\"ordinal\":0,\"text\":\"podman is a container engine\","
                    + "\"metadata\":{},\"embedding\":[1.0,0.0,0.0]}\n"
                    + "{\"id\":\"b:0\",\"fileId\":\"b.md\",\"ordinal\":0,\"text\":\"the finance report\","
                    + "\"metadata\":{},\"embedding\":[0.0,0.0,1.0]}\n";

    private final VectorStoreTemplate template = new VectorStoreTemplate("default", "embeddings", null, Map.of());

    private VectorStoreRegistry legacyFile(String store, String lines) throws Exception {
        Path file = dir.resolve(NS.value()).resolve("vector-stores").resolve(store + ".jsonl");
        Files.createDirectories(file.getParent());
        Files.writeString(file, lines);
        return new FileVectorStoreRegistry(dir.resolve(NS.value()).resolve("vector-stores"), new JsonMapperFactory(List.of()));
    }

    @Test
    void anImportThatBreaksOffListsNothing_andTheNextStartImportsTheWholeStore() throws Exception {
        VectorStoreRegistry registry = legacyFile("kb", TWO_DOCUMENTS);
        EmbeddingIndex index = FileEntryStore.index(dir.resolve("embeddings"), new JsonMapperFactory(List.of(new IdJsonModule())));
        EmbeddingIndex breaksOnTheSecond = new BreaksOnTheSecondWrite(index, new AtomicInteger());
        LegacyVectorStores legacy = new LegacyVectorStores(dir, null, new JsonMapperFactory(List.of()));

        legacy.importInto(NS, registry, i -> breaksOnTheSecond, template, i -> "fake-model");
        assertThat(registry.members("kb")).as("half a store is not listed").isEmpty();

        legacy.importInto(NS, registry, i -> index, template, i -> "fake-model");
        assertThat(registry.members("kb")).containsExactlyInAnyOrder(
                EntityRef.of(EntityType.DOCUMENT, "kb", "a.md"), EntityRef.of(EntityType.DOCUMENT, "kb", "b.md"));
    }

    @Test
    void aDocumentTheIndexRefusesIsSkipped_theRestIsImported() throws Exception {
        VectorStoreRegistry registry = legacyFile("kb", TWO_DOCUMENTS
                + "{\"id\":\"z:0\",\"fileId\":\"zero.md\",\"ordinal\":0,\"text\":\"nothing\","
                + "\"metadata\":{},\"embedding\":[0.0,0.0,0.0]}\n"
                + "{\"id\":\"e:0\",\"fileId\":\"empty.md\",\"ordinal\":0,\"text\":\"\","
                + "\"metadata\":{},\"embedding\":[1.0,0.0,0.0]}\n");
        EmbeddingIndex index = FileEntryStore.index(dir.resolve("embeddings"), new JsonMapperFactory(List.of(new IdJsonModule())));

        new LegacyVectorStores(dir, null, new JsonMapperFactory(List.of())).importInto(NS, registry, i -> index, template, i -> "fake-model");

        assertThat(registry.members("kb")).extracting(EntityRef::id).containsExactlyInAnyOrder("a.md", "b.md");
    }

    /** The index, whose connection is lost at the second entity written. */
    private record BreaksOnTheSecondWrite(EmbeddingIndex index, AtomicInteger writes) implements EmbeddingIndex {

        @Override
        public void replace(EntityRef ref, OwnerId owner, String version, String embeddingModel,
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
