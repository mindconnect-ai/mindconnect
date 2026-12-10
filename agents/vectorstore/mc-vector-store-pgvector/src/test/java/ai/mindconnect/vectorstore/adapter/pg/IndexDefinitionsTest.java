package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
    private static final List<TextChunk> TEXT = List.of(TextChunk.of("podman is a container engine"));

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

    private VectorStoreService onPostgres() {
        db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        return TestDb.stores(NS, Persistence.POSTGRES, db, dir, Map.of());
    }

    private VectorStoreService onFiles(Map<ai.mindconnect.plugin.setting.Setting<String>, String> settings) {
        return TestDb.stores(NS, Persistence.FILE, null, dir, settings);
    }

    private static String location(VectorStoreService stores, String index) {
        return stores.findIndex(index).orElseThrow().location();
    }

    @Test
    void chat_uploads_live_in_a_table_of_their_own() {
        VectorStoreService stores = onPostgres();

        VectorStore chat = stores.getOrCreateChatStore(SessionId.of("s1"), Optional.of(UserId.of("alice")));
        VectorStore kb = stores.getOrCreate("kb", VectorStoreSpec.of());
        chat.index(FILE_1, "1", TEXT);
        kb.index(kb.documentRef("notes"), "1", TEXT);

        Sql sql = Sql.of(db);
        assertThat(sql.scalar("SELECT count(*) FROM mc_embedding_chat WHERE namespace = ?", Long.class, NS.value())).isEqualTo(1L);
        assertThat(sql.scalar("SELECT count(*) FROM mc_embedding WHERE namespace = ?", Long.class, NS.value())).isEqualTo(1L);
        assertThat(chat.indexName()).isEqualTo("chat-uploads");
        assertThat(location(stores, "chat-uploads")).endsWith("— table mc_embedding_chat");
        assertThat(chat.search("container", 5)).hasSize(1);
        assertThat(kb.isIndexed(FILE_1)).as("another index: the file would be embedded there again").isFalse();
    }

    @Test
    void a_template_can_name_an_index_in_a_table_of_its_own() {
        VectorStoreService stores = onPostgres();
        stores.saveIndex(IndexDefinition.pgvector("big-kb").withTable(OWN_TABLE).withDescription("one large base"));
        stores.saveTemplate(VectorStoreTemplate.of("handbooks", "embeddings").withIndex("big-kb"));

        VectorStore store = stores.getOrCreate("manuals", VectorStoreSpec.of().withTemplate("handbooks"));
        store.index(FILE_1, "1", TEXT);

        assertThat(store.definition().index()).contains("big-kb");
        assertThat(Sql.of(db).scalar("SELECT count(*) FROM " + OWN_TABLE + " WHERE namespace = ?", Long.class, NS.value()))
                .isEqualTo(1L);
        assertThat(stores.findIndexes()).extracting(IndexView::name).containsExactly("default", "chat-uploads", "big-kb");
        assertThat(stores.findIndex("default")).hasValueSatisfying(i -> assertThat(i.builtIn()).isTrue());
        assertThat(stores.findIndex("big-kb")).hasValueSatisfying(i -> assertThat(i.builtIn()).isFalse());
        assertThat(stores.findIndex("nowhere")).isEmpty();
    }

    @Test
    void a_namespace_can_move_its_index_into_a_database_of_its_own_and_its_deletion_reaches_there() {
        VectorStoreService stores = onPostgres();
        // The test database stands in for the tenant's own — reached by URL, not through the application's pool.
        stores.saveIndex(IndexDefinition.pgvector("default").withTable(OWN_TABLE)
                .withDatabase(TestDb.URL + "?user=" + TestDb.USER, TestDb.USER, TestDb.PASSWORD));

        VectorStore kb = stores.getOrCreate("kb", VectorStoreSpec.of());
        kb.index(kb.documentRef("notes"), "1", TEXT);

        assertThat(location(stores, "default")).isEqualTo("Postgres (pgvector), " + TestDb.URL + " — table " + OWN_TABLE);
        assertThat(stores.findIndex("default")).hasValueSatisfying(i -> assertThat(i.builtIn()).isFalse());
        Sql sql = Sql.of(db);
        assertThat(sql.scalar("SELECT count(*) FROM " + OWN_TABLE + " WHERE namespace = ?", Long.class, NS.value())).isEqualTo(1L);

        stores.purge(NS);
        assertThat(sql.scalar("SELECT count(*) FROM " + OWN_TABLE + " WHERE namespace = ?", Long.class, NS.value())).isZero();
    }

    @Test
    void on_file_persistence_an_index_without_url_uses_the_configured_vector_store_database() {
        db = TestDb.requirePostgres();
        TestDb.forget(db, NS);
        VectorStoreService stores = onFiles(Map.of(VectorStorePlugin.URL, TestDb.URL,
                VectorStorePlugin.USER, TestDb.USER, VectorStorePlugin.PASSWORD, TestDb.PASSWORD));
        stores.saveIndex(IndexDefinition.pgvector("big-kb").withTable(OWN_TABLE));
        stores.saveTemplate(VectorStoreTemplate.of("handbooks", "embeddings").withIndex("big-kb"));

        VectorStore store = stores.getOrCreate("manuals", VectorStoreSpec.of().withTemplate("handbooks"));
        store.index(FILE_1, "1", TEXT);

        assertThat(stores.systemDatabase()).contains("the vector-store database, " + TestDb.URL);
        assertThat(location(stores, "big-kb"))
                .isEqualTo("Postgres (pgvector), the vector-store database, " + TestDb.URL + " — table " + OWN_TABLE);
        assertThat(Sql.of(db).scalar("SELECT count(*) FROM " + OWN_TABLE + " WHERE namespace = ?", Long.class, NS.value()))
                .isEqualTo(1L);
    }

    @Test
    void without_any_postgres_an_index_without_url_falls_back_to_files_and_says_so() {
        VectorStoreService stores = onFiles(Map.of());
        stores.saveIndex(IndexDefinition.pgvector("big-kb").withTable(OWN_TABLE));

        assertThat(stores.systemDatabase()).isEmpty();
        assertThat(location(stores, "big-kb")).startsWith("Files in ").endsWith("no database for pgvector (file persistence)");
    }

    @Test
    void on_postgres_persistence_the_system_database_is_the_applications() {
        assertThat(onPostgres().systemDatabase()).contains("the application's database");
    }

    @Test
    void an_own_database_that_cannot_be_reached_makes_the_index_unavailable_not_files() {
        VectorStoreService stores = onFiles(Map.of());
        stores.saveIndex(IndexDefinition.pgvector("far-kb").withTable(OWN_TABLE)
                .withDatabase("jdbc:postgresql://localhost:1/nowhere?user=x&password=y", null, null));
        stores.saveTemplate(VectorStoreTemplate.of("far", "embeddings").withIndex("far-kb"));

        assertThat(location(stores, "far-kb"))
                .contains("Index 'far-kb': the database jdbc:postgresql://localhost:1/nowhere cannot be reached (")
                .doesNotContain("password=y").doesNotContain("pgvector extension");
        assertThatThrownBy(() -> stores.getOrCreate("far", VectorStoreSpec.of().withTemplate("far")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(dir.resolve(NS.value()).resolve("embeddings-far-kb")).as("no quiet fallback to files").doesNotExist();
    }

    @Test
    void an_own_database_without_pgvector_makes_the_index_unavailable_and_says_so() {
        db = TestDb.requirePostgres();
        String url = TestDb.withoutPgvectorUrl();
        VectorStoreService stores = onFiles(Map.of());
        stores.saveIndex(IndexDefinition.pgvector("plain-kb").withTable(OWN_TABLE)
                .withDatabase(url, TestDb.NO_VECTOR_USER, TestDb.NO_VECTOR_USER));

        assertThat(location(stores, "plain-kb"))
                .contains("Index 'plain-kb': the database " + url + " has no pgvector extension (");
    }

    @Test
    void the_vector_store_database_that_cannot_be_reached_falls_back_to_files_and_says_why() {
        VectorStoreService stores = onFiles(Map.of(VectorStorePlugin.URL, "jdbc:postgresql://localhost:1/nowhere"));
        stores.saveIndex(IndexDefinition.pgvector("big-kb").withTable(OWN_TABLE));

        assertThat(location(stores, "big-kb")).startsWith("Files in ")
                .contains("— the vector-store database cannot be reached (");
    }

    @Test
    void on_files_chat_uploads_get_a_directory_of_their_own() {
        VectorStoreService stores = onFiles(Map.of());

        VectorStore chat = stores.getOrCreateChatStore(SessionId.of("s1"), Optional.of(UserId.of("alice")));
        chat.index(FILE_1, "1", TEXT);

        assertThat(dir.resolve(NS.value()).resolve("embeddings-chat-uploads/entries")).isDirectory();
        assertThat(dir.resolve(NS.value()).resolve("embeddings")).doesNotExist();
        assertThat(location(stores, "chat-uploads")).endsWith("embeddings-chat-uploads — file persistence");
    }

    @Test
    void a_store_from_before_indexes_follows_its_templates_name() {
        VectorStoreService stores = onFiles(Map.of());
        stores.saveDefinition(new VectorStoreDefinition("session-s1", Optional.of("chat-uploads"), "embeddings",
                Optional.empty(), Map.of(), StoreScope.session(SessionId.of("s1")), Optional.of(UserId.of("alice")),
                Instant.now(), Optional.empty()));
        stores.saveDefinition(new VectorStoreDefinition("kb", Optional.of("default"), "embeddings",
                Optional.empty(), Map.of(), StoreScope.GLOBAL, Optional.empty(), Instant.now(), Optional.empty()));

        assertThat(stores.get("session-s1").indexName()).isEqualTo("chat-uploads");
        assertThat(stores.get("kb").indexName()).isEqualTo("default");
    }

    @Test
    void the_location_shows_no_credentials() {
        assertThat(IndexDatabases.withoutCredentials(
                "jdbc:postgresql://db:5432/kb?user=kb&password=s3cret&ssl=true"))
                .isEqualTo("jdbc:postgresql://db:5432/kb?ssl=true");
        assertThat(IndexDatabases.withoutCredentials("jdbc:postgresql://db/kb?ssl=true&PASSWORD=s3cret&user=kb"))
                .isEqualTo("jdbc:postgresql://db/kb?ssl=true");
        assertThat(IndexDatabases.withoutCredentials("jdbc:postgresql://kb:s3cret@db:5432/kb"))
                .isEqualTo("jdbc:postgresql://db:5432/kb");
        assertThat(IndexDatabases.withoutCredentials("jdbc:postgresql://db/kb"))
                .isEqualTo("jdbc:postgresql://db/kb");
    }

    @Test
    void definitions_are_checked() {
        assertThatThrownBy(() -> IndexDefinition.pgvector("Bad Name")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IndexDefinition("x", null, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IndexDefinition.pgvector("x").withTable("t; drop"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IndexDefinition.file("x").withDirectory("../up"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
