package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexKind;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The registry files a namespace wrote before the vector stores had modules of their own read as they are. */
class FormerRecordFormatTest {

    @TempDir
    Path dir;

    private FileVectorStorePersistence persistence() {
        return new FileVectorStorePersistence(dir, ScopeSupplier.withHome(new Namespace("acme")),
                new JsonMapperFactory(List.of()));
    }

    private void write(String kind, String key, String json) throws IOException {
        Path file = dir.resolve("acme/vector-stores").resolve(kind).resolve(key + ".json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, json);
    }

    @Test
    void a_former_chat_store_reads_with_its_scope_owner_and_index() throws Exception {
        write("instances", "session-s1", """
                {
                  "name" : "session-s1",
                  "templateName" : "chat-uploads",
                  "embeddingConfig" : "embeddings",
                  "ingestionWorkflow" : "file-ingestion",
                  "metadata" : { "description" : "Per-chat-session upload stores (auto-created)" },
                  "scope" : "SESSION",
                  "scopeRef" : "s1",
                  "owner" : "alice",
                  "createdAt" : "2026-09-01T08:00:00.123Z",
                  "index" : "chat-uploads",
                  "retired" : "a field no longer read"
                }""");

        VectorStoreDefinition store = persistence().definitions().findById("session-s1").orElseThrow();

        assertThat(store.templateName()).contains("chat-uploads");
        assertThat(store.ingestionWorkflow()).contains("file-ingestion");
        assertThat(store.metadata()).containsEntry("description", "Per-chat-session upload stores (auto-created)");
        assertThat(store.scope()).isEqualTo(StoreScope.session(SessionId.of("s1")));
        assertThat(store.owner()).contains(UserId.of("alice"));
        assertThat(store.createdAt()).isEqualTo(Instant.parse("2026-09-01T08:00:00.123Z"));
        assertThat(store.index()).contains("chat-uploads");
    }

    @Test
    void a_global_store_without_template_owner_or_index_and_a_session_store_without_reference_read_as_global()
            throws Exception {
        write("instances", "kb", """
                { "name" : "kb", "embeddingConfig" : "embeddings", "scope" : "GLOBAL",
                  "createdAt" : "2026-01-01T00:00:00Z" }""");
        write("instances", "lost", """
                { "name" : "lost", "embeddingConfig" : "embeddings", "scope" : "SESSION", "scopeRef" : null,
                  "owner" : "bob", "createdAt" : "2026-01-01T00:00:00Z" }""");

        VectorStoreDefinition kb = persistence().definitions().findById("kb").orElseThrow();
        VectorStoreDefinition lost = persistence().definitions().findById("lost").orElseThrow();

        assertThat(kb.scope()).isEqualTo(StoreScope.GLOBAL);
        assertThat(kb.templateName()).isEmpty();
        assertThat(kb.owner()).isEmpty();
        assertThat(kb.index()).isEmpty();
        assertThat(kb.metadata()).isEmpty();
        assertThat(lost.scope()).isEqualTo(StoreScope.GLOBAL);
        assertThat(lost.owner()).contains(UserId.of("bob"));
    }

    @Test
    void a_former_template_and_index_read_and_a_definition_is_written_in_the_same_shape() throws Exception {
        write("templates", "knowledge", """
                { "name" : "knowledge", "embeddingConfig" : "embeddings", "ingestionWorkflow" : null,
                  "metadata" : { }, "version" : 3, "index" : "big-kb" }""");
        write("indexes", "big-kb", """
                { "name" : "big-kb", "kind" : "pgvector", "table" : "mc_embedding_big", "url" : null,
                  "user" : null, "password" : null, "directory" : null, "description" : "large" }""");

        assertThat(persistence().templates().findById("knowledge")).contains(
                VectorStoreTemplate.of("knowledge", "embeddings").withVersion(3L).withIndex("big-kb"));
        IndexDefinition index = persistence().indexes().findById("big-kb").orElseThrow();
        assertThat(index.kind()).isEqualTo(IndexKind.PGVECTOR);
        assertThat(index.effectiveTable()).isEqualTo("mc_embedding_big");

        persistence().definitions().save(VectorStoreDefinition.fromTemplate("session-s2",
                VectorStoreTemplate.of("chat-uploads", "embeddings").withMetadata(Map.of("a", "b")),
                StoreScope.session(SessionId.of("s2")), Optional.of(UserId.of("carol"))));
        assertThat(Files.readString(dir.resolve("acme/vector-stores/instances/session-s2.json")))
                .contains("\"scope\" : \"SESSION\"", "\"scopeRef\" : \"s2\"", "\"owner\" : \"carol\"",
                        "\"templateName\" : \"chat-uploads\"", "\"index\" : \"chat-uploads\"")
                .containsPattern("\"createdAt\" : \"\\d{4}-\\d\\d-\\d\\dT");
    }
}
