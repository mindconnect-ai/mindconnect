package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** The vector stores' records on files: one record per name, whoever writes it, in each namespace's directory. */
class FileVectorStoreRepositoriesTest {

    private static final Namespace ACME = new Namespace("acme");

    @TempDir
    Path dir;

    private FileVectorStorePersistence persistence() {
        return new FileVectorStorePersistence(dir, ScopeSupplier.withHome(ACME), new JsonMapperFactory(List.of()));
    }

    @Test
    void concurrent_registrations_of_one_store_agree_on_one_record() throws Exception {
        VectorStoreTemplate template = VectorStoreTemplate.of("chat-uploads", "embeddings");
        List<Future<VectorStoreDefinition>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 50; i++) {
                FileVectorStorePersistence persistence = persistence();
                VectorStoreDefinition candidate = VectorStoreDefinition.fromTemplate("session-s1",
                        template.withMetadata(Map.of("attempt", Integer.toString(i))),
                        StoreScope.session(SessionId.of("s1")), Optional.of(UserId.of("alice")));
                futures.add(pool.submit(() -> persistence.definitions().saveIfAbsent(candidate)));
            }
        }

        VectorStoreDefinition first = futures.get(0).get();
        for (Future<VectorStoreDefinition> future : futures) {
            assertThat(future.get()).isEqualTo(first);
        }
        assertThat(persistence().definitions().findById("session-s1")).contains(first);
        try (var files = Files.list(dir.resolve("acme/vector-stores/instances"))) {
            assertThat(files).hasSize(1);
        }
    }

    @Test
    void templates_and_definitions_round_trip() {
        FileVectorStorePersistence persistence = persistence();
        VectorStoreTemplate template = VectorStoreTemplate.of("Chat Uploads", "embeddings")
                .withMetadata(Map.of("description", "per chat"));

        VectorStoreTemplate saved = persistence.templates().save(template);
        VectorStoreDefinition definition = persistence.definitions().saveIfAbsent(
                VectorStoreDefinition.fromTemplate("docs", template, StoreScope.GLOBAL, Optional.empty()));

        assertThat(saved.version()).contains(1L);
        assertThat(persistence.templates().findById("Chat Uploads")).contains(saved);
        assertThat(persistence.templates().findAll()).containsExactly(saved);
        assertThat(persistence.definitions().findAll()).containsExactly(definition);
        persistence.definitions().deleteById("docs");
        assertThat(persistence.definitions().findById("docs")).isEmpty();
    }

    @Test
    void members_are_listed_removed_and_go_with_the_store() {
        FileVectorStorePersistence persistence = persistence();
        EntityRef file = EntityRef.of(EntityType.FILE, EntityRef.FILE_STORE, "file-1");
        EntityRef doc = EntityRef.of(EntityType.DOCUMENT, "kb", "notes.md");
        persistence.definitions().saveIfAbsent(VectorStoreDefinition.fromTemplate("kb",
                VectorStoreTemplate.of("default", "embeddings"), StoreScope.GLOBAL, Optional.empty()));

        persistence.members().save("kb", file);
        persistence.members().save("kb", doc);
        persistence.members().save("kb", file);
        persistence.members().save("session-s1", file);

        assertThat(persistence.members().findAll("kb")).containsExactly(file, doc);
        assertThat(persistence.members().findAll("KB")).as("found by key, like the definition").containsExactly(file, doc);
        assertThat(persistence.members().findStores(file)).containsExactlyInAnyOrder("kb", "session-s1");

        persistence.members().delete("kb", doc);
        persistence.members().delete("kb", doc);
        assertThat(persistence.members().findAll("kb")).containsExactly(file);

        persistence.definitions().deleteById("kb");
        assertThat(persistence.members().findAll("kb")).isEmpty();
        assertThat(persistence.members().findStores(file)).containsExactly("session-s1");
    }

    @Test
    void index_definitions_round_trip_in_their_former_shape() throws Exception {
        FileVectorStorePersistence persistence = persistence();
        IndexDefinition big = IndexDefinition.pgvector("big-kb").withTable("mc_embedding_big").withDescription("large");

        persistence.indexes().save(big);
        persistence.indexes().save(big);

        assertThat(persistence.indexes().findAll()).containsExactly(big);
        assertThat(persistence.indexes().findById("big-kb")).contains(big);
        assertThat(Files.readString(dir.resolve("acme/vector-stores/indexes/big-kb.json")))
                .contains("\"kind\" : \"pgvector\"").contains("\"table\" : \"mc_embedding_big\"")
                .doesNotContain("\"pgvector\" :");
        persistence.indexes().deleteById("big-kb");
        assertThat(persistence.indexes().findAll()).isEmpty();
    }

    @Test
    void each_namespace_has_its_own_records() {
        persistence().definitions().saveIfAbsent(VectorStoreDefinition.fromTemplate("kb",
                VectorStoreTemplate.of("default", "embeddings"), StoreScope.GLOBAL, Optional.empty()));

        FileVectorStorePersistence other = new FileVectorStorePersistence(dir,
                ScopeSupplier.withHome(new Namespace("other")), new JsonMapperFactory(List.of()));

        assertThat(other.definitions().findAll()).isEmpty();
        assertThat(persistence().definitions().findById("kb")).isPresent();
    }
}
