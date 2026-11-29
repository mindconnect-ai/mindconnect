package ai.mindconnect.vectorstore.tools;

import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.vectorstore.embedding.EntityRef;
import ai.mindconnect.vectorstore.embedding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.jackson.IdJsonModule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Stores say what belongs together, indexes where it is kept: chat uploads in
 * a table of their own, a namespace's index in a table or a database of its
 * own, files when there is no pgvector.
 */
class IndexDefinitionsTest {

    private static final Namespace NS = new Namespace("idx-defs");
    private static final String OWN_TABLE = "mc_embedding_it_bigkb";
    private static final EntityRef FILE_1 = EntityRef.of(EntityType.FILE, EntityRef.FILE_STORE, "file-1");
    private static final List<VectorStore.TextChunk> TEXT =
            List.of(new VectorStore.TextChunk("podman is a container engine", Map.of()));

    @TempDir
    Path dir;

    private DataSource db;

    @AfterEach
    void tearDown() {
        if (db != null) {
            Sql sql = Sql.of(db);
            sql.execute("DROP TABLE IF EXISTS " + OWN_TABLE + "; DROP TABLE IF EXISTS " + OWN_TABLE + "_field");
            TestDb.forget(db, NS);
        }
    }

    @Test
    void chatUploadsLiveInATableOfTheirOwn() {
        db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        VectorStores stores = VectorStores.fromEnvironment(TestDb.postgresEnvironment(NS, db, dir, Map.of())).orElseThrow();
        stores.registry().saveTemplate(new VectorStoreTemplate("chat-uploads", "embeddings", null, Map.of()));

        VectorStore chat = stores.open("session-s1", "chat-uploads", VectorStoreInstance.Scope.SESSION, "s1", "alice");
        VectorStore kb = stores.open("kb", null, VectorStoreInstance.Scope.GLOBAL, null);
        chat.put(FILE_1, null, "1", TEXT);
        kb.put(kb.documentRef("notes"), null, "1", TEXT);

        Sql sql = Sql.of(db);
        assertThat(sql.scalar("SELECT count(*) FROM mc_embedding_chat WHERE namespace = ?", Long.class, NS.value())).isEqualTo(1L);
        assertThat(sql.scalar("SELECT count(*) FROM mc_embedding WHERE namespace = ?", Long.class, NS.value())).isEqualTo(1L);
        assertThat(stores.indexOf(chat.settings())).isEqualTo("chat-uploads");
        assertThat(stores.indexLocation("chat-uploads")).endsWith("— table mc_embedding_chat");
        assertThat(chat.search("container", 5)).hasSize(1);
        assertThat(kb.indexed(FILE_1)).as("another index: the file would be embedded there again").isFalse();
    }

