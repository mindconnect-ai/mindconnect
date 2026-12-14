package ai.mindconnect.namespace.access.check;

import ai.mindconnect.vectorstore.service.ChatStorePolicy;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreCaller;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The vector store service the registry hands out asks the guard store by store, for whoever the scope runs
 * for: a store one may not read is missing, searching needs USE, the entries WRITE, the store itself MANAGE;
 * the system reaches everything.
 */
class AccessCheckedVectorStoreServiceTest {

    private static final Namespace TEST = new Namespace("test");
    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final UserId MANAGER = UserId.of("manager");
    private static final VectorStoreTemplate TEMPLATE = VectorStoreTemplate.of("default", "embeddings");
    private static final SessionId ALICES_CHAT = SessionId.of("alices-chat");

    private final ScopeSupplier scope = ScopeSupplier.withHome(TEST);
    private VectorStoreService stores;

    /**
     * The default rules for stores, in short: a store with an owner is that user's; "secret" is granted to
     * Alice alone; the manager registers and deletes; every user reads, uses and writes the rest. The manager
     * alone manages the namespace.
     */
    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return allows(scope.get().user(), action, what);
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            if (user == null) return true;
            if (what instanceof AccessResource.Namespace namespace) {
                return namespace.id().equals(TEST.value()) && (action != AccessAction.MANAGE || user.equals(MANAGER));
            }
            AccessResource.VectorStore store = (AccessResource.VectorStore) what;
            if (store.owner() != null) return store.owner().equals(user);
            if (store.scope() == AccessResource.VectorStore.Scope.SESSION) return false;
            if (store.name().equals("secret") && !user.equals(ALICE)) return false;
            return action != AccessAction.MANAGE || user.equals(MANAGER);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(scope.get()), action, what);
            }
        }
    };

    /** The stores as the plugin installs them, with {@code guard} where it is given. */
    private DefaultPluginRegistry registry(AccessGuard guard) {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(LlmEmbeddingGateway.class, FakeEmbeddings::gateway);
        registry.provide(LlmConfigRepository.class, () -> FakeEmbeddings.configs(() -> { }));
        registry.install(new VectorStorePlugin());
        if (guard != null) {
            registry.provide(AccessGuard.class, () -> guard);
            AccessCheck.install(registry);
        }
        return registry;
    }

    @BeforeEach
    void setUp() {
        // Without a guard the plugin's service checks nothing: this one checks, and knows Alice's chat.
        stores = new AccessCheckedVectorStoreService(registry(null).get(VectorStoreService.class),
                guard, new RecordingAccessGuard(), chat -> Optional.ofNullable(Map.of(ALICES_CHAT, ALICE,
                        SessionId.of("bobs-chat"), BOB, SessionId.of("managers-chat"), MANAGER).get(chat)),
                scope::namespace);
        stores.saveDefinition(definition("handbook", StoreScope.GLOBAL, null));
        stores.saveDefinition(definition("secret", StoreScope.GLOBAL, null));
        stores.saveDefinition(definition("session-alices-chat", StoreScope.session(ALICES_CHAT), null));
    }

    private static VectorStoreDefinition definition(String name, StoreScope scope, UserId owner) {
        return VectorStoreDefinition.fromTemplate(name, TEMPLATE, scope, Optional.ofNullable(owner));
    }

    private <T> T as(UserId user, Supplier<T> body) {
        try {
            return scope.callIn(Scope.of(TEST, user), body::get);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void as(UserId user, Runnable body) {
        scope.runIn(Scope.of(TEST, user), body);
    }

    @Test
    void the_registry_hands_out_only_the_checked_service() {
        DefaultPluginRegistry registry = registry(guard);

        assertThat(registry.get(VectorStoreService.class)).isInstanceOf(AccessCheckedVectorStoreService.class);
        assertThat(as(BOB, () -> registry.get(VectorStoreService.class).findDefinition("secret"))).isEmpty();
    }

    @Test
    void a_store_one_may_not_read_is_missing_from_the_list_and_not_found_by_name() {
        assertThat(as(BOB, () -> stores.findDefinitions()).stream().map(VectorStoreDefinition::name))
                .containsExactly("handbook");
        assertThat(as(BOB, () -> stores.findDefinition("secret"))).isEmpty();
        as(BOB, () -> assertThatThrownBy(() -> stores.get("secret")).isInstanceOf(NoSuchElementException.class));
        as(BOB, () -> assertThatThrownBy(() -> stores.deleteDefinition("secret"))
                .isInstanceOf(NoSuchElementException.class));

        assertThat(as(ALICE, () -> stores.findDefinitions())).hasSize(3);
    }

    @Test
    void a_chats_store_without_an_owner_is_its_chats_users() {
        assertThat(as(ALICE, () -> stores.findDefinition("session-alices-chat"))).isPresent();
        as(BOB, () -> assertThatThrownBy(() -> stores.get("session-alices-chat"))
                .isInstanceOf(NoSuchElementException.class));
        as(BOB, () -> assertThatThrownBy(() -> stores.get("session-no-such-chat"))
                .isInstanceOf(NoSuchElementException.class));
    }

    @Test
    void every_user_writes_into_and_searches_a_knowledge_base() {
        VectorStore handbook = as(BOB, () -> stores.get("handbook"));
        as(BOB, () -> {
            handbook.index(handbook.documentRef("notes"), "1", List.of(TextChunk.of("podman runs containers")));
            assertThat(handbook.search("podman", 3)).isNotEmpty();
        });
    }

    @Test
    void registering_and_deleting_a_store_is_the_managers() {
        as(BOB, () -> assertThatThrownBy(() -> stores.getOrCreate("new-kb", VectorStoreSpec.of()))
                .isInstanceOf(AccessDeniedException.class));
        as(BOB, () -> assertThatThrownBy(() -> stores.deleteDefinition("handbook"))
                .isInstanceOf(AccessDeniedException.class));
        as(BOB, () -> assertThatThrownBy(() -> stores.saveDefinition(definition("handbook", StoreScope.GLOBAL, null)))
                .isInstanceOf(AccessDeniedException.class));

        as(MANAGER, () -> stores.getOrCreate("new-kb", VectorStoreSpec.of()));
        as(MANAGER, () -> stores.deleteDefinition("handbook"));
        assertThat(as(MANAGER, () -> stores.findDefinitions()).stream().map(VectorStoreDefinition::name))
                .containsExactly("new-kb");
    }

    @Test
    void an_owner_deleting_their_own_chat_store_tells_the_follower_the_store_the_guard_allowed() {
        List<String> told = new ArrayList<>();
        AccessGrantFollower follower = new AccessGrantFollower() {
            @Override
            public void renamed(AccessResource from, AccessResource to) {
            }

            @Override
            public void deleted(AccessResource what) {
                // The store it is told is the one the guard was asked about, with its owner.
                told.add(what + " " + guard.allows(AccessAction.MANAGE, what));
            }
        };
        VectorStoreService following = new AccessCheckedVectorStoreService(registry(null).get(VectorStoreService.class),
                guard, follower, chat -> Optional.of(ALICE).filter(
                        user -> chat.equals(ALICES_CHAT)), scope::namespace);
        following.saveDefinition(definition("session-alices-chat", StoreScope.session(ALICES_CHAT), null));

        as(ALICE, () -> following.deleteDefinition("session-alices-chat"));

        assertThat(following.findDefinition("session-alices-chat")).isEmpty();
        assertThat(told).containsExactly(new AccessResource.VectorStore("session-alices-chat",
                AccessResource.VectorStore.Scope.SESSION, ALICE) + " true");
    }

    @Test
    void writing_into_a_store_one_may_read_but_not_write_is_refused() {
        stores.saveDefinition(definition("bobs-notes", StoreScope.GLOBAL, BOB));
        stores.saveDefinition(definition("alices-notes", StoreScope.GLOBAL, ALICE));

        VectorStore bobs = as(BOB, () -> stores.get("bobs-notes"));
        as(ALICE, () -> assertThatThrownBy(() -> bobs.removeMember(bobs.documentRef("x")))
                .as("the handle asks for whoever works now").isInstanceOf(AccessDeniedException.class));
        as(ALICE, () -> assertThatThrownBy(() -> bobs.search("x", 1)).isInstanceOf(AccessDeniedException.class));
    }

    @Test
    void a_users_chat_store_is_registered_for_them_and_nobody_registers_one_for_another_chat() {
        VectorStoreSpec inBobsChat = VectorStoreSpec.of()
                .withCaller(VectorStoreCaller.of(Optional.of(BOB), List.of(SessionId.of("bobs-chat"))));

        VectorStore own = as(BOB, () -> stores.getOrCreate("session-bobs-chat", inBobsChat));
        assertThat(own.definition().owner()).contains(BOB);

        as(MANAGER, () -> assertThatThrownBy(() -> stores.getOrCreate("session-managers-chat", VectorStoreSpec.of()))
                .as("not for the chat itself").isInstanceOf(IllegalArgumentException.class)
                .hasMessage(ChatStorePolicy.RESERVED_NAME));
        as(MANAGER, () -> assertThatThrownBy(() -> stores.getOrCreate("session-bobs-chat-2", VectorStoreSpec.of()))
                .as("another chat's name, as one that does not exist").isInstanceOf(NoSuchElementException.class));
    }

    @Test
    void templates_and_indexes_are_read_by_every_user_and_changed_by_the_namespaces_managers() {
        VectorStoreTemplate template = VectorStoreTemplate.of("bobs-template", "embeddings");

        as(BOB, () -> assertThatThrownBy(() -> stores.saveTemplate(template)).isInstanceOf(AccessDeniedException.class));
        as(MANAGER, () -> stores.saveTemplate(template));
        assertThat(as(BOB, () -> stores.findTemplate("bobs-template"))).isPresent();
        assertThat(as(BOB, () -> stores.findTemplates())).isNotEmpty();
        as(BOB, () -> assertThatThrownBy(() -> stores.deleteTemplate("bobs-template"))
                .isInstanceOf(AccessDeniedException.class));
        as(MANAGER, () -> stores.deleteTemplate("bobs-template"));
        assertThat(as(BOB, () -> stores.findTemplate("bobs-template"))).isEmpty();

        assertThat(as(BOB, () -> stores.findIndexes())).isNotNull();
        as(BOB, () -> assertThatThrownBy(() -> stores.saveIndex(null)).isInstanceOf(AccessDeniedException.class));
        as(BOB, () -> assertThatThrownBy(() -> stores.deleteIndex("any")).isInstanceOf(AccessDeniedException.class));
        assertThat(as(MANAGER, () -> stores.deleteIndex("no-such-index"))).isFalse();
    }

    @Test
    void purging_a_namespace_needs_to_manage_the_purged_one() {
        List<Namespace> purged = new ArrayList<>();
        VectorStoreService recording = (VectorStoreService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {VectorStoreService.class}, (proxy, method, arguments) -> {
                    assertThat(method.getName()).isEqualTo("purge");
                    purged.add((Namespace) arguments[0]);
                    return null;
                });
        VectorStoreService checked = new AccessCheckedVectorStoreService(recording, guard,
                new RecordingAccessGuard(), chat -> Optional.empty(), scope::namespace);
        Namespace other = new Namespace("other");

        as(BOB, () -> assertThatThrownBy(() -> checked.purge(TEST)).isInstanceOf(AccessDeniedException.class));
        as(MANAGER, () -> assertThatThrownBy(() -> checked.purge(other)).as("manages the current one only")
                .isInstanceOf(AccessDeniedException.class));
        assertThat(purged).isEmpty();

        as(MANAGER, () -> checked.purge(TEST));
        scope.runIn(Scope.of(other), () -> checked.purge(other));
        assertThat(purged).containsExactly(TEST, other);
    }

    @Test
    void the_system_reaches_every_store() {
        stores.saveDefinition(definition("bobs-notes", StoreScope.GLOBAL, BOB));

        assertThat(scope.callAsSystem(() -> stores.findDefinitions())).hasSize(4);
        scope.runAsSystem(() -> stores.deleteDefinition("bobs-notes"));
        assertThat(stores.findDefinitions().stream().map(VectorStoreDefinition::name))
                .doesNotContain("bobs-notes").contains("secret");
        assertThat(stores.get("session-alices-chat").name()).isEqualTo("session-alices-chat");
    }
}
