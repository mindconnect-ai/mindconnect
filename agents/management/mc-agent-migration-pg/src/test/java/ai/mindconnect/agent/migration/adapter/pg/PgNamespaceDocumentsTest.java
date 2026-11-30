package ai.mindconnect.agent.migration.adapter.pg;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.migration.namespace.NamespaceCreatorAndUsersMigration;
import ai.mindconnect.jdbc.Sql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The namespace migration on {@code mc_namespace}, a table of the whole installation. */
class PgNamespaceDocumentsTest {

    private Sql sql;

    @BeforeEach
    void setUp() {
        sql = Sql.of(TestDb.require());
        sql.execute("DROP TABLE IF EXISTS mc_namespace");
    }

    private void stored(String id, String document) {
        sql.update("INSERT INTO mc_namespace (id, doc) VALUES (?, ?::jsonb)", id, document);
    }

    private String read(String id) {
        return sql.scalar("SELECT doc::text FROM mc_namespace WHERE id = ?", String.class, id);
    }

    private NamespaceCreatorAndUsersMigration migration() {
        return new NamespaceCreatorAndUsersMigration(new PgNamespaceDocuments(sql));
    }

    @Test
    void owner_and_members_are_rewritten_and_the_current_form_is_left() {
        sql.execute("CREATE TABLE mc_namespace (id TEXT PRIMARY KEY, doc JSONB NOT NULL)");
        stored("old", """
                {"id":"old","displayName":null,"owner":"david@local","createdAt":"2026-09-15T12:00:00Z",\
                "members":["david@local","alice@local"]}""");
        String current = "{\"id\":\"team-a\",\"createdBy\":\"david@example.com\",\"createdAt\":\"2026-01-02T03:04:05Z\","
                + "\"admins\":[\"david@example.com\"],\"users\":[\"anna@example.com\"]}";
        stored("team-a", current);
        String currentAsStored = read("team-a");

        assertThat(migration().migrate()).startsWith("Rewrote 1 ");

        assertThat(sql.scalar("SELECT doc = ?::jsonb FROM mc_namespace WHERE id = 'old'", Boolean.class,
                "{\"id\":\"old\",\"displayName\":null,\"createdBy\":\"david@local\","
                        + "\"createdAt\":\"2026-09-15T12:00:00Z\",\"users\":[\"david@local\",\"alice@local\"]}"))
                .isTrue();
        assertThat(read("team-a")).isEqualTo(currentAsStored);
        assertThat(migration().migrate()).as("the run in the next namespace").startsWith("Rewrote 0 ");
    }

    @Test
    void a_database_without_namespaces_has_nothing_to_migrate() {
        assertThat(migration().migrate()).startsWith("Rewrote 0 ");
    }
}
