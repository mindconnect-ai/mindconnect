package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The records in Postgres behave as the ones on files: templates versioned, definitions registered once,
 * names found case-insensitively — per namespace.
 */
class PgVectorStoreRepositoriesTest {

    private static final Namespace ACME = new Namespace("pgreg-acme");
    private static final Namespace OTHER = new Namespace("pgreg-other");

    private DataSource db;
    private Sql sql;

    @BeforeEach
    void setUp() {
        db = TestDb.requirePostgres();
        sql = Sql.of(db, Json.of(new JsonMapperFactory(List.of())));
        persistence(ACME);
        TestDb.forget(db, ACME);
        TestDb.forget(db, OTHER);
    }

    private PgVectorStorePersistence persistence(Namespace namespace) {
        return new PgVectorStorePersistence(sql, ScopeSupplier.withHome(namespace)).initSchema();
    }

    @Test
    void templates_and_definitions_round_trip() {
        PgVectorStorePersistence acme = persistence(ACME);
        VectorStoreTemplate template = VectorStoreTemplate.of("Chat Uploads", "embeddings")
                .withMetadata(Map.of("description", "per chat"));

        VectorStoreTemplate saved = acme.templates().save(template.withVersion(0L));
        VectorStoreDefinition definition = acme.definitions().saveIfAbsent(VectorStoreDefinition.fromTemplate(
                "session-s1", template, StoreScope.session(SessionId.of("s1")), Optional.of(UserId.of("alice"))));

        assertThat(saved.version()).contains(1L);
        assertThat(acme.templates().findById("chat-uploads")).as("found by its key, as on files").contains(saved);
        assertThat(acme.templates().findAll()).containsExactly(saved);
        assertThat(acme.definitions().findById("session-s1")).contains(definition);
        assertThat(sql.scalar("SELECT scope || ':' || scope_ref FROM mc_vector_store_instance WHERE namespace = ?",
                String.class, ACME.value())).isEqualTo("SESSION:s1");

        assertThatThrownBy(() -> acme.templates().save(template.withVersion(0L)))
                .as("a new template does not overwrite one of the same name")
                .isInstanceOf(StaleVersionException.class);
        assertThat(acme.templates().save(saved).version()).contains(2L);

        VectorStoreDefinition claimed = definition.withOwner(UserId.of("bob"));
        acme.definitions().save(claimed);
        assertThat(acme.definitions().findById("session-s1")).contains(claimed);

        acme.definitions().deleteById("session-s1");
        acme.templates().deleteById("Chat Uploads");
        assertThat(acme.definitions().findAll()).isEmpty();
        assertThat(acme.templates().findAll()).isEmpty();
    }

    @Test
    void an_existing_definition_wins_even_when_registered_concurrently() throws Exception {
        List<Future<VectorStoreDefinition>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 20; i++) {
                PgVectorStorePersistence acme = persistence(ACME);
                VectorStoreDefinition candidate = VectorStoreDefinition.fromTemplate("session-s1",
                        VectorStoreTemplate.of("chat-uploads", "embeddings")
                                .withMetadata(Map.of("attempt", Integer.toString(i))),
                        StoreScope.session(SessionId.of("s1")), Optional.of(UserId.of("alice")));
                futures.add(pool.submit(() -> acme.definitions().saveIfAbsent(candidate)));
            }
        }

        VectorStoreDefinition first = futures.get(0).get();
        for (Future<VectorStoreDefinition> future : futures) {
            assertThat(future.get()).isEqualTo(first);
        }
        assertThat(persistence(ACME).definitions().findAll()).containsExactly(first);
    }

    @Test
    void a_namespace_sees_only_its_own_records() {
        PgVectorStorePersistence acme = persistence(ACME);
        PgVectorStorePersistence other = persistence(OTHER);
        VectorStoreTemplate template = VectorStoreTemplate.of("knowledge", "embeddings");

        acme.templates().save(template);
        acme.definitions().saveIfAbsent(VectorStoreDefinition.fromTemplate("docs", template, StoreScope.GLOBAL,
                Optional.empty()));

        assertThat(other.templates().findAll()).isEmpty();
        assertThat(other.templates().findById("knowledge")).isEmpty();
        assertThat(other.definitions().findById("docs")).isEmpty();
        assertThat(other.templates().save(template).version()).as("the same name, another record").contains(1L);
        other.templates().deleteById("knowledge");
        other.definitions().deleteById("docs");
        assertThat(acme.templates().findById("knowledge")).isPresent();
        assertThat(acme.definitions().findById("docs")).isPresent();
    }

    @Test
    void members_are_listed_removed_and_go_with_the_store() {
        PgVectorStorePersistence acme = persistence(ACME);
        EntityRef file = EntityRef.of(EntityType.FILE, EntityRef.FILE_STORE, "file-1");
        EntityRef doc = EntityRef.of(EntityType.DOCUMENT, "kb", "notes.md");
        acme.definitions().saveIfAbsent(VectorStoreDefinition.fromTemplate("kb",
                VectorStoreTemplate.of("default", "embeddings"), StoreScope.GLOBAL, Optional.empty()));

        acme.members().save("kb", file);
        acme.members().save("kb", doc);
        acme.members().save("kb", file);
        acme.members().save("session-s1", file);

        assertThat(acme.members().findAll("kb")).containsExactly(file, doc);
        assertThat(acme.members().findAll("KB")).as("found by key, like the definition").containsExactly(file, doc);
        assertThat(acme.members().findStores(file)).containsExactlyInAnyOrder("kb", "session-s1");

        acme.members().delete("kb", doc);
        acme.members().delete("kb", doc);
        assertThat(acme.members().findAll("kb")).containsExactly(file);

        acme.definitions().deleteById("kb");
        assertThat(acme.members().findAll("kb")).isEmpty();
        assertThat(acme.members().findStores(file)).containsExactly("session-s1");
    }

    @Test
    void index_definitions_round_trip() {
        PgVectorStorePersistence acme = persistence(ACME);
        IndexDefinition big = IndexDefinition.pgvector("big-kb").withTable("mc_embedding_big").withDescription("large");

        acme.indexes().save(big);
        acme.indexes().save(big);

        assertThat(acme.indexes().findAll()).containsExactly(big);
        assertThat(acme.indexes().findById("big-kb")).contains(big);
        acme.indexes().deleteById("big-kb");
        assertThat(acme.indexes().findAll()).isEmpty();
    }
}
