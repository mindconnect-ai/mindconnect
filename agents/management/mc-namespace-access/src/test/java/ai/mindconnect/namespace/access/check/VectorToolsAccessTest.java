package ai.mindconnect.namespace.access.check;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolRequest;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.tools.vector.VectorIngestFileTool;
import ai.mindconnect.agent.tools.vector.VectorTools;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ServiceToolProvider;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.vectorstore.adapter.file.FileVectorStorePlugin;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreCaller;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The knowledge tools against the vector stores on files with a deterministic
 * fake embedder: upsert replaces per file, search ranks semantically-near texts
 * (here: identical fake vectors) first, delete empties, and the factories
 * report unavailable without the vector stores or an embedding model. A tool call
 * runs in the scope of the user its turn runs for, as the runtime runs it, and the
 * vector stores, checked by the access plugin, ask the guard for that user.
 */
class VectorToolsAccessTest {

    private static final Namespace NS = new Namespace("test");

    @TempDir
    Path dir;

    /** Maps known texts to fixed vectors so ranking is predictable. */
    private static final LlmEmbeddingGateway FAKE_EMBEDDINGS = request -> request.texts().stream()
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
    private VectorStoreService stores;
    private final ScopeSupplier scope = ScopeSupplier.withHome(NS);
    /** The user each chat belongs to: the first one a test names with it. */
    private final Map<SessionId, UserId> chats = new ConcurrentHashMap<>();
    /** Who may read and search the knowledge base {@code kb} but not change it; nobody where null. */
    private UserId readsKbOnly;

