package ai.mindconnect.agent.migration.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.migration.keys.StoredDocuments;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

class ChatMarkMigrationTest {

    private static final Clock AT = Clock.fixed(Instant.parse("2026-12-22T10:00:00Z"), ZoneOffset.UTC);

    private final ObjectMapper json = new ObjectMapper();

    private ObjectNode session(String text) throws Exception {
        return (ObjectNode) json.readTree(text);
    }

    /** The stored sessions as a list: every one is read, whatever the keys, and one that changed counts. */
    private static StoredDocuments over(List<ObjectNode> sessions) {
        return (kind, keys, change) -> kind == StoredDocuments.Kind.SESSION
                ? (int) sessions.stream().filter(change::apply).count() : 0;
    }

    @Test
    void every_stored_session_is_marked_as_shown_and_nothing_else_of_it_changes() throws Exception {
        ObjectNode chat = session("""
                {"id": "s-1", "userId": "alice", "parentId": null, "agent": {"name": "Scout"},
                 "metadata": {"type": "chat", "title": "Quarterly numbers"}, "createdAt": "2026-11-02T08:00:00Z"}""");
        ObjectNode bare = session("""
                {"id": "s-2", "userId": "alice", "createdAt": "2026-11-03T08:00:00Z"}""");

        String done = new ChatMarkMigration(over(List.of(chat, bare)), AT).migrate();

        assertThat(done).isEqualTo("Marked 2 session(s) as shown, 0 of them as branched");
        assertThat(chat).isEqualTo(session("""
                {"id": "s-1", "userId": "alice", "parentId": null, "agent": {"name": "Scout"},
                 "metadata": {"type": "chat", "title": "Quarterly numbers", "chat.shownAt": "2026-12-22T10:00:00Z"},
                 "createdAt": "2026-11-02T08:00:00Z"}"""));
        assertThat(bare.path("metadata").path("chat.shownAt").asText()).isEqualTo("2026-12-22T10:00:00Z");
    }

    @Test
    void the_top_of_a_tree_with_a_branch_is_marked_as_branched_and_a_sub_agents_session_makes_none() throws Exception {
        ObjectNode top = session("""
                {"id": "top", "parentId": null, "metadata": {"type": "chat"}}""");
        ObjectNode branch = session("""
                {"id": "branch", "parentId": "top", "metadata": {"type": "chat"}}""");
        ObjectNode branchOfBranch = session("""
                {"id": "deeper", "parentId": "branch", "metadata": {"type": "chat"}}""");
        ObjectNode delegating = session("""
                {"id": "lead", "parentId": null, "metadata": {"type": "chat"}}""");
        ObjectNode subAgent = session("""
                {"id": "sub", "parentId": "lead", "metadata": {"parentToolCallId": "call-1"}}""");

        String done = new ChatMarkMigration(over(List.of(top, branch, branchOfBranch, delegating, subAgent)), AT)
                .migrate();

        assertThat(done).isEqualTo("Marked 5 session(s) as shown, 1 of them as branched");
        assertThat(top.path("metadata").path("chat.branched").asBoolean()).isTrue();
        assertThat(branch.path("metadata").has("chat.branched")).isFalse();
        assertThat(delegating.path("metadata").has("chat.branched")).isFalse();
    }

    @Test
    void a_mark_that_is_there_is_left_and_a_second_run_writes_nothing() throws Exception {
        ObjectNode opened = session("""
                {"id": "s-1", "metadata": {"type": "chat", "chat.shownAt": "2026-12-01T09:00:00Z"}}""");
        ObjectNode fresh = session("""
                {"id": "s-2", "metadata": {"type": "chat"}}""");
        StoredDocuments stored = over(List.of(opened, fresh));

        assertThat(new ChatMarkMigration(stored, AT).migrate()).startsWith("Marked 1 session(s)");
        assertThat(opened.path("metadata").path("chat.shownAt").asText()).isEqualTo("2026-12-01T09:00:00Z");
        assertThat(new ChatMarkMigration(stored, AT).migrate()).as("nothing left to do").startsWith("Marked 0 session(s)");
        assertThat(ChatMarkMigration.mark(session("""
                {"id": "odd", "metadata": "not an object"}"""), "now", Set.of())).as("left as it lies").isFalse();
    }
}
