package ai.mindconnect.agent.migration.adapter.pg;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.migration.keys.InlineMediaKeysMigration;
import ai.mindconnect.agent.migration.keys.StoredKeysMigration;
import ai.mindconnect.agent.migration.keys.ToolCallKeysMigration;
import ai.mindconnect.agent.migration.keys.TurnTaskInlineMediaMigration;
import ai.mindconnect.agent.migration.keys.TurnTaskKeysMigration;
import ai.mindconnect.agent.migration.memory.FormWindowMemoryMigration;
import ai.mindconnect.agent.migration.turn.SteeringContentMigration;
import ai.mindconnect.agent.migration.turn.TurnTaskOutcomeMigration;
import ai.mindconnect.agent.migration.workflow.WorkflowStepTypesMigration;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The key migration on {@code mc_session} and {@code mc_managed_agent}, and the step type migration on
 * {@code mc_workflow}, and the removal of the memory setting the agent form wrote, rows as the versions
 * before wrote them, and the rename of the calls' name on {@code mc_session_message}.
 */
class PgStoredDocumentsTest {

    private Sql sql;

    @BeforeEach
    void setUp() {
        sql = Sql.of(TestDb.require());
        sql.execute("DROP TABLE IF EXISTS mc_session");
        sql.execute("DROP TABLE IF EXISTS mc_managed_agent");
        sql.execute("DROP TABLE IF EXISTS mc_workflow");
        sql.execute("DROP TABLE IF EXISTS mc_session_message");
        sql.execute("DROP TABLE IF EXISTS mc_task");
        sql.execute("DROP TABLE IF EXISTS mc_session_steering");
    }

