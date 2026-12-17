package ai.mindconnect.agent.migration.adapter.pg;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.migration.tool.InstallationToolNamesMigration;
import ai.mindconnect.agent.migration.tool.ToolNamesMigration;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The renamed document tools in the rows of an installation in Postgres, migrated, and migrated again. */
class PgToolNamesMigrationTest {

    private static final String[] TABLES = {"mc_session", "mc_managed_agent", "mc_skill", "mc_workflow", "mc_user_tool",
            "mc_namespace"};

    private Sql sql;

    @BeforeEach
    void setUp() {
        sql = Sql.of(TestDb.require());
        for (String table : TABLES) {
            sql.execute("DROP TABLE IF EXISTS " + table);
        }
        for (String table : new String[] {"mc_session", "mc_managed_agent", "mc_skill"}) {
            sql.execute("CREATE TABLE " + table + " (namespace TEXT NOT NULL, id TEXT NOT NULL, doc JSONB NOT NULL, "
                    + "PRIMARY KEY (namespace, id))");
        }
        sql.execute("CREATE TABLE mc_workflow (partition_key TEXT NOT NULL, id TEXT NOT NULL, doc JSONB NOT NULL, "
                + "PRIMARY KEY (partition_key, id))");
        sql.execute("CREATE TABLE mc_user_tool (id TEXT PRIMARY KEY, user_id TEXT NOT NULL, doc JSONB NOT NULL)");
        sql.execute("CREATE TABLE mc_namespace (id TEXT PRIMARY KEY, doc JSONB NOT NULL)");
    }

    private ToolNamesMigration migration(String namespace) {
        return new ToolNamesMigration(new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace(namespace))),
                Optional::empty, new JsonMapperFactory(List.of()).create());
    }

    private boolean holds(String sqlText, String document, Object... key) {
        Object[] params = new Object[key.length + 1];
        params[0] = document;
        System.arraycopy(key, 0, params, 1, key.length);
        return sql.scalar("SELECT doc = ?::jsonb FROM " + sqlText, Boolean.class, params);
    }

    @Test
    void the_rows_of_the_namespace_take_the_new_names_and_a_second_run_finds_nothing() {
        String agent = """
                {"name": "analyst", "instructions": "Use read_document.",
                 "tools": [{"name": "read_document", "metadata": {"toolBindingId": "t1"}},
                           {"name": "pages", "metadata": {"overrides": {"tool": "grep_document"}}}]}""";
        String renamed = """
                {"name": "analyst", "instructions": "Use document_read.",
                 "tools": [{"name": "document_read", "metadata": {"toolBindingId": "t1"}},
                           {"name": "pages", "metadata": {"overrides": {"tool": "document_grep"}}}]}""";
        sql.update("INSERT INTO mc_session VALUES ('local', 's1', ?::jsonb)",
                "{\"id\": \"s1\", \"metadata\": {\"activatedTools\": [\"read_document\"]}, \"agent\": " + agent + "}");
        sql.update("INSERT INTO mc_session VALUES ('other', 's1', ?::jsonb)", "{\"id\": \"s1\", \"agent\": " + agent + "}");
        sql.update("INSERT INTO mc_managed_agent VALUES ('local', 'a1', ?::jsonb)", "{\"definition\": " + agent + "}");
        sql.update("INSERT INTO mc_skill VALUES ('local', 'k1', ?::jsonb)", "{\"tools\": [\"grep_document\"]}");
        sql.update("INSERT INTO mc_workflow VALUES ('local', 'w1', ?::jsonb)",
                "{\"steps\": [{\"type\": \"toolcall\", \"tool\": \"read_document_section\"}]}");

        assertThat(migration("local").migrate()).isEqualTo("Renamed tools and parameters in 1 session(s), 1 managed agent(s), "
                + "1 skill(s), 1 workflow(s) and the settings of 0 tool(s)");

        assertThat(holds("mc_session WHERE namespace = ? AND id = ?", "{\"id\": \"s1\", \"metadata\": "
                + "{\"activatedTools\": [\"document_read\"]}, \"agent\": " + renamed + "}", "local", "s1")).isTrue();
        assertThat(holds("mc_session WHERE namespace = ? AND id = ?", "{\"id\": \"s1\", \"agent\": " + agent + "}",
                "other", "s1")).as("another namespace waits for its own run").isTrue();
        assertThat(holds("mc_managed_agent WHERE namespace = ? AND id = ?", "{\"definition\": " + renamed + "}",
                "local", "a1")).isTrue();
        assertThat(holds("mc_skill WHERE namespace = ? AND id = ?", "{\"tools\": [\"document_grep\"]}", "local", "k1"))
                .isTrue();
        assertThat(holds("mc_workflow WHERE partition_key = ? AND id = ?",
                "{\"steps\": [{\"type\": \"toolcall\", \"tool\": \"document_section_read\"}]}", "local", "w1")).isTrue();
        assertThat(migration("local").migrate()).as("a second run").startsWith("Renamed tools and parameters in 0 session(s), "
                + "0 managed agent(s), 0 skill(s), 0 workflow(s)");
    }

    @Test
    void the_tools_users_keep_and_the_grants_of_the_installation_take_the_new_names() {
        sql.update("INSERT INTO mc_user_tool VALUES ('u1', 'ada', ?::jsonb)",
                "{\"id\": \"u1\", \"toolName\": \"grep_document\"}");
        sql.update("INSERT INTO mc_namespace VALUES ('sales', ?::jsonb)",
                "{\"id\": \"sales\", \"grants\": [{\"kind\": \"TOOL\", \"name\": \"read_document\"}]}");
        InstallationToolNamesMigration migration = new InstallationToolNamesMigration(
                new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace("local"))), new PgNamespaceDocuments(sql));

        assertThat(migration.migrate()).isEqualTo("Renamed tools and parameters in 1 user tool(s) and the grants of 1 namespace(s)");

        assertThat(holds("mc_user_tool WHERE id = ?", "{\"id\": \"u1\", \"toolName\": \"document_grep\"}", "u1")).isTrue();
        assertThat(holds("mc_namespace WHERE id = ?",
                "{\"id\": \"sales\", \"grants\": [{\"kind\": \"TOOL\", \"name\": \"document_read\"}]}", "sales")).isTrue();
        assertThat(migration.migrate()).as("a second run")
                .isEqualTo("Renamed tools and parameters in 0 user tool(s) and the grants of 0 namespace(s)");
    }
}
