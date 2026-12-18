package ai.mindconnect.agent.migration.turn;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import ai.mindconnect.agent.migration.adapter.file.FileStoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Turn task files as the versions before wrote a finished turn's outcome: waiting as
 * {@code WAITING_FOR_TOOLS}, a completed turn's answer as plain {@code text}.
 */
class TurnTaskOutcomeMigrationTest {

    private final ObjectMapper json = new JsonMapperFactory(List.of()).create();

    @TempDir
    Path data;

    private TurnTaskOutcomeMigration migration() {
        return new TurnTaskOutcomeMigration(new FileStoredDocuments(data, json,
                ScopeSupplier.withHome(new Namespace("local"))));
    }

    @Test
    void it_runs_once_for_the_installation_with_the_other_migrations_of_0_9_0() {
        assertThat(migration().version()).isEqualTo("0.9.0");
        assertThat(migration().installationWide()).isTrue();
    }

    @Test
    void old_outcomes_are_written_in_the_form_they_are_read_now() throws Exception {
        Path tasks = Files.createDirectories(data.resolve("task-queue/tasks"));
        Files.writeString(tasks.resolve("t1.json"), """
                {"id": "t1", "type": "turn", "status": "COMPLETED", "payload": {"namespace": "acme"},
                 "state": {"begun": true, "status": "COMPLETED",
                           "outcome": {"status": "COMPLETED", "rounds": 1, "text": "Done."}}}""");
        Files.writeString(tasks.resolve("t2.json"), """
                {"id": "t2", "type": "turn", "status": "COMPLETED", "payload": {"namespace": "acme"},
                 "state": {"begun": true, "status": "WAITING",
                           "outcome": {"status": "WAITING_FOR_TOOLS", "rounds": 2, "answer": null}}}""");
        String current = """
                {"id": "t3", "type": "turn", "status": "SUSPENDED",
                 "payload": {"userMessage": {"content": [{"kind": "text", "text": "Hi."}]}}, "state": {"begun": true}}""";
        Files.writeString(tasks.resolve("t3.json"), current);

        assertThat(migration().migrate())
                .isEqualTo("Rewrote the outcome of 2 turn task(s) from WAITING_FOR_TOOLS or a text-only answer");

        Map<String, Object> answer = json.convertValue(
                json.readTree(Files.readString(tasks.resolve("t1.json"))).get("state").get("outcome").get("answer"),
                new TypeReference<>() { });
        assertThat(json.readTree(Files.readString(tasks.resolve("t1.json"))).get("state").get("outcome").has("text")).isFalse();
        assertThat(new TurnMessageConverter().fromJson(answer)).isEqualTo(TurnMessage.assistant("Done."));
        assertThat(json.readTree(Files.readString(tasks.resolve("t2.json")))).isEqualTo(json.readTree("""
                {"id": "t2", "type": "turn", "status": "COMPLETED", "payload": {"namespace": "acme"},
                 "state": {"begun": true, "status": "WAITING",
                           "outcome": {"status": "WAITING", "rounds": 2, "answer": null}}}"""));
        assertThat(Files.readString(tasks.resolve("t3.json"))).isEqualTo(current);
        assertThat(migration().migrate()).as("a second run").contains("of 0 turn task(s)");
    }

    @Test
    void where_nothing_is_stored_there_is_nothing_to_do() {
        assertThat(migration().migrate()).contains("of 0 turn task(s)");
        assertThat(new TurnTaskOutcomeMigration(StoredDocuments.none()).migrate()).contains("of 0 turn task(s)");
    }
}