    @Test
    void aTemplateCanNameAnIndexInATableOfItsOwn() {
        db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        VectorStores stores = VectorStores.fromEnvironment(TestDb.postgresEnvironment(NS, db, dir, Map.of())).orElseThrow();
        stores.saveIndex(new IndexDefinition("big-kb", "pgvector", OWN_TABLE, null, null, null, null, "one large base"));
        stores.registry().saveTemplate(new VectorStoreTemplate("handbooks", "embeddings", null, Map.of()).withIndex("big-kb"));

        VectorStore store = stores.open("manuals", "handbooks", VectorStoreInstance.Scope.GLOBAL, null);
        store.put(FILE_1, null, "1", TEXT);

        assertThat(store.settings().index()).isEqualTo("big-kb");
        assertThat(Sql.of(db).scalar("SELECT count(*) FROM " + OWN_TABLE + " WHERE namespace = ?", Long.class, NS.value()))
                .isEqualTo(1L);
        assertThat(stores.indexes()).extracting(IndexDefinition::name).containsExactly("default", "chat-uploads", "big-kb");
        assertThat(stores.isBuiltIn("default")).isTrue();
        assertThat(stores.isBuiltIn("big-kb")).isFalse();
        assertThatThrownBy(() -> stores.index("nowhere")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aNamespaceCanMoveItsIndexIntoADatabaseOfItsOwn_andItsDeletionReachesThere() {
        db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        DefaultVectorStores stores = (DefaultVectorStores) VectorStores.fromEnvironment(
                TestDb.postgresEnvironment(NS, db, dir, Map.of())).orElseThrow();
        // The test database stands in for the tenant's own — reached by URL, not through the application's pool.
        stores.saveIndex(new IndexDefinition("default", "pgvector", OWN_TABLE, TestDb.URL + "?user=postgres",
                "postgres", "test", null, null));

        VectorStore kb = stores.open("kb", null, VectorStoreInstance.Scope.GLOBAL, null);
        kb.put(kb.documentRef("notes"), null, "1", TEXT);

        assertThat(stores.indexLocation()).isEqualTo("Postgres (pgvector), " + TestDb.URL + " — table " + OWN_TABLE);
        assertThat(stores.isBuiltIn("default")).isFalse();
        Sql sql = Sql.of(db);
        assertThat(sql.scalar("SELECT count(*) FROM " + OWN_TABLE + " WHERE namespace = ?", Long.class, NS.value())).isEqualTo(1L);

        stores.purge(NS);
        assertThat(sql.scalar("SELECT count(*) FROM " + OWN_TABLE + " WHERE namespace = ?", Long.class, NS.value())).isZero();
    }

    @Test
    void onFilePersistence_anIndexWithoutUrlUsesTheConfiguredVectorStoreDatabase() {
        db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        VectorStores stores = VectorStores.fromEnvironment(TestDb.fileEnvironment(NS, dir, Map.of(
                "vectorStoreUrl", TestDb.URL, "vectorStoreUser", TestDb.USER,
                "vectorStorePassword", TestDb.PASSWORD))).orElseThrow();
        stores.saveIndex(new IndexDefinition("big-kb", "pgvector", OWN_TABLE, null, null, null, null, null));
        stores.registry().saveTemplate(new VectorStoreTemplate("handbooks", "embeddings", null, Map.of()).withIndex("big-kb"));

        VectorStore store = stores.open("manuals", "handbooks", VectorStoreInstance.Scope.GLOBAL, null);
        store.put(FILE_1, null, "1", TEXT);

        assertThat(stores.systemDatabase()).contains("the vector-store database, " + TestDb.URL);
        assertThat(stores.indexLocation("big-kb"))
                .isEqualTo("Postgres (pgvector), the vector-store database, " + TestDb.URL + " — table " + OWN_TABLE);
        assertThat(Sql.of(db).scalar("SELECT count(*) FROM " + OWN_TABLE + " WHERE namespace = ?", Long.class, NS.value()))
                .isEqualTo(1L);
    }

    @Test
    void withoutAnyPostgres_anIndexWithoutUrlFallsBackToFiles_andSaysSo() {
        VectorStores stores = VectorStores.fromEnvironment(TestDb.fileEnvironment(NS, dir, Map.of())).orElseThrow();
        stores.saveIndex(new IndexDefinition("big-kb", "pgvector", OWN_TABLE, null, null, null, null, null));

        assertThat(stores.systemDatabase()).isEmpty();
        assertThat(stores.indexLocation("big-kb")).startsWith("Files in ").endsWith("no database for pgvector (file persistence)");
    }

    @Test
    void onPostgresPersistence_theSystemDatabaseIsTheApplications() {
        db = TestDb.requirePostgres();
        VectorStores stores = VectorStores.fromEnvironment(TestDb.postgresEnvironment(NS, db, dir, Map.of())).orElseThrow();
        assertThat(stores.systemDatabase()).contains("the application's database");
    }

    @Test
    void anOwnDatabaseThatCannotBeReachedMakesTheIndexUnavailable_notFiles() {
        VectorStores stores = VectorStores.fromEnvironment(TestDb.fileEnvironment(NS, dir, Map.of())).orElseThrow();
        stores.saveIndex(new IndexDefinition("far-kb", "pgvector", OWN_TABLE,
                "jdbc:postgresql://localhost:1/nowhere?user=x&password=y", null, null, null, null));

        assertThatThrownBy(() -> stores.indexLocation("far-kb"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Index 'far-kb': the database jdbc:postgresql://localhost:1/nowhere cannot be reached (")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("password=y").doesNotContain("pgvector extension"));
        assertThatThrownBy(() -> stores.index("far-kb")).isInstanceOf(IllegalStateException.class);
        assertThat(dir.resolve(NS.value()).resolve("embeddings-far-kb")).as("no quiet fallback to files").doesNotExist();
    }

    @Test
    void anOwnDatabaseWithoutPgvectorMakesTheIndexUnavailable_andSaysSo() {
        db = TestDb.requirePostgres();
        String url = TestDb.withoutPgvectorUrl();
        VectorStores stores = VectorStores.fromEnvironment(TestDb.fileEnvironment(NS, dir, Map.of())).orElseThrow();
        stores.saveIndex(new IndexDefinition("plain-kb", "pgvector", OWN_TABLE, url,
                TestDb.NO_VECTOR_USER, TestDb.NO_VECTOR_USER, null, null));

        assertThatThrownBy(() -> stores.indexLocation("plain-kb"))
                .hasMessageContaining("Index 'plain-kb': the database " + url + " has no pgvector extension (");
    }

    @Test
    void theApplicationsDatabaseThatCannotBeReachedFallsBackToFiles_andSaysWhy() {
        VectorStores stores = VectorStores.fromEnvironment(TestDb.fileEnvironment(NS, dir, Map.of(
                "vectorStoreUrl", "jdbc:postgresql://localhost:1/nowhere"))).orElseThrow();
        stores.saveIndex(new IndexDefinition("big-kb", "pgvector", OWN_TABLE, null, null, null, null, null));

        assertThat(stores.indexLocation("big-kb")).startsWith("Files in ")
                .contains("— the application's Postgres cannot be reached (");
    }

    @Test
    void onFilesChatUploadsGetADirectoryOfTheirOwn() {
        DefaultVectorStores stores = new DefaultVectorStores(
                new VectorStoreTemplate("default", "embeddings", null, Map.of()), dir,
                (config, texts) -> texts.stream().map(t -> new float[]{1f, 0f}).toList(),
                new ai.mindconnect.llm.management.api.port.out.LlmConfigRepository() {
                    @Override public java.util.Optional<ai.mindconnect.llm.management.api.domain.LlmConfig> findById(ai.mindconnect.llm.management.api.domain.LlmConfigId id) { return java.util.Optional.empty(); }
                    @Override public java.util.Optional<ai.mindconnect.llm.management.api.domain.LlmConfig> findByName(String name) {
                        return java.util.Optional.of(ai.mindconnect.llm.management.api.domain.LlmConfig.builder()
                                .name(name)
                                .provider(StandardLlmModelProvider.LM_STUDIO)
                                .model("fake")
                                .baseUrl("http://unused")
                                .build());
                    }
                    @Override public List<ai.mindconnect.llm.management.api.domain.LlmConfig> findAll() { return List.of(); }
                    @Override public void save(ai.mindconnect.llm.management.api.domain.LlmConfig config) { }
                    @Override public void deleteById(ai.mindconnect.llm.management.api.domain.LlmConfigId id) { }
                }, ScopeSupplier.fixed(NS), new JsonMapperFactory(List.of(new IdJsonModule())));
        stores.registry().saveTemplate(new VectorStoreTemplate("chat-uploads", "embeddings", null, Map.of()));
        VectorStore chat = stores.open("session-s1", "chat-uploads", VectorStoreInstance.Scope.SESSION, "s1", "alice");
        chat.put(FILE_1, null, "1", TEXT);

        assertThat(dir.resolve(NS.value()).resolve("embeddings-chat-uploads/entries")).isDirectory();
        assertThat(dir.resolve(NS.value()).resolve("embeddings")).doesNotExist();
        assertThat(stores.indexLocation("chat-uploads")).endsWith("embeddings-chat-uploads — file persistence");
    }

    @Test
    void aStoreFromBeforeIndexesFollowsItsTemplatesName() {
        DefaultVectorStores stores = new DefaultVectorStores(
                new VectorStoreTemplate("default", "embeddings", null, Map.of()), dir, null, null,
                ScopeSupplier.fixed(NS), new JsonMapperFactory(List.of(new IdJsonModule())));
        VectorStoreInstance chat = new VectorStoreInstance("session-s1", "chat-uploads", "embeddings", null, Map.of(),
                VectorStoreInstance.Scope.SESSION, "s1", "alice", Instant.now());
        VectorStoreInstance kb = new VectorStoreInstance("kb", "default", "embeddings", null, Map.of(),
                VectorStoreInstance.Scope.GLOBAL, null, null, Instant.now());

        assertThat(stores.indexOf(chat)).isEqualTo("chat-uploads");
        assertThat(stores.indexOf(kb)).isEqualTo("default");
    }

    @Test
    void theLocationShowsNoCredentials() {
        assertThat(DefaultVectorStores.withoutCredentials(
                "jdbc:postgresql://db:5432/kb?user=kb&password=s3cret&ssl=true"))
                .isEqualTo("jdbc:postgresql://db:5432/kb?ssl=true");
        assertThat(DefaultVectorStores.withoutCredentials("jdbc:postgresql://db/kb?ssl=true&PASSWORD=s3cret&user=kb"))
                .isEqualTo("jdbc:postgresql://db/kb?ssl=true");
        assertThat(DefaultVectorStores.withoutCredentials("jdbc:postgresql://kb:s3cret@db:5432/kb"))
                .isEqualTo("jdbc:postgresql://db:5432/kb");
        assertThat(DefaultVectorStores.withoutCredentials("jdbc:postgresql://db/kb"))
                .isEqualTo("jdbc:postgresql://db/kb");
    }

    @Test
    void definitionsAreChecked() {
        assertThatThrownBy(() -> new IndexDefinition("Bad Name", "pgvector", null, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IndexDefinition("x", "mongo", null, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IndexDefinition("x", "pgvector", "t; drop", null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IndexDefinition("x", "file", null, null, null, null, "../up", null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
