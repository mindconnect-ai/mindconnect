package ai.mindconnect.vectorstore.service;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreCaller;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/** The one rule for a chat's upload store, in the cases where the tools and REST once disagreed. */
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
    void the_owner_reaches_a_store_whose_chat_is_gone_and_nobody_else_does() {
        Optional<VectorStoreDefinition> store = store("session-gone", StoreScope.session(SessionId.of("gone")), ALICE);

        assertThat(ChatStorePolicy.isReachable("session-gone", store, caller(ALICE))).isTrue();
        assertThat(ChatStorePolicy.isReachable("session-gone", store, caller(BOB, "gone"))).isFalse();
        assertThat(ChatStorePolicy.isReachable("session-gone", store, caller(null, "gone"))).isFalse();
    }

    @Test
    void a_store_without_owner_answers_to_its_chat_only() {
        Optional<VectorStoreDefinition> store = store("session-old", StoreScope.session(SessionId.of("old")), null);

        assertThat(ChatStorePolicy.isReachable("session-old", store, caller(ALICE, "old"))).isTrue();
        assertThat(ChatStorePolicy.isReachable("session-old", store, caller(ALICE, "other"))).isFalse();
    }

    @Test
    void a_session_scoped_store_of_any_name_answers_to_its_owner_or_its_chat() {
        Optional<VectorStoreDefinition> owned = store("notes", StoreScope.session(SessionId.of("s1")), ALICE);
        Optional<VectorStoreDefinition> unowned = store("notes", StoreScope.session(SessionId.of("s1")), null);

        assertThat(ChatStorePolicy.isReachable("notes", owned, caller(ALICE))).isTrue();
        assertThat(ChatStorePolicy.isReachable("notes", owned, caller(BOB, "s1"))).isFalse();
        assertThat(ChatStorePolicy.isReachable("notes", unowned, caller(BOB, "s1"))).isTrue();
        assertThat(ChatStorePolicy.isReachable("notes", unowned, caller(ALICE, "s2"))).isFalse();
    }

    @Test
    void a_name_with_leading_blanks_or_capitals_is_the_chats_store() {
        for (String name : new String[] {" session-abc", "SESSION-abc", "\tSession-abc"}) {
            assertThat(ChatStorePolicy.isChatStoreName(name)).as(name).isTrue();
            assertThat(ChatStorePolicy.chatSessionOf(name, Optional.empty())).as(name).contains("abc");
            assertThat(ChatStorePolicy.isReachable(name, Optional.empty(), caller(BOB, "other"))).as(name).isFalse();
            assertThat(ChatStorePolicy.isReachable(name, Optional.empty(), caller(ALICE, "abc"))).as(name).isTrue();
        }
    }

    @Test
    void a_knowledge_base_is_open() {
        Optional<VectorStoreDefinition> kb = store("handbook", StoreScope.GLOBAL, null);

        assertThat(ChatStorePolicy.isReachable("handbook", kb, VectorStoreCaller.none())).isTrue();
        assertThat(ChatStorePolicy.isReachable("handbook", Optional.empty(), VectorStoreCaller.none())).isTrue();
        assertThat(ChatStorePolicy.isChatStoreName("session-")).isTrue();
        assertThat(ChatStorePolicy.isReachable("session-", Optional.empty(), caller(ALICE, "x"))).isFalse();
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
