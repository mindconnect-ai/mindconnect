package ai.mindconnect.vectorstore.tools;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.UserId;

import java.time.Instant;
import java.util.Map;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

/** The one rule for a chat's upload store, in the cases where the tools and REST once disagreed. */
class ChatStorePolicyTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final Predicate<String> NOWHERE = session -> false;

    private static VectorStoreInstance store(String name, VectorStoreInstance.Scope scope, String scopeRef, String owner) {
        return new VectorStoreInstance(name, "default", "embeddings", null, Map.of(), scope, scopeRef, owner,
                Instant.now());
    }

    private static Predicate<String> in(String session) {
        return session::equals;
    }

    @Test
    void the_owner_reaches_a_store_whose_chat_is_gone_and_nobody_else_does() {
        VectorStoreInstance store = store("session-gone", VectorStoreInstance.Scope.SESSION, "gone", "alice");

        assertThat(ChatStorePolicy.reachable(store.name(), store, ALICE, NOWHERE)).isTrue();
        assertThat(ChatStorePolicy.reachable(store.name(), store, BOB, in("gone"))).isFalse();
        assertThat(ChatStorePolicy.reachable(store.name(), store, null, in("gone"))).isFalse();
    }

    @Test
    void a_store_without_owner_answers_to_its_chat_only() {
        VectorStoreInstance store = store("session-old", VectorStoreInstance.Scope.SESSION, "old", null);

        assertThat(ChatStorePolicy.reachable(store.name(), store, ALICE, in("old"))).isTrue();
        assertThat(ChatStorePolicy.reachable(store.name(), store, ALICE, in("other"))).isFalse();
    }

    @Test
    void a_session_store_without_scope_ref_answers_to_its_owner_only() {
        VectorStoreInstance owned = store("notes", VectorStoreInstance.Scope.SESSION, "", "alice");
        VectorStoreInstance unowned = store("notes", VectorStoreInstance.Scope.SESSION, null, null);

        assertThat(ChatStorePolicy.reachable("notes", owned, ALICE, NOWHERE)).isTrue();
        assertThat(ChatStorePolicy.reachable("notes", owned, BOB, session -> true)).isFalse();
        assertThat(ChatStorePolicy.reachable("notes", unowned, ALICE, session -> true)).isFalse();
    }

    @Test
    void a_name_with_leading_blanks_or_capitals_is_the_chats_store() {
        for (String name : new String[] {" session-abc", "SESSION-abc", "\tSession-abc"}) {
            assertThat(ChatStorePolicy.isChatStoreName(name)).as(name).isTrue();
            assertThat(ChatStorePolicy.chatSessionOf(name, null)).as(name).contains("abc");
            assertThat(ChatStorePolicy.reachable(name, null, BOB, in("other"))).as(name).isFalse();
            assertThat(ChatStorePolicy.reachable(name, null, ALICE, in("abc"))).as(name).isTrue();
        }
    }

    @Test
    void a_knowledge_base_is_open() {
        VectorStoreInstance kb = store("handbook", VectorStoreInstance.Scope.GLOBAL, null, null);

        assertThat(ChatStorePolicy.reachable("handbook", kb, null, NOWHERE)).isTrue();
        assertThat(ChatStorePolicy.reachable("handbook", null, null, NOWHERE)).isTrue();
        assertThat(ChatStorePolicy.isChatStoreName("session-")).isTrue();
        assertThat(ChatStorePolicy.reachable("session-", null, ALICE, session -> true)).isFalse();
    }
}
