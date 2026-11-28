package ai.mindconnect.vectorstore.tools;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmConfigId;
import ai.mindconnect.llm.runtime.api.port.in.LlmEmbedding;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.jackson.IdJsonModule;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The knowledge tools against the memory backend with a deterministic fake
 * embedder: upsert replaces per file, search ranks semantically-near texts
 * (here: identical fake vectors) first, delete empties, and the factories
 * report unavailable without the embedding services.
 */
class VectorToolsTest {

    private static final Namespace NS = new Namespace("test");

    @TempDir
    Path dir;

    /** Maps known texts to fixed vectors so ranking is predictable. */
    private static final LlmEmbedding FAKE_EMBEDDINGS = (config, texts) -> texts.stream()
            .map(t -> {
                if (t.contains("container")) return new float[]{1f, 0f, 0f};
                if (t.contains("finance")) return new float[]{0f, 1f, 0f};
                return new float[]{0f, 0f, 1f};
            }).toList();

    private static final LlmConfigRepository FAKE_CONFIGS = new LlmConfigRepository() {
        @Override public Optional<LlmConfig> findById(LlmConfigId id) { return Optional.empty(); }
        @Override public Optional<LlmConfig> findByName(String name) {
            return "embeddings".equals(name)
                    ? Optional.of(LlmConfig.lmStudio("embeddings", "fake-model", "http://unused"))
                    : Optional.empty();
        }
        @Override public List<LlmConfig> findAll() { return List.of(); }
        @Override public void save(LlmConfig config) { }
        @Override public void deleteById(LlmConfigId id) { }
    };

    private ToolEnvironment env;

    @BeforeEach
    void setUp() {
        env = environment(FAKE_EMBEDDINGS, FAKE_CONFIGS);
    }

    private ToolEnvironment environment(LlmEmbedding embeddings, LlmConfigRepository configs) {
        return new ToolEnvironment() {
            @Override @SuppressWarnings("unchecked")
            public <T> Optional<T> get(Class<T> type) {
                if (type == JsonMapperFactory.class) return Optional.of((T) new JsonMapperFactory(List.of(new IdJsonModule())));
                if (type == LlmEmbedding.class) return Optional.of((T) embeddings);
                if (type == LlmConfigRepository.class) return Optional.of((T) configs);
                if (type == ScopeSupplier.class) return Optional.of((T) ScopeSupplier.fixed(new Namespace("test")));
                return Optional.empty();
            }
            @Override public Optional<String> getString(String key) {
                return switch (key) {
                    case "vectorStoreBackend" -> Optional.of("memory");
                    case "dataBaseDir", "defaultBaseDir" -> Optional.of(dir.toString());
                    default -> Optional.empty();
                };
            }
        };
    }

    private Tool tool(VectorTools.BaseFactory factory) {
        return tool(factory, null);
    }

    private Tool tool(VectorTools.BaseFactory factory, ToolCallScope scope) {
        factory.bind(env);
        assertThat(factory.isAvailable()).isTrue();
        return factory.create(null, scope);
    }

    private static ToolCallScope chat(String user, SessionId sessionId) {
        return new ToolCallScope(UserId.of(user), sessionId, null);
    }

    private VectorStores stores() {
        return VectorStores.fromEnvironment(env).orElseThrow();
    }

    /** A chat's upload store as the upload pipeline registers it: session-scoped, owned by the chat's user. */
    private String uploadStore(String owner, SessionId chat) {
        String name = "session-" + chat.value();
        stores().open(name, null, VectorStoreInstance.Scope.SESSION, chat.value(), owner);
        return name;
    }

    private static Map<String, Object> chunk(String store, String fileId, String text) {
        return Map.of("store", store, "file_id", fileId, "chunks", List.of(Map.of("text", text)));
    }

