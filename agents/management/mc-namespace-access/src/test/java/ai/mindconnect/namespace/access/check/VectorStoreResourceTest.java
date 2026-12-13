package ai.mindconnect.namespace.access.check;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;

import java.util.Optional;

import org.junit.jupiter.api.Test;

/** A vector store as the access policy knows it: a chat's store its chat's, owned by its user; a knowledge base the namespace's. */
class VectorStoreResourceTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final VectorStoreTemplate TEMPLATE = VectorStoreTemplate.of("default", "embeddings");

    private static Optional<VectorStoreDefinition> store(String name, StoreScope scope, UserId owner) {
        return Optional.of(VectorStoreDefinition.fromTemplate(name, TEMPLATE, scope, Optional.ofNullable(owner)));
    }

    @Test
    void a_chats_store_is_its_owners() {
        Optional<VectorStoreDefinition> store = store("session-gone", StoreScope.session(SessionId.of("gone")), ALICE);

        assertThat(VectorStoreResource.resource("session-gone", store)).isEqualTo(AccessResource.VectorStore
                .of("session-gone").withScope(AccessResource.VectorStore.Scope.SESSION).withOwner(ALICE));
    }

    @Test
    void a_session_scoped_store_of_any_name_and_a_chat_stores_name_are_a_chats() {
        Optional<VectorStoreDefinition> unowned = store("notes", StoreScope.session(SessionId.of("s1")), null);

        assertThat(VectorStoreResource.resource("notes", unowned).scope()).isEqualTo(AccessResource.VectorStore.Scope.SESSION);
        for (String name : new String[] {" session-abc", "SESSION-abc", "\tSession-abc"}) {
            assertThat(VectorStoreResource.resource(name, Optional.empty()).scope()).as(name)
                    .isEqualTo(AccessResource.VectorStore.Scope.SESSION);
        }
    }

    @Test
    void a_knowledge_base_is_the_namespaces() {
        Optional<VectorStoreDefinition> kb = store("handbook", StoreScope.GLOBAL, null);

        assertThat(VectorStoreResource.resource("handbook", kb)).isEqualTo(AccessResource.VectorStore.of("handbook"));
        assertThat(VectorStoreResource.resource("handbook", Optional.empty())).isEqualTo(AccessResource.VectorStore.of("handbook"));
    }
}
