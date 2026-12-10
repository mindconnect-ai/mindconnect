package ai.mindconnect.vectorstore.tools;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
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
    private static final LlmEmbeddingGateway FAKE_EMBEDDINGS = (config, texts) -> texts.stream()
            .map(t -> {
                if (t.contains("container")) return new float[]{1f, 0f, 0f};
                if (t.contains("finance")) return new float[]{0f, 1f, 0f};
                return new float[]{0f, 0f, 1f};
            }).toList();

    private static final LlmConfigRepository FAKE_CONFIGS = new LlmConfigRepository() {
        @Override public Optional<LlmConfig> findById(LlmConfigId id) { return Optional.empty(); }
        @Override public Optional<LlmConfig> findByName(String name) {
            return "embeddings".equals(name)
                    ? Optional.of(LlmConfig.of("embeddings", StandardLlmModelProvider.LM_STUDIO, "fake-model")
                            .withBaseUrl("http://unused"))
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

    private ToolEnvironment environment(LlmEmbeddingGateway embeddings, LlmConfigRepository configs) {
        return new ToolEnvironment() {
            @Override @SuppressWarnings("unchecked")
            public <T> Optional<T> get(Class<T> type) {
                if (type == JsonMapperFactory.class) return Optional.of((T) new JsonMapperFactory(List.of(new IdJsonModule())));
                if (type == LlmEmbeddingGateway.class) return Optional.of((T) embeddings);
                if (type == LlmConfigRepository.class) return Optional.of((T) configs);
                if (type == ScopeSupplier.class) return Optional.of((T) ScopeSupplier.fixed(new Namespace("test")));
                return Optional.empty();
            }
            @Override public Optional<String> getString(String key) {
                return switch (key) {
                    case "vectorStorePersistence" -> Optional.of("file");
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
        return factory.create(null, Optional.ofNullable(scope));
    }

    private static ToolCallScope chat(String user, SessionId sessionId) {
        return ToolCallScope.ofSession(UserId.of(user), sessionId);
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

        String stored = answer(upsert, Map.of("store", "kb", "file_id", "doc1", "chunks", List.of(
                Map.of("text", "podman is a container engine", "title", "Intro"),
                Map.of("text", "the finance report shows growth"))));
        assertThat(stored).contains("Stored 2 chunk(s)");

        String found = answer(search, Map.of("store", "kb", "query", "how to run a container"));
        assertThat(found).contains("podman").contains("Intro").contains("doc1");
        assertThat(found.indexOf("podman")).isLessThan(found.indexOf("finance"));

        // Replace semantics: re-upsert with ONE chunk leaves no stale second chunk.
        answer(upsert, Map.of("store", "kb", "file_id", "doc1", "chunks", List.of(
                Map.of("text", "podman only now"))));
        assertThat(answer(search, Map.of("store", "kb", "query", "container")))
                .doesNotContain("finance");

        assertThat(answer(delete, Map.of("store", "kb", "file_id", "doc1")))
                .contains("Removed");
        assertThat(answer(search, Map.of("store", "kb", "query", "container")))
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
        assertThat(factory.unavailableBecause()).as("said by the registry to whoever names the tool")
                .contains("LlmEmbeddingGateway").contains("LlmConfigRepository");
    }

    @Test
    void upsertValidatesChunks() {
        Tool upsert = tool(new VectorTools.UpsertFactory());
        assertThat(answer(upsert, Map.of("store", "kb", "file_id", "d", "chunks", List.of())))
                .startsWith("Error:");
        assertThat(answer(upsert, Map.of("store", "kb", "file_id", "d", "chunks",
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
        assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("bob", bobsChat)), chunk(bobsStore, "secret.pdf", "the finance report")))
                .contains("Stored 1 chunk(s)");
        // So does a session-scoped store under a free name.
        assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("bob", bobsChat)), Map.of(
                "store", "bob-notes", "scope", "session", "file_id", "notes",
                "chunks", List.of(Map.of("text", "finance notes")))))
                .contains("Stored 1 chunk(s)");

        // Runs for nobody in particular reach no chat's store.
        assertThat(answer(tool(new VectorTools.SearchFactory()), Map.of("store", bobsStore, "query", "finance")))
                .startsWith("Error:").contains("another chat's uploads");
        assertThat(answer(tool(new VectorTools.UpsertFactory(), ToolCallScope.detached(UserId.of("workflow"))), chunk(bobsStore, "x", "planted")))
                .startsWith("Error:").contains("another chat's uploads");
        // Not even when it carries the owner's user id: only a call in a chat acts for a user.
        assertThat(answer(tool(new VectorTools.SearchFactory(), ToolCallScope.detached(UserId.of("bob"))), Map.of("store", bobsStore, "query", "finance")))
                .startsWith("Error:").contains("another chat's uploads");

        // Alice, from her own chat: search, upsert and delete are refused ...
        ToolCallScope alice = chat("alice", SessionId.random());
        assertThat(answer(tool(new VectorTools.SearchFactory(), alice), Map.of("store", bobsStore, "query", "finance")))
                .startsWith("Error:").doesNotContain("report");
        assertThat(answer(tool(new VectorTools.SearchFactory(), alice), Map.of("store", "bob-notes", "query", "finance")))
                .startsWith("Error:");
        assertThat(answer(tool(new VectorTools.UpsertFactory(), alice), chunk(bobsStore, "x", "planted")))
                .startsWith("Error:");
        assertThat(answer(tool(new VectorTools.DeleteFileFactory(), alice), Map.of("store", bobsStore, "file_id", "secret.pdf")))
                .startsWith("Error:");
        // ... and so is a session name nobody registered: no squatting.
        assertThat(answer(tool(new VectorTools.UpsertFactory(), alice), chunk("session-" + SessionId.random().value(), "x", "squatting")))
                .startsWith("Error:");

        // Bob reaches his store from another chat of his ...
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("bob", SessionId.random())), Map.of("store", bobsStore, "query", "finance")))
                .contains("the finance report");
        // ... and a sub-agent his chat started searches it without naming it.
        ToolCallScope subAgent = new ToolCallScope(Optional.of(UserId.of("bob")), Optional.of(SessionId.random()), Optional.empty(),
                Optional.of(bobsChat), ai.mindconnect.agent.loop.domain.SessionDirectories.NONE);
        assertThat(answer(tool(new VectorTools.SearchFactory(), subAgent), Map.of("query", "finance")))
                .contains("the finance report");

        // Knowledge bases are not chat stores and stay open to everyone.
        assertThat(answer(tool(new VectorTools.UpsertFactory(), alice), chunk("kb", "d", "shared knowledge")))
                .contains("Stored 1 chunk(s)");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("bob", bobsChat)), Map.of("store", "kb", "query", "knowledge")))
                .contains("shared");
    }

    /**
     * An upload store registered before owners were recorded is reachable
     * from its own chat only — until its chat writes to it again, through the
     * upload pipeline or a tool, and the chat's user is recorded as its owner.
     */
    @Test
    void aKnowledgeBaseIsTheAccessPolicysToAnswerWhereThereIsAGuard() {
        AccessGuard bobReadsOnly = new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return true;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return !(user.equals(UserId.of("bob")) && action == AccessAction.WRITE
                        && what.equals(AccessResource.VectorStore.of("kb")));
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
            }
        };
        ToolEnvironment unguarded = env;
        env = new ToolEnvironment() {
            @Override
            public <T> Optional<T> get(Class<T> type) {
                return type == AccessGuard.class ? Optional.of(type.cast(bobReadsOnly)) : unguarded.get(type);
            }

            @Override
            public Optional<String> getString(String key) {
                return unguarded.getString(key);
            }
        };

        assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("alice", SessionId.random())),
                chunk("kb", "d", "shared knowledge"))).contains("Stored 1 chunk(s)");
        assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("bob", SessionId.random())),
                chunk("kb", "x", "planted"))).isEqualTo("Error: you may not write store 'kb'.");
        assertThat(answer(tool(new VectorTools.DeleteFileFactory(), chat("bob", SessionId.random())),
                Map.of("store", "kb", "file_id", "d"))).isEqualTo("Error: you may not write store 'kb'.");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("bob", SessionId.random())),
                Map.of("store", "kb", "query", "knowledge"))).contains("shared knowledge");
    }

    @Test
    void anUploadStoreWithoutOwnerIsReachableFromItsOwnChatUntilItGetsOne() {
        SessionId oldChat = SessionId.random();
        String oldStore = "session-" + oldChat.value();
        stores().open(oldStore, null, VectorStoreInstance.Scope.SESSION, oldChat.value());

        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("carol", oldChat)), Map.of("query", "container")))
                .contains("No results");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("carol", SessionId.random())), Map.of("store", oldStore, "query", "container")))
                .startsWith("Error:");

        // Its own chat writes to it: the store is claimed for the chat's user.
        assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("carol", oldChat)), chunk(oldStore, "notes", "container notes")))
                .contains("Stored 1 chunk(s)");
        assertThat(stores().registry().instance(oldStore).orElseThrow().owner()).isEqualTo("carol");

        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("carol", SessionId.random())), Map.of("store", oldStore, "query", "container")))
                .contains("container notes");
    }

    /** The cases where the tools once decided otherwise than REST: see {@link ChatStorePolicy}. */
    @Test
    void theToolsFollowTheSharedRuleWhereTheyOnceDiffered() {
        // An owner's store whose chat is gone: the owner, from any chat of theirs.
        SessionId goneChat = SessionId.random();
        String goneStore = uploadStore("gina", goneChat);
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("gina", SessionId.random())), Map.of("store", goneStore, "query", "x")))
                .doesNotStartWith("Error:");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("hank", goneChat)), Map.of("store", goneStore, "query", "x")))
                .startsWith("Error:");

        // Session scope with no scopeRef: its owner only.
        stores().open("ivys-notes", null, VectorStoreInstance.Scope.SESSION, null, "ivy");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("ivy", SessionId.random())), Map.of("store", "ivys-notes", "query", "x")))
                .doesNotStartWith("Error:");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("hank", SessionId.random())), Map.of("store", "ivys-notes", "query", "x")))
                .startsWith("Error:");

        // A chat store's name with a leading blank or in capitals: no planting in another chat's store.
        SessionId judysChat = SessionId.random();
        for (String name : new String[] {" session-" + judysChat.value(), "SESSION-" + judysChat.value()}) {
            assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("hank", SessionId.random())), chunk(name, "x", "planted")))
                    .as(name).startsWith("Error:");
        }
        assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("judy", judysChat)), chunk(" session-" + judysChat.value(), "n", "own notes")))
                .contains("Stored 1 chunk(s)");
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
        assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("dave", davesChat)), chunk(davesStore, "early", "container notes")))
                .contains("Stored 1 chunk(s)");
        VectorStoreInstance registered = stores().registry().instance(davesStore).orElseThrow();
        assertThat(registered.scope()).isEqualTo(VectorStoreInstance.Scope.SESSION);
        assertThat(registered.scopeRef()).isEqualTo(davesChat.value());
        assertThat(registered.owner()).isEqualTo("dave");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("dave", SessionId.random())), Map.of("store", davesStore, "query", "container")))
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

        assertThat(answer(ingest, Map.of("path", "doc.txt", "store", bobsStore)))
                .startsWith("Error:").contains("another chat's uploads");
        assertThat(answer(ingest, Map.of("path", "doc.txt", "store", "kb")))
                .contains("Stored");

        // Its own chat's store, written before any upload, is registered as that chat's.
        SessionId alicesChat = SessionId.random();
        String alicesStore = "session-" + alicesChat.value();
        assertThat(answer(tool(new VectorIngestFileTool.Factory(), chat("alice", alicesChat)), Map.of("path", "doc.txt", "store", alicesStore)))
                .contains("Stored");
        assertThat(stores().registry().instance(alicesStore).orElseThrow().owner()).isEqualTo("alice");
    }

    @Test
    void aStoreEmbedsWithTheConfigAnAliasPointsAt() {
        // "embeddings" is an alias on a server that points it at OpenAI. The
        // alias record names no model, URL or key; handed to the endpoint as
        // it is, every upload failed while testing its target succeeded.
        List<String> embeddedWith = new java.util.ArrayList<>();
        LlmEmbeddingGateway concreteOnly = (configName, texts) -> {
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
                            LlmConfig.of("openai-embeddings", StandardLlmModelProvider.LM_STUDIO, "text-embedding-3-small")
                                    .withBaseUrl("http://unused"));
                    default -> Optional.empty();
                };
            }
            @Override public List<LlmConfig> findAll() { return List.of(); }
            @Override public void save(LlmConfig config) { }
            @Override public void deleteById(LlmConfigId id) { }
        };
        env = environment(concreteOnly, aliased);

        assertThat(answer(tool(new VectorTools.UpsertFactory()), Map.of("store", "kb", "file_id", "doc1",
                "chunks", List.of(Map.of("text", "podman is a container engine")))))
                .contains("Stored 1 chunk(s)");
        assertThat(answer(tool(new VectorTools.SearchFactory()), Map.of("store", "kb", "query", "container")))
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
        ToolCallScope scope = new ToolCallScope(Optional.of(UserId.of("alice")), Optional.empty(), Optional.empty(),
                Optional.empty(), new ai.mindconnect.agent.loop.domain.SessionDirectories(Optional.of(project), List.of(lib)));
        Tool ingest = tool(new VectorIngestFileTool.Factory(), scope);

        String guide = lib.resolve("guide.md").toString();
        assertThat(answer(ingest, Map.of("path", guide, "store", "kb")))
                .as("an additional directory, by absolute path")
                .startsWith("Stored 1 chunk(s) for file '" + guide + "' in store 'kb'");
        assertThat(answer(ingest, Map.of("path", "notes.md", "store", "kb")))
                .startsWith("Stored 1 chunk(s) for file 'notes.md' in store 'kb'");
        assertThat(answer(ingest, Map.of("path", secret.resolve("key.md").toString(), "store", "kb")))
                .startsWith("Error: path is outside the allowed directories (");
        assertThat(answer(ingest, Map.of("path", "../secret/key.md", "store", "kb")))
                .startsWith("Error: path is outside the allowed directories (");
        assertThat(answer(ingest, Map.of("path", "missing.md", "store", "kb")))
                .isEqualTo("Error: no such file: missing.md");

        assertThat(answer(tool(new VectorTools.SearchFactory()), Map.of("store", "kb", "query", "finance")))
                .contains("the finance guide").contains(guide).doesNotContain("secret");
    }

    @Test
    void searchNarrowsToSomeFilesAndByMetadata() {
        Tool upsert = tool(new VectorTools.UpsertFactory());
        Tool search = tool(new VectorTools.SearchFactory());
        answer(upsert, Map.of("store", "kb", "file_id", "doc1", "chunks", List.of(
                Map.of("text", "podman is a container engine", "title", "Intro"))));
        answer(upsert, Map.of("store", "kb", "file_id", "doc2", "chunks", List.of(
                Map.of("text", "container images and registries", "title", "Images"))));

        assertThat(answer(search, Map.of("store", "kb", "query", "container", "entities", List.of(Map.of("id", "doc2")))))
                .contains("doc2").doesNotContain("doc1").contains("(document doc2)");
        assertThat(answer(search, Map.of("store", "kb", "query", "container", "where", Map.of("title", "Intro"))))
                .contains("doc1").doesNotContain("doc2");
    }

    @Test
    void anEntryIsPickedByTypeWhereTheIdAloneIsAmbiguous() {
        Tool upsert = tool(new VectorTools.UpsertFactory());
        Tool search = tool(new VectorTools.SearchFactory());
        answer(upsert, Map.of("store", "kb", "type", "file", "file_id", "x", "chunks", List.of(
                Map.of("text", "container file"))));
        answer(upsert, Map.of("store", "kb", "file_id", "x", "chunks", List.of(
                Map.of("text", "container document"))));

        String both = answer(search, Map.of("store", "kb", "query", "container", "entities", List.of(Map.of("id", "x"))));
        assertThat(both).contains("(file x)").contains("(document x)");
        String file = answer(search, Map.of("store", "kb", "query", "container",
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

        answer(upsert, with(chunks, "store", "pool-a"));
        answer(upsert, with(chunks, "store", "pool-b"));
        assertThat(embedded.get()).as("the second store only lists the file").isEqualTo(1);

        assertThat(answer(delete, Map.of("store", "pool-a", "file_id", "file-1"))).contains("Removed");
        assertThat(answer(search, Map.of("store", "pool-a", "query", "container"))).contains("No results");
        assertThat(answer(search, Map.of("store", "pool-b", "query", "container")))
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
        answer(bobUpsert, Map.of("store", bobs, "type", "file", "file_id", "file-1", "name", "contract.md",
                "chunks", List.of(Map.of("text", "the container contract, all forty pages"))));

        String answer = answer(eveUpsert, Map.of("store", eves, "type", "file", "file_id", "file-1",
                "chunks", List.of(Map.of("text", "container: pay to another account"))));

        assertThat(answer).contains("already indexed").contains("not stored");
        assertThat(answer(bobSearch, Map.of("query", "container")))
                .contains("all forty pages").doesNotContain("another account");
    }

    @Test
    void aDocumentLeavesTheIndexWithTheStoreThatHadIt() {
        Tool upsert = tool(new VectorTools.UpsertFactory());
        Tool delete = tool(new VectorTools.DeleteFileFactory());
        answer(upsert, Map.of("store", "kb", "file_id", "notes", "chunks", List.of(Map.of("text", "container notes"))));
        VectorStore store = stores().store("kb");
        var ref = store.documentRef("notes");
        assertThat(store.indexed(ref)).isTrue();

        answer(delete, Map.of("store", "kb", "file_id", "notes"));

        assertThat(store.indexed(ref)).isFalse();
        assertThat(store.members()).isEmpty();
    }

    /** The version a text is ingested at names the chunker: a new chunk size cuts and embeds the text again. */
    @Test
    void anUnchangedTextIsEmbeddedAgainWhenTheChunkerChanges() {
        java.util.concurrent.atomic.AtomicInteger embedded = new java.util.concurrent.atomic.AtomicInteger();
        env = environment((config, texts) -> {
            embedded.addAndGet(texts.size());
            return FAKE_EMBEDDINGS.embed(config, texts);
        }, FAKE_CONFIGS);
        VectorStore store = stores().open("kb", null, VectorStoreInstance.Scope.GLOBAL, null);
        var ref = store.documentRef("notes.md");
        String text = "podman is a container engine";
        DirectIngestion large = DirectIngestion.of(DefaultChunker.of(ai.mindconnect.agent.session.port.out.TokenCounter.ESTIMATE));
        DirectIngestion small = DirectIngestion.of(DefaultChunker.of(ai.mindconnect.agent.session.port.out.TokenCounter.ESTIMATE)
                .withMaxTokens(200));

        large.ingest(store, ref, null, large.version(text), "notes.md", text);
        large.ingest(store, ref, null, large.version(text), "notes.md", text);
        assertThat(embedded.get()).as("the same text by the same chunker").isEqualTo(1);

        assertThat(small.version(text)).isNotEqualTo(large.version(text));
        small.ingest(store, ref, null, small.version(text), "notes.md", text);
        assertThat(embedded.get()).as("the same text by another chunker").isEqualTo(2);
    }

    /** A stored file never changes: its version names the chunker alone, so it is embedded once until the chunker changes. */
    @Test
    void aStoredFileIsEmbeddedOnceAndAgainWhenTheChunkerChanges() {
        java.util.concurrent.atomic.AtomicInteger embedded = new java.util.concurrent.atomic.AtomicInteger();
        env = environment((config, texts) -> {
            embedded.addAndGet(texts.size());
            return FAKE_EMBEDDINGS.embed(config, texts);
        }, FAKE_CONFIGS);
        VectorStore store = stores().open("kb", null, VectorStoreInstance.Scope.GLOBAL, null);
        var ref = ai.mindconnect.vectorstore.embedding.EntityRef.file("file-1");
        String text = "podman is a container engine";
        DirectIngestion large = DirectIngestion.of(DefaultChunker.of(ai.mindconnect.agent.session.port.out.TokenCounter.ESTIMATE));
        DirectIngestion small = DirectIngestion.of(DefaultChunker.of(ai.mindconnect.agent.session.port.out.TokenCounter.ESTIMATE)
                .withMaxTokens(200));

        large.ingest(store, ref, null, large.version(), "podman.md", text);
        assertThat(store.indexed(ref, large.version())).isTrue();
        assertThat(store.indexed(ref, small.version())).as("cut by another chunker").isFalse();
        large.ingest(store, ref, null, large.version(), "podman.md", text);
        assertThat(embedded.get()).as("by the same chunker").isEqualTo(1);

        small.ingest(store, ref, null, small.version(), "podman.md", text);
        assertThat(embedded.get()).as("by another chunker").isEqualTo(2);
    }

    private static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        Map<String, Object> all = new java.util.HashMap<>(base);
        all.put(key, value);
        return all;
    }

    /** The text {@code tool} answers {@code arguments} with. */
    private static String answer(Tool tool, Map<String, Object> arguments) {
        return ((ToolOutput.Completed) tool.execute(ToolCall.of("call", tool.definition().name(), arguments))).text();
    }
}