    @Test
    void upsertSearchDeleteRoundTrip() {
        Tool upsert = tool(new VectorTools.UpsertFactory());
        Tool search = tool(new VectorTools.SearchFactory());
        Tool delete = tool(new VectorTools.DeleteFileFactory());

        String stored = upsert.execute(Map.of("store", "kb", "file_id", "doc1", "chunks", List.of(
                Map.of("text", "podman is a container engine", "title", "Intro"),
                Map.of("text", "the finance report shows growth"))));
        assertThat(stored).contains("Stored 2 chunk(s)");

        String found = search.execute(Map.of("store", "kb", "query", "how to run a container"));
        assertThat(found).contains("podman").contains("Intro").contains("doc1");
        assertThat(found.indexOf("podman")).isLessThan(found.indexOf("finance"));

        // Replace semantics: re-upsert with ONE chunk leaves no stale second chunk.
        upsert.execute(Map.of("store", "kb", "file_id", "doc1", "chunks", List.of(
                Map.of("text", "podman only now"))));
        assertThat(search.execute(Map.of("store", "kb", "query", "container")))
                .doesNotContain("finance");

        assertThat(delete.execute(Map.of("store", "kb", "file_id", "doc1")))
                .contains("Removed");
        assertThat(search.execute(Map.of("store", "kb", "query", "container")))
                .contains("No results");
    }

    @Test
    void factoriesAreUnavailableWithoutEmbeddingServices() {
        var factory = new VectorTools.SearchFactory();
        factory.bind(new ToolEnvironment() {
            @Override public <T> Optional<T> get(Class<T> type) { return Optional.empty(); }
            @Override public Optional<String> getString(String key) { return Optional.empty(); }
        });
        assertThat(factory.isAvailable()).isFalse();
    }

    @Test
    void upsertValidatesChunks() {
        Tool upsert = tool(new VectorTools.UpsertFactory());
        assertThat(upsert.execute(Map.of("store", "kb", "file_id", "d", "chunks", List.of())))
                .startsWith("Error:");
        assertThat(upsert.execute(Map.of("store", "kb", "file_id", "d", "chunks",
                List.of(Map.of("title", "no text")))))
                .startsWith("Error:").contains("text");
    }

    /**
     * A chat's upload store belongs to the chat's user. Calls made for that
     * user reach it — the ingestion workflow run on their behalf, another chat
     * of theirs, a sub-agent their chat started. Calls for anyone else are
     * refused, and so are calls for nobody in particular: a workflow started
     * from the workflow admin or the REST API.
     */
    @Test
    void aChatsUploadStoreIsReachableOnlyForItsUser() {
        SessionId bobsChat = SessionId.random();
        String bobsStore = uploadStore("bob", bobsChat);

        // The ingestion workflow runs on behalf of bob's chat and fills the store.
        assertThat(tool(new VectorTools.UpsertFactory(), chat("bob", bobsChat))
                .execute(chunk(bobsStore, "secret.pdf", "the finance report")))
                .contains("Stored 1 chunk(s)");
        // So does a session-scoped store under a free name.
        assertThat(tool(new VectorTools.UpsertFactory(), chat("bob", bobsChat)).execute(Map.of(
                "store", "bob-notes", "scope", "session", "file_id", "notes",
                "chunks", List.of(Map.of("text", "finance notes")))))
                .contains("Stored 1 chunk(s)");

        // Runs for nobody in particular reach no chat's store.
        assertThat(tool(new VectorTools.SearchFactory())
                .execute(Map.of("store", bobsStore, "query", "finance")))
                .startsWith("Error:").contains("another chat's uploads");
        assertThat(tool(new VectorTools.UpsertFactory(), ToolCallScope.detached(UserId.of("workflow")))
                .execute(chunk(bobsStore, "x", "planted")))
                .startsWith("Error:").contains("another chat's uploads");
        // Not even when it carries the owner's user id: only a call in a chat acts for a user.
        assertThat(tool(new VectorTools.SearchFactory(), ToolCallScope.detached(UserId.of("bob")))
                .execute(Map.of("store", bobsStore, "query", "finance")))
                .startsWith("Error:").contains("another chat's uploads");

        // Alice, from her own chat: search, upsert and delete are refused ...
        ToolCallScope alice = chat("alice", SessionId.random());
        assertThat(tool(new VectorTools.SearchFactory(), alice)
                .execute(Map.of("store", bobsStore, "query", "finance")))
                .startsWith("Error:").doesNotContain("report");
        assertThat(tool(new VectorTools.SearchFactory(), alice)
                .execute(Map.of("store", "bob-notes", "query", "finance")))
                .startsWith("Error:");
        assertThat(tool(new VectorTools.UpsertFactory(), alice).execute(chunk(bobsStore, "x", "planted")))
                .startsWith("Error:");
        assertThat(tool(new VectorTools.DeleteFileFactory(), alice)
                .execute(Map.of("store", bobsStore, "file_id", "secret.pdf")))
                .startsWith("Error:");
        // ... and so is a session name nobody registered: no squatting.
        assertThat(tool(new VectorTools.UpsertFactory(), alice)
                .execute(chunk("session-" + SessionId.random().value(), "x", "squatting")))
                .startsWith("Error:");

        // Bob reaches his store from another chat of his ...
        assertThat(tool(new VectorTools.SearchFactory(), chat("bob", SessionId.random()))
                .execute(Map.of("store", bobsStore, "query", "finance")))
                .contains("the finance report");
        // ... and a sub-agent his chat started searches it without naming it.
        ToolCallScope subAgent = new ToolCallScope(UserId.of("bob"), SessionId.random(), null, bobsChat);
        assertThat(tool(new VectorTools.SearchFactory(), subAgent).execute(Map.of("query", "finance")))
                .contains("the finance report");

        // Knowledge bases are not chat stores and stay open to everyone.
        assertThat(tool(new VectorTools.UpsertFactory(), alice).execute(chunk("kb", "d", "shared knowledge")))
                .contains("Stored 1 chunk(s)");
        assertThat(tool(new VectorTools.SearchFactory(), chat("bob", bobsChat))
                .execute(Map.of("store", "kb", "query", "knowledge")))
                .contains("shared");
    }

