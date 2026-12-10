package ai.mindconnect.agentrest.auth;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agentrest.SessionFixture;
import ai.mindconnect.agentrest.VectorStoreFixture;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

/** REST's side of the shared rule, in the cases where it once decided otherwise than the tools. */
class VectorStoreAccessTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");

    private final SessionFixture sessions = new SessionFixture();
    private final VectorStoreService stores = VectorStoreFixture.inMemory();
    private final VectorStoreAccess access = new VectorStoreAccess(
            new SessionAccess(sessions.runtime(), new Oversight(sessions.runtime(), false)), provider(stores),
            new Oversight(sessions.runtime(), false));

    private static org.springframework.beans.factory.ObjectProvider<VectorStoreService> provider(VectorStoreService stores) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("vectorStoreService", stores);
        return beans.getBeanProvider(VectorStoreService.class);
    }

    private String register(String name, StoreScope scope, String owner) {
        stores.saveDefinition(new VectorStoreDefinition(name, Optional.of("default"), "embeddings", Optional.empty(),
                Map.of(), scope, Optional.ofNullable(owner).map(UserId::of), Instant.now(), Optional.empty()));
        return name;
    }

    @Test
    void the_owner_reaches_a_store_whose_session_is_gone() {
        SessionId gone = SessionId.random();
        String store = register("session-" + gone.value(), StoreScope.session(gone), "alice");

        assertThat(access.isReachable(store, ALICE)).isTrue();
        assertThat(access.isReachable(store, BOB)).isFalse();
    }

    @Test
    void an_old_store_without_owner_answers_to_the_user_of_its_session() {
        SessionId alices = sessions.open("alice", null).id();
        String store = register("session-" + alices.value(), StoreScope.session(alices), null);

        assertThat(access.isReachable(store, ALICE)).isTrue();
        assertThat(access.isReachable(store, BOB)).isFalse();
    }

    @Test
    void a_session_store_under_a_free_name_answers_to_its_owner_only() {
        register("notes", StoreScope.session(SessionId.random()), "alice");
        register("orphan", StoreScope.session(SessionId.random()), null);

        assertThat(access.isReachable("notes", ALICE)).isTrue();
        assertThat(access.isReachable("notes", BOB)).isFalse();
        assertThat(access.isReachable("orphan", ALICE)).isFalse();
    }

    @Test
    void a_name_with_a_leading_blank_or_capitals_is_the_chats_store() {
        String alices = sessions.open("alice", null).id().value();
        for (String name : new String[] {" session-" + alices, "SESSION-" + alices}) {
            assertThat(access.isReserved(name)).as(name).isTrue();
            assertThat(access.isReachable(name, ALICE)).as(name).isTrue();
            assertThat(access.isReachable(name, BOB)).as(name).isFalse();
        }
    }

    @Test
    void a_knowledge_base_is_open_and_its_name_free() {
        register("handbook", StoreScope.GLOBAL, null);

        assertThat(access.isReachable("handbook", BOB)).isTrue();
        assertThat(access.isReserved("handbook")).isFalse();
        assertThat(access.isReserved("session-anything")).isTrue();
    }

    @Test
    void what_a_caller_may_do_with_a_knowledge_base_is_the_policys_and_a_chats_store_is_its_users_whole() {
        Oversight aliceManages = new Oversight(sessions.runtime(), false) {
            @Override
            public boolean allows(UserId caller, AccessAction action, AccessResource what) {
                return action != AccessAction.MANAGE || ALICE.equals(caller);
            }
        };
        VectorStoreAccess guarded = new VectorStoreAccess(new SessionAccess(sessions.runtime(), aliceManages),
                provider(stores), aliceManages);
        register("kb", StoreScope.GLOBAL, null);
        SessionId gone = SessionId.random();
        String bobsUploads = register("session-" + gone.value(), StoreScope.session(gone), "bob");

        assertThat(guarded.allows("kb", BOB, AccessAction.USE)).isTrue();
        assertThat(guarded.allows("kb", BOB, AccessAction.WRITE)).isTrue();
        assertThat(guarded.allows("kb", BOB, AccessAction.MANAGE)).isFalse();
        assertThat(guarded.allows("kb", ALICE, AccessAction.MANAGE)).isTrue();
        assertThat(guarded.allows(bobsUploads, BOB, AccessAction.MANAGE)).isTrue();
        assertThat(guarded.allows(bobsUploads, ALICE, AccessAction.USE)).isFalse();
    }
}
