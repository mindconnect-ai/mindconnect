package ai.mindconnect.agent.migration.keys;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

import ai.mindconnect.agent.migration.adapter.file.FileStoredDocuments;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Task files as the task store wrote them before a finished turn's state followed the Java names: the
 * status under {@code turnStatus}, the outcome's tokens beside its other values. The tasks lie beside the
 * namespaces, and a run in any namespace reaches them.
 */
class TurnTaskKeysMigrationTest {

    private final ObjectMapper json = new JsonMapperFactory(List.of()).create();

    @TempDir
    Path data;

    private TurnTaskKeysMigration migration(String namespace) {
        return new TurnTaskKeysMigration(new FileStoredDocuments(data, json,
                ScopeSupplier.withHome(new Namespace(namespace))));
    }

    @Test
    void it_runs_once_for_the_installation_with_the_other_migrations_of_0_9_0() {
        assertThat(migration("local").version()).isEqualTo("0.9.0");
        assertThat(migration("local").installationWide()).isTrue();
    }

    @Test
    void the_state_of_finished_turn_tasks_follows_the_java_names_whichever_namespace_it_runs_in() throws Exception {
        Path tasks = Files.createDirectories(data.resolve("task-queue/tasks"));
        Files.writeString(tasks.resolve("t1.json"), """
                {
                  "id" : "t1",
                  "type" : "turn",
                  "status" : "COMPLETED",
                  "payload" : { "namespace" : "acme", "sessionId" : "s1" },
                  "state" : {
                    "begun" : true,
                    "turnStatus" : "INCOMPLETE",
                    "outcome" : { "status" : "INCOMPLETE", "incompleteReason" : "MAX_ROUNDS", "inputTokens" : 10, "outputTokens" : 2, "rounds" : 3, "answer" : null }
                  },
                  "submittedAt" : "2026-11-02T10:00:00Z"
                }""");
        String call = """
                {
                  "id" : "c1",
                  "type" : "tool-call",
                  "status" : "COMPLETED",
                  "payload" : { "inputTokens" : 7 },
                  "state" : { "turnStatus" : "kept" }
                }""";
        Files.writeString(tasks.resolve("c1.json"), call);

        assertThat(migration("other").migrate()).isEqualTo(
                "Renamed turnStatus to status and put the tokens into usage in the state of 1 turn task(s)");

        assertThat(json.readTree(Files.readString(tasks.resolve("t1.json")))).isEqualTo(json.readTree("""
                {"id": "t1", "type": "turn", "status": "COMPLETED", "payload": {"namespace": "acme", "sessionId": "s1"},
                 "state": {"begun": true, "status": "INCOMPLETE",
                           "outcome": {"status": "INCOMPLETE", "incompleteReason": "MAX_ROUNDS",
                                       "usage": {"inputTokens": 10, "outputTokens": 2, "cachedInputTokens": 0, "reasoningTokens": 0},
                                       "rounds": 3, "answer": null}},
                 "submittedAt": "2026-11-02T10:00:00Z"}"""));
        assertThat(Files.readString(tasks.resolve("c1.json"))).as("a task of another type").isEqualTo(call);
        assertThat(json.readTree(Files.readString(tasks.resolve("t1.json"))).get("state").get("outcome").fieldNames())
                .toIterable().as("usage stands where the tokens stood")
                .containsExactly("status", "incompleteReason", "usage", "rounds", "answer");
        assertThat(migration("local").migrate()).as("a second run").contains("of 0 turn task(s)");
    }

    @Test
    void what_has_the_new_key_already_keeps_its_value() throws Exception {
        ObjectNode task = (ObjectNode) json.readTree("""
                {"type": "turn", "state": {"turnStatus": "FAILED", "status": "COMPLETED",
                 "outcome": {"status": "COMPLETED", "inputTokens": 1, "outputTokens": 1,
                             "usage": {"inputTokens": 5, "outputTokens": 6, "cachedInputTokens": 2, "reasoningTokens": 1}}}}""");

        assertThat(TurnTaskKeysMigration.task(task)).isTrue();

        assertThat(task).isEqualTo(json.readTree("""
                {"type": "turn", "state": {"status": "COMPLETED",
                 "outcome": {"status": "COMPLETED",
                             "usage": {"inputTokens": 5, "outputTokens": 6, "cachedInputTokens": 2, "reasoningTokens": 1}}}}"""));
        assertThat(TurnTaskKeysMigration.task(task)).as("nothing left to do").isFalse();
    }

    @Test
    void tasks_the_task_store_holds_open_are_not_written_behind_its_back() throws Exception {
        Path tasks = Files.createDirectories(data.resolve("task-queue/tasks"));
        try (FileChannel lock = FileChannel.open(tasks.resolve(".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock held = lock.lock()) {
            assertThat(migration("local").migrate()).as("nothing to rewrite, no lock needed").contains("of 0 turn task(s)");
        }
        Files.writeString(tasks.resolve("t1.json"), "{\"id\": \"t1\", \"type\": \"turn\", \"state\": {\"turnStatus\": \"COMPLETED\"}}");
        try (FileChannel lock = FileChannel.open(tasks.resolve(".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock held = lock.lock()) {
            assertThatThrownBy(() -> migration("local").migrate()).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("before its tasks were migrated");
        }
    }

    @Test
    void where_no_task_is_stored_there_is_nothing_to_do() {
        assertThat(migration("local").migrate()).contains("of 0 turn task(s)");
        assertThat(new TurnTaskKeysMigration(StoredDocuments.none()).migrate()).contains("of 0 turn task(s)");
    }
}