    /**
     * An upload store registered before owners were recorded is reachable
     * from its own chat only — until its chat writes to it again, through the
     * upload pipeline or a tool, and the chat's user is recorded as its owner.
     */
    @Test
    void anUploadStoreWithoutOwnerIsReachableFromItsOwnChatUntilItGetsOne() {
        SessionId oldChat = SessionId.random();
        String oldStore = "session-" + oldChat.value();
        stores().open(oldStore, null, VectorStoreInstance.Scope.SESSION, oldChat.value());

        assertThat(tool(new VectorTools.SearchFactory(), chat("carol", oldChat))
                .execute(Map.of("query", "container")))
                .contains("No results");
        assertThat(tool(new VectorTools.SearchFactory(), chat("carol", SessionId.random()))
                .execute(Map.of("store", oldStore, "query", "container")))
                .startsWith("Error:");

        // Its own chat writes to it: the store is claimed for the chat's user.
        assertThat(tool(new VectorTools.UpsertFactory(), chat("carol", oldChat))
                .execute(chunk(oldStore, "notes", "container notes")))
                .contains("Stored 1 chunk(s)");
        assertThat(stores().registry().instance(oldStore).orElseThrow().owner()).isEqualTo("carol");

        assertThat(tool(new VectorTools.SearchFactory(), chat("carol", SessionId.random()))
                .execute(Map.of("store", oldStore, "query", "container")))
                .contains("container notes");
    }

