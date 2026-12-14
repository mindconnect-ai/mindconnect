package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.plugin.VectorStorePersistence;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The persistence setting of the vector stores decides, once, where their records and indexes live. */
class FileVectorStorePluginTest {

    private static final Namespace ACME = new Namespace("acme");

    @TempDir
    Path dir;

    private VectorStoreService install(Persistence persistence) {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.set(SharedSetting.DATA_DIRECTORY, dir);
        registry.get(SettingService.class).set(VectorStorePlugin.STORE, PersistenceSetting.of(persistence));
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(ACME));
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()));
        registry.provide(LlmEmbeddingGateway.class, FakeEmbeddings::gateway);
        registry.provide(LlmConfigRepository.class, () -> FakeEmbeddings.configs(() -> { }));
        registry.install(new VectorStorePlugin());
        registry.install(new FileVectorStorePlugin());
        return registry.get(VectorStoreService.class);
    }

    private static void indexOne(VectorStoreService stores) {
        VectorStore docs = stores.getOrCreate("docs", ai.mindconnect.vectorstore.domain.VectorStoreSpec.of());
        docs.index(docs.documentRef("hello"), "1", List.of(TextChunk.of("a container")));
    }

    @Test
    void under_file_persistence_the_records_and_the_built_in_indexes_are_files() {
        VectorStoreService stores = install(Persistence.FILE);

        indexOne(stores);

        assertThat(dir.resolve("acme/vector-stores/instances/docs.json")).exists();
        assertThat(dir.resolve("acme/embeddings/entries")).isDirectory();
        assertThat(stores.findIndexes()).extracting(IndexView::location)
                .allSatisfy(location -> assertThat(location).startsWith("Files in ").endsWith(" — file persistence"));
        assertThat(install(Persistence.FILE).findDefinition("docs")).as("kept across a restart").isPresent();
    }

    @Test
    void a_store_of_before_on_a_jsonl_file_is_imported_on_first_use() throws Exception {
        Path jsonl = dir.resolve("acme/vector-stores/kb.jsonl");
        Files.createDirectories(jsonl.getParent());
        Files.writeString(jsonl, """
                {"id":"a:0","fileId":"a.md","ordinal":0,"text":"podman is a container engine","metadata":{},"embedding":[1.0,0.0,0.0]}
                {"id":"b:0","fileId":"b.md","ordinal":0,"text":"the finance report","metadata":{},"embedding":[0.0,0.0,1.0]}
                """);

        VectorStoreService stores = install(Persistence.FILE);

        assertThat(stores.get("kb").members()).extracting(ref -> ref.id()).containsExactlyInAnyOrder("a.md", "b.md");
        assertThat(stores.get("kb").chunkCount()).isEqualTo(2);
    }

    @Test
    void under_memory_persistence_nothing_is_written() throws Exception {
        VectorStoreService stores = install(Persistence.MEMORY);

        indexOne(stores);

        assertThat(stores.findDefinition("docs")).isPresent();
        assertThat(stores.get("docs").chunkCount()).isEqualTo(1);
        try (var files = Files.list(dir)) {
            assertThat(files).isEmpty();
        }
        assertThat(stores.findIndexes()).extracting(IndexView::location)
                .allSatisfy(location -> assertThat(location).startsWith("In memory"));
        assertThat(install(Persistence.MEMORY).findDefinition("docs")).as("gone with the process").isEmpty();
    }

    @Test
    void the_file_plugin_leaves_the_records_alone_under_postgres_but_opens_file_indexes() {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.set(SharedSetting.DATA_DIRECTORY, dir);
        registry.get(SettingService.class).set(VectorStorePlugin.STORE, PersistenceSetting.of(Persistence.POSTGRES));
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(ACME));
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()));
        registry.install(new VectorStorePlugin());
        registry.install(new FileVectorStorePlugin());

        assertThat(registry.get(VectorStorePersistence.class)).isNotInstanceOf(FileVectorStorePersistence.class);
        assertThat(registry.get(VectorStoreService.class).findIndexes()).extracting(IndexView::location)
                .allSatisfy(location -> assertThat(location).startsWith("Files in ")
                        .contains("the pgvector module (mc-vector-store-pgvector) is not installed"));
    }
}
