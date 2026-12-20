package ai.mindconnect.agent.migration.adapter.pg;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.migration.keys.StoredKeysMigration;
import ai.mindconnect.agent.migration.namespace.NamespaceCreatorAndUsersMigration;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;

/**
 * An installation whose connection works in a schema of its own: the migrations look for their tables
 * where they read them, not in {@code public}.
 */
class PgOwnSchemaTest {

    private Sql publicSchema;
    private Sql ownSchema;

    @BeforeEach
    void setUp() {
        publicSchema = Sql.of(TestDb.require());
        String schema = "migration_own_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        publicSchema.execute("CREATE SCHEMA " + schema);
        ownSchema = Sql.of(TestDb.requireIn(schema));
    }

    @Test
    void the_namespaces_of_the_own_schema_are_migrated_when_public_has_none() {
        publicSchema.execute("DROP TABLE IF EXISTS public.mc_namespace");
        ownSchema.execute("CREATE TABLE mc_namespace (id TEXT PRIMARY KEY, doc JSONB NOT NULL)");
        ownSchema.update("INSERT INTO mc_namespace (id, doc) VALUES ('old', ?::jsonb)",
                "{\"id\":\"old\",\"owner\":\"david@local\",\"members\":[\"david@local\"]}");

        assertThat(new NamespaceCreatorAndUsersMigration(new PgNamespaceDocuments(ownSchema)).migrate())
                .startsWith("Rewrote 1 ");
    }

    @Test
    void an_own_schema_without_namespaces_has_nothing_to_migrate_when_public_has_them() {
        publicSchema.execute("CREATE TABLE IF NOT EXISTS public.mc_namespace (id TEXT PRIMARY KEY, doc JSONB NOT NULL)");

        assertThat(new NamespaceCreatorAndUsersMigration(new PgNamespaceDocuments(ownSchema)).migrate())
                .startsWith("Rewrote 0 ");
    }

    @Test
    void the_sessions_of_the_own_schema_are_migrated_when_public_has_none() {
        publicSchema.execute("DROP TABLE IF EXISTS public.mc_session");
        ownSchema.execute("CREATE TABLE mc_session (namespace TEXT NOT NULL, id TEXT NOT NULL, doc JSONB NOT NULL, "
                + "PRIMARY KEY (namespace, id))");
        ownSchema.update("INSERT INTO mc_session (namespace, id, doc) VALUES ('local', 's1', ?::jsonb)",
                "{\"id\": \"s1\", \"metadata\": {\"workingDir\": \"/work\"}}");

        assertThat(new StoredKeysMigration(new PgStoredDocuments(ownSchema,
                ScopeSupplier.withHome(new Namespace("local")))).migrate()).contains("in 1 session(s)");
    }

    @Test
    void the_earlier_agents_of_the_own_schema_are_read() {
        ownSchema.execute("CREATE TABLE mc_agent_definition (namespace TEXT NOT NULL, id TEXT NOT NULL, "
                + "doc JSONB NOT NULL, PRIMARY KEY (namespace, id))");
        ownSchema.update("INSERT INTO mc_agent_definition (namespace, id, doc) VALUES ('local', 'a1', ?::jsonb)",
                "{\"name\": \"owl\"}");

        assertThat(new PgEarlierRuntimeData(ownSchema, ScopeSupplier.withHome(new Namespace("local"))).agents())
                .hasSize(1);
    }
}