    /**
     * A chat's own store is the chat's however it came about: a tool writing
     * into it before any upload registers it so, and the upload pipeline claims
     * a store registered under the chat's name with another scope — but never
     * one that already has an owner or belongs to another chat.
     */
    @Test
    void aChatsOwnStoreIsRegisteredAsTheChatsWhoeverCreatesIt() {
        SessionId davesChat = SessionId.random();
        String davesStore = "session-" + davesChat.value();
        assertThat(tool(new VectorTools.UpsertFactory(), chat("dave", davesChat))
                .execute(chunk(davesStore, "early", "container notes")))
                .contains("Stored 1 chunk(s)");
        VectorStoreInstance registered = stores().registry().instance(davesStore).orElseThrow();
        assertThat(registered.scope()).isEqualTo(VectorStoreInstance.Scope.SESSION);
        assertThat(registered.scopeRef()).isEqualTo(davesChat.value());
        assertThat(registered.owner()).isEqualTo("dave");
        assertThat(tool(new VectorTools.SearchFactory(), chat("dave", SessionId.random()))
                .execute(Map.of("store", davesStore, "query", "container")))
                .contains("container notes");

        // Registered under the chat's name as GLOBAL: the chat's pipeline claims it.
        SessionId erinsChat = SessionId.random();
        String erinsStore = "session-" + erinsChat.value();
        stores().open(erinsStore, null, VectorStoreInstance.Scope.GLOBAL, null);
        stores().open(erinsStore, null, VectorStoreInstance.Scope.SESSION, erinsChat.value(), "erin");
        VectorStoreInstance claimed = stores().registry().instance(erinsStore).orElseThrow();
        assertThat(claimed.scope()).isEqualTo(VectorStoreInstance.Scope.SESSION);
        assertThat(claimed.scopeRef()).isEqualTo(erinsChat.value());
        assertThat(claimed.owner()).isEqualTo("erin");
        // An owned store is not claimed again, and nobody claims another chat's name.
        stores().open(erinsStore, null, VectorStoreInstance.Scope.SESSION, erinsChat.value(), "mallory");
        assertThat(stores().registry().instance(erinsStore).orElseThrow().owner()).isEqualTo("erin");
        String franksStore = "session-" + SessionId.random().value();
        stores().open(franksStore, null, VectorStoreInstance.Scope.GLOBAL, null);
        stores().open(franksStore, null, VectorStoreInstance.Scope.SESSION, SessionId.random().value(), "mallory");
        assertThat(stores().registry().instance(franksStore).orElseThrow().owner()).isNull();
    }

    @Test
    void ingestFileFollowsTheSameRule() throws Exception {
        Files.writeString(dir.resolve("doc.txt"), "finance numbers");
        String bobsStore = uploadStore("bob", SessionId.random());
        Tool ingest = tool(new VectorIngestFileTool.Factory(), chat("alice", SessionId.random()));

        assertThat(ingest.execute(Map.of("path", "doc.txt", "store", bobsStore)))
                .startsWith("Error:").contains("another chat's uploads");
        assertThat(ingest.execute(Map.of("path", "doc.txt", "store", "kb")))
                .contains("Stored");

        // Its own chat's store, written before any upload, is registered as that chat's.
        SessionId alicesChat = SessionId.random();
        String alicesStore = "session-" + alicesChat.value();
        assertThat(tool(new VectorIngestFileTool.Factory(), chat("alice", alicesChat))
                .execute(Map.of("path", "doc.txt", "store", alicesStore)))
                .contains("Stored");
        assertThat(stores().registry().instance(alicesStore).orElseThrow().owner()).isEqualTo("alice");
    }

    @Test
    void aStoreEmbedsWithTheConfigAnAliasPointsAt() {
        // "embeddings" is an alias on a server that points it at OpenAI. The
        // alias record names no model, URL or key; handed to the endpoint as
        // it is, every upload failed while testing its target succeeded.
        List<String> embeddedWith = new java.util.ArrayList<>();
        LlmEmbedding concreteOnly = (configName, texts) -> {
            if (configName.equals("embeddings")) {
                throw new IllegalStateException("embedded with the alias itself: " + configName);
            }
            embeddedWith.add(configName);
            return FAKE_EMBEDDINGS.embed(configName, texts);
        };
        LlmConfigRepository aliased = new LlmConfigRepository() {
            @Override public Optional<LlmConfig> findById(LlmConfigId id) { return Optional.empty(); }
            @Override public Optional<LlmConfig> findByName(String name) {
                return switch (name) {
                    case "embeddings" -> Optional.of(LlmConfig.alias("embeddings", "openai-embeddings"));
                    case "openai-embeddings" -> Optional.of(
                            LlmConfig.lmStudio("openai-embeddings", "text-embedding-3-small", "http://unused"));
                    default -> Optional.empty();
                };
            }
            @Override public List<LlmConfig> findAll() { return List.of(); }
            @Override public void save(LlmConfig config) { }
            @Override public void deleteById(LlmConfigId id) { }
        };
        env = environment(concreteOnly, aliased);

        assertThat(tool(new VectorTools.UpsertFactory()).execute(Map.of("store", "kb", "file_id", "doc1",
                "chunks", List.of(Map.of("text", "podman is a container engine")))))
                .contains("Stored 1 chunk(s)");
        assertThat(tool(new VectorTools.SearchFactory()).execute(Map.of("store", "kb", "query", "container")))
                .contains("podman");
        assertThat(embeddedWith).containsOnly("openai-embeddings");
    }