    /**
     * The default rules for stores, in short, in an open namespace: the system may do anything, a store with
     * an owner is that user's, a chat's store without one nobody else's; every user does the rest.
     */
    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return allows(scope.get().user(), action, what);
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            AccessResource.VectorStore store = (AccessResource.VectorStore) what;
            if (user == null) return true;
            if (store.owner() != null) return store.owner().equals(user);
            if (store.scope() == AccessResource.VectorStore.Scope.SESSION) return false;
            return !(user.equals(readsKbOnly) && store.name().equals("kb") && action == AccessAction.WRITE);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(scope.get()), action, what);
            }
        }
    };

    /** The sessions as far as the vector stores ask: whose a chat is. */
    private final SessionRepository sessions = new SessionRepository() {
        @Override public Session insert(Session session) { throw new UnsupportedOperationException(); }
        @Override public Optional<Session> findById(SessionId id) {
            return Optional.ofNullable(chats.get(id))
                    .map(user -> new Session(id, user, Optional.empty(), null, Map.of(), Instant.EPOCH));
        }
        @Override public Optional<Session> update(SessionId id, UnaryOperator<Session> change) {
            throw new UnsupportedOperationException();
        }
        @Override public List<Session> findAll() { throw new UnsupportedOperationException(); }
        @Override public boolean deleteById(SessionId id) { throw new UnsupportedOperationException(); }
        @Override public SessionSteering getSteering(SessionId id) { throw new UnsupportedOperationException(); }
        @Override public SessionSteering updateSteering(SessionId id, UnaryOperator<SessionSteering> change) {
            throw new UnsupportedOperationException();
        }
    };

    @BeforeEach
    void setUp() {
        env = environment(FAKE_EMBEDDINGS, FAKE_CONFIGS);
    }

    /** An environment with the vector stores on files in {@link #dir}, as the plugins install them. */
    private ToolEnvironment environment(LlmEmbeddingGateway embeddings, LlmConfigRepository configs) {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.set(SharedSetting.DATA_DIRECTORY, dir);
        registry.get(SettingService.class).set(VectorStorePlugin.STORE, PersistenceSetting.of(Persistence.FILE));
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(AccessGuard.class, () -> guard);
        registry.provide(SessionRepository.class, () -> sessions);
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of(new IdJsonModule())));
        registry.provide(LlmEmbeddingGateway.class, () -> embeddings);
        registry.provide(LlmConfigRepository.class, () -> configs);
        registry.add(new VectorStorePlugin());
        registry.add(new FileVectorStorePlugin());
        // The access plugin's checks on the vector stores.
        AccessCheck.install(registry);
        stores = registry.get(VectorStoreService.class);
        VectorStoreService service = stores;
        return new ToolEnvironment() {
            @Override @SuppressWarnings("unchecked")
            public <T> Optional<T> find(Class<T> type) {
                if (type == VectorStoreService.class) return Optional.of((T) service);
                return type == LlmEmbeddingGateway.class ? Optional.of((T) embeddings) : Optional.empty();
            }
            @Override public Optional<String> findString(String key) {
                return ToolEnvironment.DEFAULT_BASE_DIR.equals(key) ? Optional.of(dir.toString()) : Optional.empty();
            }
        };
    }

    private Tool tool(ServiceToolProvider<VectorStoreService> factory) {
        return tool(factory, null);
    }

    /** The tool of {@code factory} for a call in {@code callScope}, run as the user it names; none is the system. */
    private Tool tool(ServiceToolProvider<VectorStoreService> factory, ToolCallScope callScope) {
        factory.bind(env);
        assertThat(factory.isAvailable()).isTrue();
        Tool tool = factory.create(new ToolRequest(ToolBinding.of(factory.toolNames().iterator().next()), Optional.ofNullable(callScope))).orElseThrow();
        Scope turn = Scope.of(NS, callScope == null ? null : callScope.userId().orElse(null));
        return new Tool() {
            @Override public ai.mindconnect.agent.loop.domain.ToolDefinition definition() { return tool.definition(); }
            @Override public ToolOutput execute(ToolCall call) {
                try {
                    return scope.callIn(turn, () -> tool.execute(call));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        };
    }

    /** A call in {@code sessionId}, which is {@code user}'s unless a test named another user with it first. */
    private ToolCallScope chat(String user, SessionId sessionId) {
        chats.putIfAbsent(sessionId, UserId.of(user));
        return ToolCallScope.ofSession(UserId.of(user), sessionId);
    }

    /** A chat's upload store as the upload pipeline registers it: session-scoped, owned by the chat's user. */
    private String uploadStore(String owner, SessionId chat) {
        chats.putIfAbsent(chat, UserId.of(owner));
        return stores.getOrCreateChatStore(chat, Optional.of(UserId.of(owner))).name();
    }

    /** {@code name} registered as it was before chat stores' names were reserved: GLOBAL, with no owner. */
    private void registerLegacy(String name) {
        stores.saveDefinition(VectorStoreDefinition.fromTemplate(name, stores.findTemplate("default").orElseThrow(),
                StoreScope.GLOBAL, Optional.empty()));
    }

    /** Registers {@code name} with {@code scope}, for {@code owner}, as an admin or a program would. */
    private void register(String name, StoreScope scope, Optional<String> owner) {
        stores.getOrCreate(name, VectorStoreSpec.of().withScope(scope)
                .withCaller(VectorStoreCaller.of(owner.map(UserId::of), List.of())));
    }

    private VectorStoreDefinition definition(String name) {
        return stores.findDefinition(name).orElseThrow();
    }

    private static Map<String, Object> chunk(String store, String fileId, String text) {
        return Map.of("store", store, "file_id", fileId, "chunks", List.of(Map.of("text", text)));
    }

    /**
     * A chat's upload store belongs to the chat's user. Calls made for that
     * user reach it — the ingestion workflow run on their behalf, another chat
     * of theirs, a sub-agent their chat started. Calls for anyone else are
     * refused, as for a store that does not exist.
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

        // A workflow run for somebody else, outside any chat, reaches it no more than their chats do.
        assertThat(answer(tool(new VectorTools.SearchFactory(), ToolCallScope.detached(UserId.of("alice"))), Map.of("store", bobsStore, "query", "finance")))
                .startsWith("Error:").contains("no store");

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
                Optional.of(bobsChat), SessionDirectories.NONE);
        assertThat(answer(tool(new VectorTools.SearchFactory(), subAgent), Map.of("query", "finance")))
                .contains("the finance report");

        // Knowledge bases are not chat stores and stay open to everyone.
        assertThat(answer(tool(new VectorTools.UpsertFactory(), alice), chunk("kb", "d", "shared knowledge")))
                .contains("Stored 1 chunk(s)");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("bob", bobsChat)), Map.of("store", "kb", "query", "knowledge")))
                .contains("shared");
    }

    @Test
    void aKnowledgeBaseIsTheAccessPolicysToAnswer() {
        readsKbOnly = UserId.of("bob");

        assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("alice", SessionId.random())),
                chunk("kb", "d", "shared knowledge"))).contains("Stored 1 chunk(s)");
        assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("bob", SessionId.random())),
                chunk("kb", "x", "planted"))).isEqualTo("Error: you may not write store 'kb'.");
        assertThat(answer(tool(new VectorTools.DeleteFileFactory(), chat("bob", SessionId.random())),
                Map.of("store", "kb", "file_id", "d"))).isEqualTo("Error: you may not write store 'kb'.");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("bob", SessionId.random())),
                Map.of("store", "kb", "query", "knowledge"))).contains("shared knowledge");
    }

    /**
     * An upload store registered before owners were recorded belongs to the
     * user of its chat — until its chat writes to it again, through the upload
     * pipeline or a tool, and that user is recorded as its owner.
     */
    @Test
    void anUploadStoreWithoutOwnerIsItsChatsUsersUntilItGetsOne() {
        SessionId oldChat = SessionId.random();
        String oldStore = "session-" + oldChat.value();
        register(oldStore, StoreScope.session(oldChat), Optional.empty());

        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("carol", oldChat)), Map.of("query", "container")))
                .contains("No results");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("hank", SessionId.random())), Map.of("store", oldStore, "query", "container")))
                .startsWith("Error:");

        // Its own chat writes to it: the store is claimed for the chat's user.
        assertThat(answer(tool(new VectorTools.UpsertFactory(), chat("carol", oldChat)), chunk(oldStore, "notes", "container notes")))
                .contains("Stored 1 chunk(s)");
        assertThat(definition(oldStore).owner()).contains(UserId.of("carol"));

        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("carol", SessionId.random())), Map.of("store", oldStore, "query", "container")))
                .contains("container notes");
    }

    /** The cases where the tools once decided otherwise than REST: see {@code ChatStorePolicy} of mc-vector-store. */
    @Test
    void theToolsFollowTheSharedRuleWhereTheyOnceDiffered() {
        // An owner's store whose chat is gone: the owner, from any chat of theirs.
        SessionId goneChat = SessionId.random();
        String goneStore = uploadStore("gina", goneChat);
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("gina", SessionId.random())), Map.of("store", goneStore, "query", "x")))
                .doesNotStartWith("Error:");
        assertThat(answer(tool(new VectorTools.SearchFactory(), chat("hank", goneChat)), Map.of("store", goneStore, "query", "x")))
                .startsWith("Error:");

        // A session-scoped store under a free name, of a chat the caller is not in: its owner only.
        register("ivys-notes", StoreScope.session(SessionId.random()), Optional.of("ivy"));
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

    @Test
    void ingestFileFollowsTheSameRule() throws Exception {
        Files.writeString(dir.resolve("doc.txt"), "finance numbers");
        String bobsStore = uploadStore("bob", SessionId.random());
        Tool ingest = tool(new VectorIngestFileTool.Factory(), chat("alice", SessionId.random()));

        assertThat(answer(ingest, Map.of("path", "doc.txt", "store", bobsStore)))
                .startsWith("Error:").contains("no store");
        assertThat(answer(ingest, Map.of("path", "doc.txt", "store", "kb")))
                .contains("Stored");

        // Its own chat's store, written before any upload, is registered as that chat's.
        SessionId alicesChat = SessionId.random();
        String alicesStore = "session-" + alicesChat.value();
        assertThat(answer(tool(new VectorIngestFileTool.Factory(), chat("alice", alicesChat)), Map.of("path", "doc.txt", "store", alicesStore)))
                .contains("Stored");
        assertThat(definition(alicesStore).owner()).contains(UserId.of("alice"));
    }

    private static String answer(Tool tool, Map<String, Object> arguments) {
        return ((ToolOutput.Completed) tool.execute(ToolCall.of("call", tool.definition().name(), arguments))).text();
    }
}
