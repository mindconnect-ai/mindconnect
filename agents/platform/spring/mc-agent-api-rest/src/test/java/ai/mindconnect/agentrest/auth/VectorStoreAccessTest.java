package ai.mindconnect.agentrest.auth;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agentrest.SessionFixture;
import ai.mindconnect.vectorstore.tools.VectorStoreInstance;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** REST's side of the shared rule, in the cases where it once decided otherwise than the tools. */
class VectorStoreAccessTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");

    private final SessionFixture sessions = new SessionFixture();
    private final VectorStoreAccess access = new VectorStoreAccess(new SessionAccess(sessions.runtime(), new Oversight(sessions.runtime(), false)),
                new Oversight(sessions.runtime(), false));

    private static VectorStoreInstance store(String name, VectorStoreInstance.Scope scope, String scopeRef, String owner) {
        return new VectorStoreInstance(name, "default", "embeddings", null, Map.of(), scope, scopeRef, owner,
                Instant.now());
    }

    @Test
    void the_owner_reaches_a_store_whose_session_is_gone() {
        String gone = SessionId.random().value();
        VectorStoreInstance store = store("session-" + gone, VectorStoreInstance.Scope.SESSION, gone, "alice");

        assertThat(access.reachable(store, ALICE)).isTrue();
        assertThat(access.reachable(store, BOB)).isFalse();
    }

    @Test
    void an_old_store_without_owner_answers_to_the_user_of_its_session() {
        String alices = sessions.open("alice", null).id().value();
        VectorStoreInstance store = store("session-" + alices, VectorStoreInstance.Scope.SESSION, alices, null);

        assertThat(access.reachable(store, ALICE)).isTrue();
        assertThat(access.reachable(store, BOB)).isFalse();
    }

    @Test
    void a_session_store_without_scope_ref_answers_to_its_owner_only() {
        assertThat(access.reachable(store("notes", VectorStoreInstance.Scope.SESSION, "", "alice"), ALICE)).isTrue();
        assertThat(access.reachable(store("notes", VectorStoreInstance.Scope.SESSION, "", "alice"), BOB)).isFalse();
        assertThat(access.reachable(store("notes", VectorStoreInstance.Scope.SESSION, null, null), ALICE)).isFalse();
    }

    @Test
    void a_name_with_a_leading_blank_or_capitals_is_the_chats_store() {
        String alices = sessions.open("alice", null).id().value();
        for (String name : new String[] {" session-" + alices, "SESSION-" + alices}) {
            assertThat(VectorStoreAccess.isChatStoreName(name)).as(name).isTrue();
            assertThat(access.reachable(name, null, ALICE)).as(name).isTrue();
            assertThat(access.reachable(name, null, BOB)).as(name).isFalse();
        }
    }

    @Test
    void what_a_caller_may_do_with_a_knowledge_base_is_the_policys_and_a_chats_store_is_its_users_whole() {
        Oversight aliceManages = new Oversight(sessions.runtime(), false) {
            @Override
            public boolean allows(UserId caller, AccessAction action, AccessResource what) {
                return action != AccessAction.MANAGE || ALICE.equals(caller);
            }
        };
        VectorStoreAccess guarded = new VectorStoreAccess(new SessionAccess(sessions.runtime(), aliceManages), aliceManages);
        VectorStoreInstance knowledge = store("kb", VectorStoreInstance.Scope.GLOBAL, null, null);
        String gone = SessionId.random().value();
        VectorStoreInstance bobsUploads = store("session-" + gone, VectorStoreInstance.Scope.SESSION, gone, "bob");

        assertThat(guarded.allows("kb", knowledge, BOB, AccessAction.USE)).isTrue();
        assertThat(guarded.allows("kb", knowledge, BOB, AccessAction.WRITE)).isTrue();
        assertThat(guarded.allows("kb", knowledge, BOB, AccessAction.MANAGE)).isFalse();
        assertThat(guarded.allows("kb", knowledge, ALICE, AccessAction.MANAGE)).isTrue();
        assertThat(guarded.allows(bobsUploads.name(), bobsUploads, BOB, AccessAction.MANAGE)).isTrue();
        assertThat(guarded.allows(bobsUploads.name(), bobsUploads, ALICE, AccessAction.USE)).isFalse();
    }
}
