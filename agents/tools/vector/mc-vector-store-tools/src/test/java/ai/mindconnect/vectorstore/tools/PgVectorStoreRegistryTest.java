package ai.mindconnect.vectorstore.tools;

import ai.mindconnect.vectorstore.tools.adapter.file.FileVectorStoreRegistry;
import ai.mindconnect.vectorstore.tools.adapter.pg.PgVectorStoreRegistry;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.jdbc.Sql;
import org.junit.jupiter.api.BeforeEach;
import ai.mindconnect.vectorstore.embedding.EntityRef;
import ai.mindconnect.vectorstore.embedding.EntityType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import ai.mindconnect.jackson.JsonMapperFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The registry in Postgres behaves as the one on files: templates versioned,
 * instances registered once, names found case-insensitively — per namespace,
 * and filled once from the files a namespace had before.
 */
class PgVectorStoreRegistryTest {

    private static final Namespace ACME = new Namespace("pgreg-acme");
    private static final Namespace OTHER = new Namespace("pgreg-other");

    private DataSource db;
    private Sql sql;

    @BeforeEach
    void setUp() {
        db = TestDb.requirePostgres();
        sql = Sql.of(db);
        new PgVectorStoreRegistry(sql, ScopeSupplier.fixed(ACME)).initSchema();
        TestDb.forget(db, ACME);
        TestDb.forget(db, OTHER);
    }

    @Test
    void templatesAndInstancesRoundTrip() {
        PgVectorStoreRegistry registry = new PgVectorStoreRegistry(sql, ScopeSupplier.fixed(ACME));
        VectorStoreTemplate template = new VectorStoreTemplate("Chat Uploads", "embeddings", null, Map.of("description", "per chat"));

        VectorStoreTemplate saved = registry.saveTemplate(template.withVersion(0L));
        VectorStoreInstance instance = registry.registerInstance(VectorStoreInstance.fromTemplate(
                "session-s1", template, VectorStoreInstance.Scope.SESSION, "s1", "alice"));

        assertThat(saved.version()).isEqualTo(1L);
        assertThat(registry.template("chat-uploads")).as("found by its key, as on files").contains(saved);
        assertThat(registry.templates()).containsExactly(saved);
        assertThat(registry.instance("session-s1")).contains(instance);
        assertThat(registry.instances(VectorStoreInstance.Scope.SESSION, "s1")).containsExactly(instance);
        assertThat(registry.instances(VectorStoreInstance.Scope.SESSION, null)).containsExactly(instance);
        assertThat(registry.instances(VectorStoreInstance.Scope.GLOBAL, null)).isEmpty();

        assertThatThrownBy(() -> registry.saveTemplate(template.withVersion(0L)))
                .as("a new template does not overwrite one of the same name")
                .isInstanceOf(StaleVersionException.class);
        assertThat(registry.saveTemplate(saved).version()).isEqualTo(2L);

        VectorStoreInstance claimed = instance.asChatStore("s1", "bob");
        registry.saveInstance(claimed);
        assertThat(registry.instance("session-s1")).contains(claimed);

        registry.deleteInstance("session-s1");
        registry.deleteTemplate("Chat Uploads");
        assertThat(registry.instances()).isEmpty();
        assertThat(registry.templates()).isEmpty();
    }