    private StoredKeysMigration migration(String namespace) {
        return new StoredKeysMigration(new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace(namespace))));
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

    @Test
    void workflows_of_the_namespace_name_their_steps_by_type_id() {
        sql.execute("CREATE TABLE mc_workflow (partition_key TEXT NOT NULL, id TEXT NOT NULL, name TEXT, "
                + "updated_at TIMESTAMPTZ NOT NULL DEFAULT now(), doc JSONB NOT NULL, PRIMARY KEY (partition_key, id))");
        String old = """
                {"@class": "ai.mindconnect.workflow.domain.WorkflowData", "name": "w", "type": "workflow",
                 "steps": [{"@class": "ai.mindconnect.agent.tools.workflow.step.ToolCallData", "name": "t",
                            "tool": "web_read", "type": "toolcall"}]}""";
        sql.update("INSERT INTO mc_workflow (partition_key, id, doc) VALUES ('local', 'w', ?::jsonb)", old);
        sql.update("INSERT INTO mc_workflow (partition_key, id, doc) VALUES ('other', 'w', ?::jsonb)", old);
        WorkflowStepTypesMigration local = new WorkflowStepTypesMigration(
                new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace("local"))));

        assertThat(local.migrate()).isEqualTo("Named the steps by type id in 1 workflow(s)");

        assertThat(holdsWorkflow("local", """
                {"type": "workflow", "name": "w", "steps": [{"type": "toolcall", "name": "t", "tool": "web_read"}]}"""))
                .isTrue();
        assertThat(holdsWorkflow("other", old)).as("another namespace waits for its own run").isTrue();
        assertThat(local.migrate()).as("a second run").contains("in 0 workflow(s)");
    }

    @Test
    void the_window_the_agent_form_wrote_goes_from_agents_and_sessions_of_the_namespace() {
        sql.execute("CREATE TABLE mc_session (namespace TEXT NOT NULL, id TEXT NOT NULL, doc JSONB NOT NULL, "
                + "PRIMARY KEY (namespace, id))");
        sql.execute("CREATE TABLE mc_managed_agent (namespace TEXT NOT NULL, id TEXT NOT NULL, doc JSONB NOT NULL, "
                + "PRIMARY KEY (namespace, id))");
        String written = """
                {"id": "a1", "definition": {"name": "owl", "metadata": {"id": "a1", "memory": {"strategy": "window"}}}}""";
        String chosen = """
                {"id": "a2", "definition": {"name": "mouse", "metadata": {"memory": {"strategy": "window", "maxMessages": 20}}}}""";
        sql.update("INSERT INTO mc_managed_agent (namespace, id, doc) VALUES ('local', 'a1', ?::jsonb)", written);
        sql.update("INSERT INTO mc_managed_agent (namespace, id, doc) VALUES ('other', 'a1', ?::jsonb)", written);
        sql.update("INSERT INTO mc_managed_agent (namespace, id, doc) VALUES ('local', 'a2', ?::jsonb)", chosen);
        sql.update("INSERT INTO mc_session (namespace, id, doc) VALUES ('local', 's1', ?::jsonb)", """
                {"id": "s1", "parentId": "s0", "metadata": {}, "agent": {"name": "owl", "metadata": {"memory": {"strategy": "Window"}}}}""");
        FormWindowMemoryMigration local = new FormWindowMemoryMigration(
                new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace("local"))));

        assertThat(local.migrate()).isEqualTo(
                "Removed the memory setting the agent form wrote by itself from 1 session(s) and 1 managed agent(s)");

        assertThat(holds("mc_managed_agent", "local", "a1", """
                {"id": "a1", "definition": {"name": "owl", "metadata": {"id": "a1"}}}""")).isTrue();
        assertThat(holds("mc_managed_agent", "local", "a2", chosen)).isTrue();
        assertThat(holds("mc_managed_agent", "other", "a1", written)).as("another namespace waits for its own run").isTrue();
        assertThat(holds("mc_session", "local", "s1", """
                {"id": "s1", "parentId": "s0", "metadata": {}, "agent": {"name": "owl", "metadata": {}}}""")).isTrue();
        assertThat(local.migrate()).as("a second run").contains("from 0 session(s) and 0 managed");
    }

    @Test
    void the_calls_of_the_messages_of_the_namespace_name_their_tool_name() {
        sql.execute("CREATE TABLE mc_session_message (namespace TEXT NOT NULL, session_id TEXT NOT NULL, seq BIGINT NOT NULL, "
                + "id TEXT NOT NULL, stored_at TIMESTAMPTZ NOT NULL DEFAULT now(), doc JSONB NOT NULL, "
                + "PRIMARY KEY (namespace, session_id, seq))");
        String old = """
                {"id": "m-2", "turnId": "t1", "type": "TOOL_CALL", "content": [],
                 "toolCalls": [{"callId": "c1", "name": "read_file", "arguments": {"path": "notes.md"}, "tool": "read_file"}],
                 "metadata": {"callIds": ["c1"]}}""";
        String user = """
                {"id": "m-1", "turnId": "t1", "type": "USER", "content": [{"kind": "text", "text": "Notes?"}],
                 "toolCalls": [], "metadata": {}}""";
        sql.update("INSERT INTO mc_session_message (namespace, session_id, seq, id, doc) VALUES ('local', 's1', 1, 'm-1', ?::jsonb)", user);
        sql.update("INSERT INTO mc_session_message (namespace, session_id, seq, id, doc) VALUES ('local', 's1', 2, 'm-2', ?::jsonb)", old);
        sql.update("INSERT INTO mc_session_message (namespace, session_id, seq, id, doc) VALUES ('other', 's1', 2, 'm-2', ?::jsonb)", old);
        ToolCallKeysMigration local = new ToolCallKeysMigration(
                new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace("local"))));

        assertThat(local.migrate()).isEqualTo("Renamed the name of tool calls to toolName in 1 message(s)");

        assertThat(holdsMessage("local", 2, """
                {"id": "m-2", "turnId": "t1", "type": "TOOL_CALL", "content": [],
                 "toolCalls": [{"callId": "c1", "toolName": "read_file", "arguments": {"path": "notes.md"}, "tool": "read_file"}],
                 "metadata": {"callIds": ["c1"]}}""")).isTrue();
        assertThat(holdsMessage("local", 1, user)).isTrue();
        assertThat(holdsMessage("other", 2, old)).as("another namespace waits for its own run").isTrue();
        assertThat(local.migrate()).as("a second run").endsWith("in 0 message(s)");
    }

    @Test
    void the_state_of_every_finished_turn_task_follows_the_java_names_whichever_namespace_runs() {
        sql.execute("CREATE TABLE mc_task (id TEXT PRIMARY KEY, type TEXT NOT NULL, status TEXT NOT NULL, "
                + "payload JSONB NOT NULL DEFAULT '{}'::jsonb, state JSONB NOT NULL DEFAULT '{}'::jsonb)");
        sql.update("INSERT INTO mc_task (id, type, status, payload, state) VALUES ('t1', 'turn', 'COMPLETED', ?::jsonb, ?::jsonb)",
                "{\"namespace\": \"acme\", \"sessionId\": \"s1\"}", """
                {"begun": true, "turnStatus": "COMPLETED",
                 "outcome": {"status": "COMPLETED", "incompleteReason": null, "inputTokens": 10, "outputTokens": 2,
                             "rounds": 1, "answer": null}}""");
        String call = "{\"turnStatus\": \"kept\"}";
        sql.update("INSERT INTO mc_task (id, type, status, state) VALUES ('c1', 'tool-call', 'COMPLETED', ?::jsonb)", call);
        TurnTaskKeysMigration other = new TurnTaskKeysMigration(
                new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace("other"))));

        assertThat(other.migrate()).isEqualTo(
                "Renamed turnStatus to status and put the tokens into usage in the state of 1 turn task(s)");

        assertThat(holdsTask("t1", "{\"namespace\": \"acme\", \"sessionId\": \"s1\"}", """
                {"begun": true, "status": "COMPLETED",
                 "outcome": {"status": "COMPLETED", "incompleteReason": null,
                             "usage": {"inputTokens": 10, "outputTokens": 2, "cachedInputTokens": 0, "reasoningTokens": 0},
                             "rounds": 1, "answer": null}}""")).isTrue();
        assertThat(holdsTask("c1", "{}", call)).as("a task of another type").isTrue();
        assertThat(new TurnTaskKeysMigration(new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace("local"))))
                .migrate()).as("a second run").contains("of 0 turn task(s)");
    }

    @Test
    void inline_media_of_messages_steering_and_turn_tasks_name_their_bytes_base64_data() {
        sql.execute("CREATE TABLE mc_session_message (namespace TEXT NOT NULL, session_id TEXT NOT NULL, seq BIGINT NOT NULL, "
                + "id TEXT NOT NULL, stored_at TIMESTAMPTZ NOT NULL DEFAULT now(), doc JSONB NOT NULL, "
                + "PRIMARY KEY (namespace, session_id, seq))");
        sql.execute("CREATE TABLE mc_session_steering (namespace TEXT NOT NULL, session_id TEXT NOT NULL, doc JSONB NOT NULL, "
                + "PRIMARY KEY (namespace, session_id))");
        sql.execute("CREATE TABLE mc_task (id TEXT PRIMARY KEY, type TEXT NOT NULL, status TEXT NOT NULL, "
                + "payload JSONB NOT NULL DEFAULT '{}'::jsonb, state JSONB NOT NULL DEFAULT '{}'::jsonb)");
        String oldMessage = """
                {"id": "m-1", "type": "USER", "toolCalls": [], "metadata": {},
                 "content": [{"kind": "image", "detail": "AUTO", "source": {"kind": "inline", "data": "cG5n", "mediaType": "image/png"}}]}""";
        sql.update("INSERT INTO mc_session_message (namespace, session_id, seq, id, doc) VALUES ('local', 's1', 1, 'm-1', ?::jsonb)", oldMessage);
        sql.update("INSERT INTO mc_session_message (namespace, session_id, seq, id, doc) VALUES ('other', 's1', 1, 'm-1', ?::jsonb)", oldMessage);
        sql.update("INSERT INTO mc_session_steering (namespace, session_id, doc) VALUES ('local', 's1', ?::jsonb)", """
                {"sessionId": "s1", "waiting": [{"id": "w1", "content": [{"kind": "image", "detail": "AUTO",
                 "source": {"kind": "inline", "data": "cG5n", "mediaType": "image/png"}}]}]}""");
        sql.update("INSERT INTO mc_task (id, type, status, payload) VALUES ('t1', 'turn', 'SUSPENDED', ?::jsonb)", """
                {"namespace": "acme", "userMessage": {"id": "m-1", "content": [{"kind": "audio",
                 "source": {"kind": "inline", "data": "UklG", "mediaType": "audio/wav"}}]}}""");
        PgStoredDocuments local = new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace("local")));

        assertThat(new InlineMediaKeysMigration(local).migrate()).isEqualTo(
                "Renamed the data of inline media to base64Data in 1 message(s) and the steering of 1 session(s)");
        assertThat(new TurnTaskInlineMediaMigration(local).migrate()).isEqualTo(
                "Renamed the data of inline media to base64Data in 1 turn task(s)");

        assertThat(holdsMessage("local", 1, oldMessage.replace("\"data\"", "\"base64Data\""))).isTrue();
        assertThat(holdsMessage("other", 1, oldMessage)).as("another namespace waits for its own run").isTrue();
        assertThat(sql.scalar("SELECT doc = ?::jsonb FROM mc_session_steering WHERE namespace = 'local'", Boolean.class, """
                {"sessionId": "s1", "waiting": [{"id": "w1", "content": [{"kind": "image", "detail": "AUTO",
                 "source": {"kind": "inline", "base64Data": "cG5n", "mediaType": "image/png"}}]}]}""")).isTrue();
        assertThat(holdsTask("t1", """
                {"namespace": "acme", "userMessage": {"id": "m-1", "content": [{"kind": "audio",
                 "source": {"kind": "inline", "base64Data": "UklG", "mediaType": "audio/wav"}}]}}""", "{}")).isTrue();
        assertThat(new InlineMediaKeysMigration(local).migrate()).as("a second run").contains("in 0 message(s)");
        assertThat(new TurnTaskInlineMediaMigration(local).migrate()).as("a second run").contains("in 0 turn task(s)");
    }

    @Test
    void steering_kept_as_text_and_old_turn_outcomes_are_written_in_the_current_form() {
        sql.execute("CREATE TABLE mc_session_steering (namespace TEXT NOT NULL, session_id TEXT NOT NULL, doc JSONB NOT NULL, "
                + "PRIMARY KEY (namespace, session_id))");
        sql.execute("CREATE TABLE mc_task (id TEXT PRIMARY KEY, type TEXT NOT NULL, status TEXT NOT NULL, "
                + "payload JSONB NOT NULL DEFAULT '{}'::jsonb, state JSONB NOT NULL DEFAULT '{}'::jsonb)");
        String oldSteering = """
                {"sessionId": "s1", "waiting": [{"id": "w1", "content": null, "text": "Skip vendor C."}]}""";
        sql.update("INSERT INTO mc_session_steering (namespace, session_id, doc) VALUES ('local', 's1', ?::jsonb)", oldSteering);
        sql.update("INSERT INTO mc_session_steering (namespace, session_id, doc) VALUES ('other', 's1', ?::jsonb)", oldSteering);
        sql.update("INSERT INTO mc_task (id, type, status, state) VALUES ('t1', 'turn', 'COMPLETED', ?::jsonb)", """
                {"status": "COMPLETED", "outcome": {"status": "COMPLETED", "rounds": 1, "text": "Done."}}""");
        sql.update("INSERT INTO mc_task (id, type, status, state) VALUES ('t2', 'turn', 'COMPLETED', ?::jsonb)", """
                {"status": "WAITING", "outcome": {"status": "WAITING_FOR_TOOLS", "rounds": 2, "answer": null}}""");
        PgStoredDocuments local = new PgStoredDocuments(sql, ScopeSupplier.withHome(new Namespace("local")));

        assertThat(new SteeringContentMigration(local).migrate())
                .isEqualTo("Moved the text of waiting messages into their content in the steering of 1 session(s)");
        assertThat(new TurnTaskOutcomeMigration(local).migrate())
                .isEqualTo("Rewrote the outcome of 2 turn task(s) from WAITING_FOR_TOOLS or a text-only answer");

        assertThat(sql.scalar("SELECT doc = ?::jsonb FROM mc_session_steering WHERE namespace = 'local'", Boolean.class, """
                {"sessionId": "s1", "waiting": [{"id": "w1", "content": [{"kind": "text", "text": "Skip vendor C."}]}]}"""))
                .isTrue();
        assertThat(sql.scalar("SELECT doc = ?::jsonb FROM mc_session_steering WHERE namespace = 'other'", Boolean.class,
                oldSteering)).as("another namespace waits for its own run").isTrue();
        assertThat(holdsTask("t1", "{}", """
                {"status": "COMPLETED", "outcome": {"status": "COMPLETED", "rounds": 1,
                 "answer": {"id": null, "turnId": null, "type": "ASSISTANT", "content": [{"kind": "text", "text": "Done."}],
                            "toolCalls": [], "metadata": {}}}}""")).isTrue();
        assertThat(holdsTask("t2", "{}", """
                {"status": "WAITING", "outcome": {"status": "WAITING", "rounds": 2, "answer": null}}""")).isTrue();
        assertThat(new SteeringContentMigration(local).migrate()).as("a second run").endsWith("of 0 session(s)");
        assertThat(new TurnTaskOutcomeMigration(local).migrate()).as("a second run").contains("of 0 turn task(s)");
    }

    private boolean holdsTask(String id, String payload, String state) {
        return sql.scalar("SELECT payload = ?::jsonb AND state = ?::jsonb FROM mc_task WHERE id = ?", Boolean.class,
                payload, state, id);
    }

    private boolean holdsMessage(String namespace, long seq, String document) {
        return sql.scalar("SELECT doc = ?::jsonb FROM mc_session_message WHERE namespace = ? AND session_id = 's1' AND seq = ?",
                Boolean.class, document, namespace, seq);
    }

    private boolean holdsWorkflow(String partition, String document) {
        return sql.scalar("SELECT doc = ?::jsonb FROM mc_workflow WHERE partition_key = ? AND id = 'w'", Boolean.class,
                document, partition);
    }
}