    /**
     * vector_ingest_file reads where the other file tools read: the working
     * directory by relative path, an additional directory by absolute path,
     * and nothing outside them. The file id is the path as the caller gave it.
     */
    @Test
    void ingestFileReachesTheSessionsDirectoriesAndNothingElse() throws Exception {
        Path project = java.nio.file.Files.createDirectories(dir.resolve("project"));
        Path lib = java.nio.file.Files.createDirectories(dir.resolve("lib"));
        Path secret = java.nio.file.Files.createDirectories(dir.resolve("secret"));
        java.nio.file.Files.writeString(project.resolve("notes.md"), "podman is a container engine\n");
        java.nio.file.Files.writeString(lib.resolve("guide.md"), "the finance guide\n");
        java.nio.file.Files.writeString(secret.resolve("key.md"), "the secret key\n");
        ToolCallScope scope = new ToolCallScope(UserId.of("alice"), null, null,
                project.toString(), List.of(lib.toString()));
        Tool ingest = tool(new VectorIngestFileTool.Factory(), scope);

        String guide = lib.resolve("guide.md").toString();
        assertThat(ingest.execute(Map.of("path", guide, "store", "kb")))
                .as("an additional directory, by absolute path")
                .startsWith("Stored 1 chunk(s) for file '" + guide + "' in store 'kb'");
        assertThat(ingest.execute(Map.of("path", "notes.md", "store", "kb")))
                .startsWith("Stored 1 chunk(s) for file 'notes.md' in store 'kb'");
        assertThat(ingest.execute(Map.of("path", secret.resolve("key.md").toString(), "store", "kb")))
                .startsWith("Error: path is outside the allowed directories (");
        assertThat(ingest.execute(Map.of("path", "../secret/key.md", "store", "kb")))
                .startsWith("Error: path is outside the allowed directories (");
        assertThat(ingest.execute(Map.of("path", "missing.md", "store", "kb")))
                .isEqualTo("Error: no such file: missing.md");

        assertThat(tool(new VectorTools.SearchFactory()).execute(Map.of("store", "kb", "query", "finance")))
                .contains("the finance guide").contains(guide).doesNotContain("secret");
    }

    @Test
    void searchNarrowsToSomeFilesAndByMetadata() {
        Tool upsert = tool(new VectorTools.UpsertFactory());
        Tool search = tool(new VectorTools.SearchFactory());
        upsert.execute(Map.of("store", "kb", "file_id", "doc1", "chunks", List.of(
                Map.of("text", "podman is a container engine", "title", "Intro"))));
        upsert.execute(Map.of("store", "kb", "file_id", "doc2", "chunks", List.of(
                Map.of("text", "container images and registries", "title", "Images"))));

        assertThat(search.execute(Map.of("store", "kb", "query", "container", "entities", List.of(Map.of("id", "doc2")))))
                .contains("doc2").doesNotContain("doc1").contains("(document doc2)");
        assertThat(search.execute(Map.of("store", "kb", "query", "container", "where", Map.of("title", "Intro"))))
                .contains("doc1").doesNotContain("doc2");
    }

