package ai.mindconnect.vectorstore.service;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreCaller;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/** The one rule for a chat's upload store: what is one, as what the access policy knows it, and how it is claimed. */
class ChatStorePolicyTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final VectorStoreTemplate TEMPLATE = VectorStoreTemplate.of("default", "embeddings");

    private static Optional<VectorStoreDefinition> store(String name, StoreScope scope, UserId owner) {
        return Optional.of(VectorStoreDefinition.fromTemplate(name, TEMPLATE, scope, Optional.ofNullable(owner)));
    }

    private static VectorStoreCaller caller(UserId user, String... chats) {
        return VectorStoreCaller.of(Optional.ofNullable(user), List.of(chats).stream().map(SessionId::of).toList());
    }

    @Test
    void a_chats_store_is_its_owners_as_the_access_policy_knows_it() {
        Optional<VectorStoreDefinition> store = store("session-gone", StoreScope.session(SessionId.of("gone")), ALICE);

        assertThat(ChatStorePolicy.resource("session-gone", store)).isEqualTo(AccessResource.VectorStore
                .of("session-gone").withScope(AccessResource.VectorStore.Scope.SESSION).withOwner(ALICE));
    }

    @Test
    void a_session_scoped_store_of_any_name_is_a_chats_store_of_its_session() {
        Optional<VectorStoreDefinition> unowned = store("notes", StoreScope.session(SessionId.of("s1")), null);

        assertThat(ChatStorePolicy.isChatStore("notes", unowned)).isTrue();
        assertThat(ChatStorePolicy.chatOf("notes", unowned)).contains(SessionId.of("s1"));
        assertThat(ChatStorePolicy.resource("notes", unowned).scope()).isEqualTo(AccessResource.VectorStore.Scope.SESSION);
    }

    @Test
    void a_name_with_leading_blanks_or_capitals_is_the_chats_store() {
        for (String name : new String[] {" session-abc", "SESSION-abc", "\tSession-abc"}) {
            assertThat(ChatStorePolicy.isChatStoreName(name)).as(name).isTrue();
            assertThat(ChatStorePolicy.chatSessionOf(name, Optional.empty())).as(name).contains("abc");
            assertThat(ChatStorePolicy.resource(name, Optional.empty()).scope()).as(name)
                    .isEqualTo(AccessResource.VectorStore.Scope.SESSION);
        }
    }

    @Test
    void a_knowledge_base_is_the_namespaces() {
        Optional<VectorStoreDefinition> kb = store("handbook", StoreScope.GLOBAL, null);

        assertThat(ChatStorePolicy.resource("handbook", kb)).isEqualTo(AccessResource.VectorStore.of("handbook"));
        assertThat(ChatStorePolicy.resource("handbook", Optional.empty())).isEqualTo(AccessResource.VectorStore.of("handbook"));
        assertThat(ChatStorePolicy.isChatStoreName("session-")).isTrue();
    }

    @Test
    void a_chats_own_store_is_registered_as_the_chats_whatever_scope_was_asked_owned_by_its_user() {
        VectorStoreSpec global = VectorStoreSpec.of().withCaller(caller(ALICE, "s1"));

        StoreScope scope = ChatStorePolicy.scopeFor("session-s1", global);

        assertThat(scope).isEqualTo(StoreScope.session(SessionId.of("s1")));
        assertThat(ChatStorePolicy.ownerFor(scope, global.caller())).contains(ALICE);
        assertThat(ChatStorePolicy.scopeFor("session-s2", global)).as("another chat's name").isEqualTo(StoreScope.GLOBAL);
        assertThat(ChatStorePolicy.ownerFor(StoreScope.GLOBAL, global.caller())).isEmpty();
    }

    @Test
    void an_unowned_store_is_claimed_by_its_chat_and_an_owned_one_is_left_alone() {
        StoreScope chat = StoreScope.session(SessionId.of("s1"));
        VectorStoreDefinition writtenByATool = store("session-s1", StoreScope.GLOBAL, null).orElseThrow();
        VectorStoreDefinition owned = store("session-s1", chat, BOB).orElseThrow();
        VectorStoreDefinition otherChat = store("session-s2", StoreScope.session(SessionId.of("s2")), null).orElseThrow();

        assertThat(ChatStorePolicy.claim(writtenByATool, chat, Optional.of(ALICE)))
                .hasValueSatisfying(claimed -> {
                    assertThat(claimed.scope()).isEqualTo(chat);
                    assertThat(claimed.owner()).contains(ALICE);
                });
        assertThat(ChatStorePolicy.claim(owned, chat, Optional.of(ALICE))).isEmpty();
        assertThat(ChatStorePolicy.claim(otherChat, chat, Optional.of(ALICE))).isEmpty();
        assertThat(ChatStorePolicy.claim(writtenByATool, chat, Optional.empty())).isEmpty();
    }
}