    @Test
    void anExistingInstanceWins_evenWhenRegisteredConcurrently() throws Exception {
        List<Future<VectorStoreInstance>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 20; i++) {
                PgVectorStoreRegistry registry = new PgVectorStoreRegistry(sql, ScopeSupplier.fixed(ACME));
                VectorStoreInstance candidate = new VectorStoreInstance("session-s1", "chat-uploads",
                        "embeddings", null, Map.of("attempt", Integer.toString(i)),
                        VectorStoreInstance.Scope.SESSION, "s1", "alice", Instant.now());
                futures.add(pool.submit(() -> registry.registerInstance(candidate)));
            }
        }

        VectorStoreInstance first = futures.get(0).get();
        for (Future<VectorStoreInstance> future : futures) {
            assertThat(future.get()).isEqualTo(first);
        }
        assertThat(new PgVectorStoreRegistry(sql, ScopeSupplier.fixed(ACME)).instances()).containsExactly(first);
    }

    @Test
    void aNamespaceSeesOnlyItsOwnRecords() {
        PgVectorStoreRegistry acme = new PgVectorStoreRegistry(sql, ScopeSupplier.fixed(ACME));
        PgVectorStoreRegistry other = new PgVectorStoreRegistry(sql, ScopeSupplier.fixed(OTHER));
        VectorStoreTemplate template = new VectorStoreTemplate("knowledge", "embeddings", null, Map.of());

        acme.saveTemplate(template);
        acme.registerInstance(VectorStoreInstance.fromTemplate("docs", template, VectorStoreInstance.Scope.GLOBAL, null));

        assertThat(other.templates()).isEmpty();
        assertThat(other.template("knowledge")).isEmpty();
        assertThat(other.instance("docs")).isEmpty();
        assertThat(other.saveTemplate(template).version()).as("the same name, another record").isEqualTo(1L);
        other.deleteTemplate("knowledge");
        other.deleteInstance("docs");
        assertThat(acme.template("knowledge")).isPresent();
        assertThat(acme.instance("docs")).isPresent();
    }

    @Test
    void theFilesAreImportedOnce_andStay(@TempDir Path dir) {
        FileVectorStoreRegistry files = new FileVectorStoreRegistry(dir.resolve("vector-stores"), new JsonMapperFactory(List.of()));
        VectorStoreTemplate template = files.saveTemplate(new VectorStoreTemplate("chat-uploads", "embeddings", "file-ingestion", Map.of()));
        VectorStoreInstance instance = files.registerInstance(VectorStoreInstance.fromTemplate(
                "session-s1", template, VectorStoreInstance.Scope.SESSION, "s1", "alice"));
        EntityRef file = EntityRef.of(EntityType.FILE, EntityRef.FILE_STORE, "file-1");
        files.addMember("session-s1", file);
        PgVectorStoreRegistry registry = new PgVectorStoreRegistry(sql, ScopeSupplier.fixed(ACME));

        assertThat(registry.importFrom(files)).isEqualTo(2);
        assertThat(registry.members("session-s1")).containsExactly(file);

        assertThat(registry.templates()).containsExactly(template);
        assertThat(registry.instances()).containsExactly(instance);
        assertThat(new PgVectorStoreRegistry(sql, ScopeSupplier.fixed(OTHER)).instances()).isEmpty();
        assertThat(Files.exists(dir.resolve("vector-stores/templates/chat-uploads.json"))).isTrue();
        assertThat(Files.exists(dir.resolve("vector-stores/instances/session-s1.json"))).isTrue();

        files.saveTemplate(new VectorStoreTemplate("knowledge", "embeddings", null, Map.of()));
        assertThat(registry.importFrom(files)).as("the namespace has records now").isZero();
        assertThat(registry.template("knowledge")).isEmpty();
    }

    @Test
    void membersAreListedRemovedAndGoWithTheStore() {
        VectorStoreRegistry registry = new PgVectorStoreRegistry(sql, ScopeSupplier.fixed(ACME));
        EntityRef file = EntityRef.of(EntityType.FILE, EntityRef.FILE_STORE, "file-1");
        EntityRef doc = EntityRef.of(EntityType.DOCUMENT, "kb", "notes.md");
        registry.registerInstance(VectorStoreInstance.fromTemplate("kb",
                new VectorStoreTemplate("default", "embeddings", null, Map.of()), VectorStoreInstance.Scope.GLOBAL, null));

        registry.addMember("kb", file);
        registry.addMember("kb", doc);
        registry.addMember("kb", file);
        registry.addMember("session-s1", file);

        assertThat(registry.members("kb")).containsExactly(file, doc);
        assertThat(registry.members("KB")).as("found by key, like the instance").containsExactly(file, doc);
        assertThat(registry.storesListing(file)).containsExactlyInAnyOrder("kb", "session-s1");

        registry.removeMember("kb", doc);
        registry.removeMember("kb", doc);
        assertThat(registry.members("kb")).containsExactly(file);

        registry.deleteInstance("kb");
        assertThat(registry.members("kb")).isEmpty();
        assertThat(registry.storesListing(file)).containsExactly("session-s1");
    }

    @Test
    void indexDefinitionsRoundTrip() {
        VectorStoreRegistry registry = new PgVectorStoreRegistry(sql, ScopeSupplier.fixed(ACME));
        IndexDefinition big = new IndexDefinition("big-kb", "pgvector", "mc_embedding_big", null, null, null, null, "large");

        registry.saveIndex(big);
        registry.saveIndex(big);

        assertThat(registry.indexes()).containsExactly(big);
        assertThat(registry.index("big-kb")).contains(big);
        registry.deleteIndex("big-kb");
        assertThat(registry.indexes()).isEmpty();
    }
}
