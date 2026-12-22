package ai.mindconnect.agent.migration.adapter.pg;

import ai.mindconnect.agent.migration.chat.ChatMarkMigration;
import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The marks of the chat on {@code mc_session}: rows as the versions before wrote them get them added, in the
 * namespace of the run, and nothing else of a row changes.
 */
class PgChatMarkMigrationTest {

    private Sql sql;

    @BeforeEach
    void setUp() {
        sql = Sql.of(TestDb.require());
        sql.execute("DROP TABLE IF EXISTS mc_session");
    }

    private ChatMarkMigration migration(String namespace) {
        return new ChatMarkMigration(new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace(namespace))),
                java.time.Clock.systemUTC());
    }

    private String stored(String namespace, String id, String path) {
        return sql.scalar("SELECT doc #>> ?::text[] FROM mc_session WHERE namespace = ? AND id = ?", String.class,
                path, namespace, id);
    }

    @Test
    void stored_sessions_are_marked_as_shown_the_top_of_a_branched_tree_as_branched_and_the_rest_is_kept() {
        sql.execute("CREATE TABLE mc_session (namespace TEXT NOT NULL, id TEXT NOT NULL, doc JSONB NOT NULL, "
                + "PRIMARY KEY (namespace, id))");
        String top = "{\"id\": \"top\", \"userId\": \"alice\", \"parentId\": null, "
                + "\"metadata\": {\"type\": \"chat\", \"title\": \"Quarterly numbers\"}}";
        sql.update("INSERT INTO mc_session (namespace, id, doc) VALUES ('local', 'top', ?::jsonb)", top);
        sql.update("INSERT INTO mc_session (namespace, id, doc) VALUES ('other', 'top', ?::jsonb)", top);
        sql.update("INSERT INTO mc_session (namespace, id, doc) VALUES ('local', 'branch', ?::jsonb)",
                "{\"id\": \"branch\", \"userId\": \"alice\", \"parentId\": \"top\", \"metadata\": {\"type\": \"chat\"}}");
        sql.update("INSERT INTO mc_session (namespace, id, doc) VALUES ('local', 'opened', ?::jsonb)",
                "{\"id\": \"opened\", \"userId\": \"alice\", \"parentId\": null, "
                        + "\"metadata\": {\"type\": \"chat\", \"chat.shownAt\": \"2026-12-01T09:00:00Z\"}}");

        assertThat(migration("local").migrate()).isEqualTo("Marked 2 session(s) as shown, 1 of them as branched");

        assertThat(stored("local", "top", "{metadata,chat.shownAt}")).isNotBlank();
        assertThat(stored("local", "top", "{metadata,chat.branched}")).isEqualTo("true");
        assertThat(stored("local", "top", "{metadata,title}")).isEqualTo("Quarterly numbers");
        assertThat(stored("local", "top", "{userId}")).isEqualTo("alice");
        assertThat(stored("local", "branch", "{metadata,chat.shownAt}")).isNotBlank();
        assertThat(stored("local", "branch", "{metadata,chat.branched}")).isNull();
        assertThat(stored("local", "opened", "{metadata,chat.shownAt}")).isEqualTo("2026-12-01T09:00:00Z");
        assertThat(stored("other", "top", "{metadata,chat.shownAt}")).as("another namespace waits for its own run")
                .isNull();
        assertThat(migration("local").migrate()).as("a second run").startsWith("Marked 0 session(s)");
    }

    @Test
    void a_database_without_the_table_has_nothing_to_mark() {
        assertThat(migration("local").migrate()).isEqualTo("Marked 0 session(s) as shown, 0 of them as branched");
    }
}