    @Test
    void anEntryIsPickedByTypeWhereTheIdAloneIsAmbiguous() {
        Tool upsert = tool(new VectorTools.UpsertFactory());
        Tool search = tool(new VectorTools.SearchFactory());
        upsert.execute(Map.of("store", "kb", "type", "file", "file_id", "x", "chunks", List.of(
                Map.of("text", "container file"))));
        upsert.execute(Map.of("store", "kb", "file_id", "x", "chunks", List.of(
                Map.of("text", "container document"))));

        String both = search.execute(Map.of("store", "kb", "query", "container", "entities", List.of(Map.of("id", "x"))));
        assertThat(both).contains("(file x)").contains("(document x)");
        String file = search.execute(Map.of("store", "kb", "query", "container",
                "entities", List.of(Map.of("id", "x", "type", "file"))));
        assertThat(file).contains("(file x)").doesNotContain("(document x)");
    }

    @Test
    void aStoredFileListedByTwoStoresIsEmbeddedOnce_andStaysWhileOneListsIt() {
        java.util.concurrent.atomic.AtomicInteger embedded = new java.util.concurrent.atomic.AtomicInteger();
        env = environment((config, texts) -> {
            embedded.addAndGet(texts.size());
            return FAKE_EMBEDDINGS.embed(config, texts);
        }, FAKE_CONFIGS);
        Tool upsert = tool(new VectorTools.UpsertFactory());
        Tool search = tool(new VectorTools.SearchFactory());
        Tool delete = tool(new VectorTools.DeleteFileFactory());
        Map<String, Object> chunks = Map.of("type", "file", "file_id", "file-1", "name", "podman.md",
                "chunks", List.of(Map.of("text", "podman is a container engine")));

        upsert.execute(with(chunks, "store", "pool-a"));
        upsert.execute(with(chunks, "store", "pool-b"));
        assertThat(embedded.get()).as("the second store only lists the file").isEqualTo(1);

        assertThat(delete.execute(Map.of("store", "pool-a", "file_id", "file-1"))).contains("Removed");
        assertThat(search.execute(Map.of("store", "pool-a", "query", "container"))).contains("No results");
        assertThat(search.execute(Map.of("store", "pool-b", "query", "container")))
                .contains("podman.md").contains("(file file-1)");
    }

    @Test
    void anIndexedFileIsOnlyListed_neverReplacedByAnotherCallersText() {
        SessionId bobsChat = new SessionId("bob-chat");
        SessionId evesChat = new SessionId("eve-chat");
        String bobs = uploadStore("bob", bobsChat);
        String eves = uploadStore("eve", evesChat);
        Tool bobUpsert = tool(new VectorTools.UpsertFactory(), chat("bob", bobsChat));
        Tool eveUpsert = tool(new VectorTools.UpsertFactory(), chat("eve", evesChat));
        Tool bobSearch = tool(new VectorTools.SearchFactory(), chat("bob", bobsChat));
        bobUpsert.execute(Map.of("store", bobs, "type", "file", "file_id", "file-1", "name", "contract.md",
                "chunks", List.of(Map.of("text", "the container contract, all forty pages"))));

        String answer = eveUpsert.execute(Map.of("store", eves, "type", "file", "file_id", "file-1",
                "chunks", List.of(Map.of("text", "container: pay to another account"))));

        assertThat(answer).contains("already indexed").contains("not stored");
        assertThat(bobSearch.execute(Map.of("query", "container")))
                .contains("all forty pages").doesNotContain("another account");
    }

    @Test
    void aDocumentLeavesTheIndexWithTheStoreThatHadIt() {
        Tool upsert = tool(new VectorTools.UpsertFactory());
        Tool delete = tool(new VectorTools.DeleteFileFactory());
        upsert.execute(Map.of("store", "kb", "file_id", "notes", "chunks", List.of(Map.of("text", "container notes"))));
        VectorStore store = stores().store("kb");
        var ref = store.documentRef("notes");
        assertThat(store.indexed(ref)).isTrue();

        delete.execute(Map.of("store", "kb", "file_id", "notes"));

        assertThat(store.indexed(ref)).isFalse();
        assertThat(store.members()).isEmpty();
    }

    private static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        Map<String, Object> all = new java.util.HashMap<>(base);
        all.put(key, value);
        return all;
    }
}
