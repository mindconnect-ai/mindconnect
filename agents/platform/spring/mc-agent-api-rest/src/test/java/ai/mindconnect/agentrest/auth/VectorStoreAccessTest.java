package ai.mindconnect.agentrest.auth;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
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
    private final VectorStoreAccess access = new VectorStoreAccess(new SessionAccess(sessions.runtime(), new Oversight(sessions.runtime(), false)));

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
}
