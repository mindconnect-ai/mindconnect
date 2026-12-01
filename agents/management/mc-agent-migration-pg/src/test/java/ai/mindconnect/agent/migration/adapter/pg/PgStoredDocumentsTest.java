package ai.mindconnect.agent.migration.adapter.pg;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.migration.keys.StoredKeysMigration;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The key migration on {@code mc_session} and {@code mc_managed_agent}, rows as the versions before wrote them. */
class PgStoredDocumentsTest {

    private Sql sql;

    @BeforeEach
    void setUp() {
        sql = Sql.of(TestDb.require());
        sql.execute("DROP TABLE IF EXISTS mc_session");
        sql.execute("DROP TABLE IF EXISTS mc_managed_agent");
    }

    private StoredKeysMigration migration(String namespace) {
        return new StoredKeysMigration(new PgStoredDocuments(sql, ScopeSupplier.fixed(new Namespace(namespace))));
    }

    private boolean holds(String table, String namespace, String id, String document) {
        return sql.scalar("SELECT doc = ?::jsonb FROM " + table + " WHERE namespace = ? AND id = ?", Boolean.class,
                document, namespace, id);
    }

    @Test
    void sessions_and_agents_of_the_namespace_are_rewritten_and_the_current_form_is_left() {
        sql.execute("CREATE TABLE mc_session (namespace TEXT NOT NULL, id TEXT NOT NULL, doc JSONB NOT NULL, "
                + "PRIMARY KEY (namespace, id))");
        sql.execute("CREATE TABLE mc_managed_agent (namespace TEXT NOT NULL, id TEXT NOT NULL, doc JSONB NOT NULL, "
                + "PRIMARY KEY (namespace, id))");
        String oldSession = """
                {"id": "s1", "metadata": {"workingDir": "/work/owls", "additionalDirs": ["/work/mice"],
                 "attachedFiles": [{"id": "f1", "name": "owl.png"}]},
                 "agent": {"name": "owl", "metadata": {"responseReviewers": ["checker"]},
                           "tools": [{"name": "web_read", "metadata": {"agentToolId": "t7",
                                      "overrides": {"params": {"site": "example.org"}}}}]}}""";
        sql.update("INSERT INTO mc_session (namespace, id, doc) VALUES ('local', 's1', ?::jsonb)", oldSession);
        sql.update("INSERT INTO mc_session (namespace, id, doc) VALUES ('other', 's1', ?::jsonb)", oldSession);
        String current = "{\"id\": \"s2\", \"metadata\": {\"workingDirectory\": \"/work\"}, \"agent\": {\"name\": \"owl\"}}";
        sql.update("INSERT INTO mc_session (namespace, id, doc) VALUES ('local', 's2', ?::jsonb)", current);
        sql.update("INSERT INTO mc_managed_agent (namespace, id, doc) VALUES ('local', 'a1', ?::jsonb)", """
                {"id": "a1", "definition": {"name": "owl", "metadata": {"callableByAgents": false},
                 "tools": [{"name": "web_read", "metadata": {"overrides": {"requiredParams": ["query"]}}}]}}""");

        assertThat(migration("local").migrate()).isEqualTo(
                "Renamed stored keys to the Java names in 1 session(s) and 1 managed agent(s)");

        assertThat(holds("mc_session", "local", "s1", """
                {"id": "s1", "metadata": {"workingDirectory": "/work/owls", "additionalDirectories": ["/work/mice"],
                 "attachments": [{"id": "f1", "name": "owl.png"}]},
                 "agent": {"name": "owl", "metadata": {"reviewers": ["checker"]},
                           "tools": [{"name": "web_read", "metadata": {"toolBindingId": "t7",
                                      "overrides": {"fixedParameters": {"site": "example.org"}}}}]}}""")).isTrue();
        assertThat(holds("mc_session", "local", "s2", current)).isTrue();
        assertThat(holds("mc_session", "other", "s1", oldSession)).as("another namespace waits for its own run").isTrue();
        assertThat(holds("mc_managed_agent", "local", "a1", """
                {"id": "a1", "definition": {"name": "owl", "metadata": {"callable": false},
                 "tools": [{"name": "web_read", "metadata": {"overrides": {"requiredParameters": ["query"]}}}]}}"""))
                .isTrue();
        assertThat(migration("local").migrate()).as("a second run").contains("in 0 session(s) and 0 managed");
        assertThat(migration("other").migrate()).contains("in 1 session(s) and 0 managed");
    }

    @Test
    void a_database_without_the_tables_has_nothing_to_migrate() {
        assertThat(migration("local").migrate()).contains("in 0 session(s) and 0 managed");
    }
}
