package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.vectorstore.adapter.file.FileVectorStorePersistence;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.plugin.VectorStorePersistence;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Under Postgres persistence the vector stores keep their records and member lists in the runtime's
 * database, and the embedding index there too when it has pgvector — without a URL of their own. A database
 * without pgvector (a plain {@code postgres} image) keeps the index in files, and everything still works.
 */
class PgVectorStorePluginTest {

    private static final Namespace NS = new Namespace("pgvs-choice");
    private static final List<TextChunk> TEXT = List.of(TextChunk.of("podman is a container engine"));

    @TempDir
    Path dir;

    @Test
    void with_pgvector_the_records_and_the_index_live_in_the_runtimes_database() {
        DataSource db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        PluginRegistry registry = TestDb.registry(NS, Persistence.POSTGRES, db, dir, Map.of());
        VectorStoreService stores = registry.get(VectorStoreService.class);

        VectorStore store = stores.getOrCreate("kb", VectorStoreSpec.of());
        store.index(store.documentRef("doc1"), "1", TEXT);

        assertThat(registry.get(VectorStorePersistence.class)).isInstanceOf(PgVectorStorePersistence.class);
        Sql sql = Sql.of(db);
        assertThat(sql.scalar("SELECT count(*) FROM mc_embedding WHERE namespace = ?", Long.class, NS.value()))
                .isEqualTo(1L);
        assertThat(sql.scalar("SELECT count(*) FROM mc_vector_store_member WHERE namespace = ? AND store_id = 'kb'",
                Long.class, NS.value())).isEqualTo(1L);
        assertThat(sql.scalar("SELECT count(*) FROM mc_vector_store_instance WHERE namespace = ? AND name = 'kb'",
                Long.class, NS.value())).isEqualTo(1L);
        assertThat(store.search("container", 1)).extracting(h -> h.ref().id()).containsExactly("doc1");
        assertThat(Files.exists(dir.resolve(NS.value()))).as("nothing of the stores is kept in files").isFalse();
        assertThat(stores.findIndex("default").orElseThrow().location())
                .isEqualTo("Postgres (pgvector), the application's database — table mc_embedding");
        TestDb.forget(db, NS);
    }

    @Test
    void without_pgvector_the_index_stays_in_files_and_the_records_in_the_database() {
        DataSource db = TestDb.withoutPgvector();
        TestDb.forget(db, NS);
        VectorStoreService stores = TestDb.stores(NS, Persistence.POSTGRES, db, dir, Map.of());

        VectorStore store = stores.getOrCreate("kb", VectorStoreSpec.of());
        store.index(store.documentRef("doc1"), "1", TEXT);

        assertThat(store.search("container", 1)).hasSize(1);
        assertThat(dir.resolve(NS.value()).resolve("embeddings/entries")).isDirectory();
        assertThat(dir.resolve(NS.value()).resolve("vector-stores/instances")).doesNotExist();
        assertThat(Sql.of(db).scalar("SELECT count(*) FROM mc_vector_store_instance WHERE namespace = ? AND name = 'kb'",
                Long.class, NS.value())).isEqualTo(1L);
        assertThat(stores.get("kb").members()).containsExactly(store.documentRef("doc1"));
        assertThat(stores.findIndex("default").orElseThrow().location()).startsWith("Files in ")
                .contains("pgvs-choice/embeddings — the application's Postgres has no pgvector extension (");
        TestDb.forget(db, NS);
    }

    @Test
    void the_host_can_keep_the_index_in_files_by_naming_it_so() {
        DataSource db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        VectorStoreService stores = TestDb.stores(NS, Persistence.POSTGRES, db, dir, Map.of());
        stores.saveIndex(IndexDefinition.file("default"));

        VectorStore store = stores.getOrCreate("kb", VectorStoreSpec.of());
        store.index(EntityRef.of(EntityType.FILE, EntityRef.FILE_STORE, "file-1"), "1", TEXT);

        assertThat(dir.resolve(NS.value()).resolve("embeddings/entries")).isDirectory();
        Sql sql = Sql.of(db);
        if (sql.scalar("SELECT to_regclass('mc_embedding')::text", String.class) != null) {
            assertThat(sql.scalar("SELECT count(*) FROM mc_embedding WHERE namespace = ?", Long.class, NS.value()))
                    .isZero();
        }
        assertThat(stores.findIndex("default").orElseThrow().location()).startsWith("Files in ");
        TestDb.forget(db, NS);
    }

    @Test
    void the_registry_files_of_before_are_copied_into_postgres_once_and_stay() throws Exception {
        DataSource db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        FileVectorStorePersistence files = new FileVectorStorePersistence(dir, ScopeSupplier.withHome(NS),
                new JsonMapperFactory(List.of()));
        files.templates().save(VectorStoreTemplate.of("handbooks", "embeddings"));
        files.definitions().saveIfAbsent(ai.mindconnect.vectorstore.domain.VectorStoreDefinition.fromTemplate("kb",
                VectorStoreTemplate.of("handbooks", "embeddings"), ai.mindconnect.vectorstore.domain.StoreScope.GLOBAL,
                java.util.Optional.empty()));
        EntityRef file = EntityRef.of(EntityType.FILE, EntityRef.FILE_STORE, "file-1");
        files.members().save("kb", file);

        VectorStoreService stores = TestDb.stores(NS, Persistence.POSTGRES, db, dir, Map.of());

        assertThat(stores.findTemplate("handbooks")).isPresent();
        assertThat(stores.findDefinition("kb")).isPresent();
        assertThat(stores.findStoresListing(file)).containsExactly("kb");
        assertThat(Sql.of(db).scalar("SELECT count(*) FROM mc_vector_store_instance WHERE namespace = ?",
                Long.class, NS.value())).isEqualTo(1L);
        assertThat(dir.resolve(NS.value()).resolve("vector-stores/instances/kb.json")).exists();

        files.templates().save(VectorStoreTemplate.of("knowledge", "embeddings"));
        assertThat(TestDb.stores(NS, Persistence.POSTGRES, db, dir, Map.of()).findTemplate("knowledge"))
                .as("the namespace has records now").isEmpty();
        TestDb.forget(db, NS);
    }

    @Test
    void a_store_of_before_in_a_vs_table_is_imported_on_first_use() {
        DataSource db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        Sql sql = Sql.of(db);
        String table = "vs_pgvs_choice__kb";
        sql.execute("CREATE EXTENSION IF NOT EXISTS vector; CREATE TABLE " + table + " (chunk_id text, file_id text,"
                + " ordinal int, content text, metadata jsonb, embedding vector)");
        sql.update("INSERT INTO " + table + " VALUES ('a:0', 'a.md', 0, 'podman is a container engine', '{}',"
                + " '[1,0,0]'), ('b:0', 'b.md', 0, 'the finance report', '{}', '[0,0,1]')");

        VectorStoreService stores = TestDb.stores(NS, Persistence.POSTGRES, db, dir, Map.of());

        assertThat(stores.get("kb").members()).extracting(EntityRef::id).containsExactlyInAnyOrder("a.md", "b.md");
        assertThat(stores.get("kb").search("container", 1)).extracting(h -> h.ref().id()).containsExactly("a.md");
        TestDb.forget(db, NS);
    }
}
