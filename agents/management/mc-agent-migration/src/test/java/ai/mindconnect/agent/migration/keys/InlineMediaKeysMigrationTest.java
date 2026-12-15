package ai.mindconnect.agent.migration.keys;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.migration.adapter.file.FileStoredDocuments;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.file.FileSessionMessageRepository;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Messages, steering and turn tasks as the versions before kept an inline media source: its bytes under
 * {@code data}.
 */
class InlineMediaKeysMigrationTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("local"));
    private static final SessionId SESSION = SessionId.of("s1");

    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
            .registerModule(new JavaTimeModule());

    @TempDir
    Path data;

    private FileStoredDocuments documents(ScopeSupplier scope) {
        return new FileStoredDocuments(data, json, scope);
    }

    @Test
    void the_namespace_part_runs_per_namespace_and_the_task_part_once_for_the_installation() {
        assertThat(new InlineMediaKeysMigration(documents(SCOPE)).version()).isEqualTo("0.9.0");
        assertThat(new InlineMediaKeysMigration(documents(SCOPE)).installationWide()).isFalse();
        assertThat(new TurnTaskInlineMediaMigration(documents(SCOPE)).version()).isEqualTo("0.9.0");
        assertThat(new TurnTaskInlineMediaMigration(documents(SCOPE)).installationWide()).isTrue();
    }

    @Test
    void stored_messages_and_steering_read_as_the_current_code_writes_them() throws Exception {
        FileSessionMessageRepository messages = new FileSessionMessageRepository(data, json, SCOPE, Clock.systemUTC());
        messages.append(SESSION, List.of(TurnMessage.user(List.of(new ContentPart.Text("Look."),
                ContentPart.Image.of("png".getBytes(StandardCharsets.UTF_8), "image/png")))
                .inTurn(TurnId.of("t1")).stored("m-1")));
        Path messageFile;
        try (var files = Files.list(data.resolve("local/sessions/s1/messages"))) {
            messageFile = files.filter(file -> file.getFileName().toString().endsWith(".json")).findFirst().orElseThrow();
        }
        String current = Files.readString(messageFile);
        Files.writeString(messageFile, current.replace("\"base64Data\":", "\"data\":"));
        Path steeringFile = data.resolve("local/sessions/s1/steering.json");
        Files.writeString(steeringFile, """
                {"sessionId":"s1","waiting":[{"id":"w1","kind":"STEER","turnId":"t1",
                 "content":[{"kind":"image","source":{"kind":"inline","data":"cG5n","mediaType":"image/png"},"detail":"AUTO"},
                            {"kind":"image","source":{"kind":"url","url":"https://example.org/data.png"},"detail":"AUTO"}],
                 "createdAt":"2026-11-02T10:00:00Z"}],"closedTurn":null}""");

        assertThat(new InlineMediaKeysMigration(documents(ScopeSupplier.withHome(new Namespace("other")))).migrate())
                .as("another namespace's run finds nothing of its own").endsWith("in 0 message(s) and the steering of 0 session(s)");
        assertThat(new InlineMediaKeysMigration(documents(SCOPE)).migrate()).isEqualTo(
                "Renamed the data of inline media to base64Data in 1 message(s) and the steering of 1 session(s)");

        assertThat(Files.readString(messageFile)).isEqualTo(current);
        assertThat(messages.findBySession(SESSION)).extracting(StoredMessage::message)
                .flatExtracting(TurnMessage::content).last().isEqualTo(
                        ContentPart.Image.of("png".getBytes(StandardCharsets.UTF_8), "image/png"));
        assertThat(json.readTree(Files.readString(steeringFile))).isEqualTo(json.readTree("""
                {"sessionId":"s1","waiting":[{"id":"w1","kind":"STEER","turnId":"t1",
                 "content":[{"kind":"image","source":{"kind":"inline","base64Data":"cG5n","mediaType":"image/png"},"detail":"AUTO"},
                            {"kind":"image","source":{"kind":"url","url":"https://example.org/data.png"},"detail":"AUTO"}],
                 "createdAt":"2026-11-02T10:00:00Z"}],"closedTurn":null}"""));
        assertThat(new InlineMediaKeysMigration(documents(SCOPE)).migrate()).as("a second run")
                .endsWith("in 0 message(s) and the steering of 0 session(s)");
    }

    @Test
    void the_user_message_and_the_answer_of_turn_tasks_name_their_bytes_base64_data() throws Exception {
        Path tasks = Files.createDirectories(data.resolve("task-queue/tasks"));
        Files.writeString(tasks.resolve("t1.json"), """
                {"id": "t1", "type": "turn", "status": "SUSPENDED",
                 "payload": {"namespace": "acme", "userMessage": {"id": "m-1", "type": "USER", "toolCalls": [], "metadata": {},
                             "content": [{"kind": "document", "name": "a.pdf",
                                          "source": {"kind": "inline", "data": "JVBE", "mediaType": "application/pdf"}}]}},
                 "state": {"outcome": {"answer": {"id": "m-2", "type": "ASSISTANT", "toolCalls": [], "metadata": {},
                           "content": [{"kind": "audio", "source": {"kind": "inline", "data": "UklG", "mediaType": "audio/wav"}}]}}}}""");

        assertThat(new TurnTaskInlineMediaMigration(documents(ScopeSupplier.withHome(new Namespace("other")))).migrate())
                .isEqualTo("Renamed the data of inline media to base64Data in 1 turn task(s)");

        assertThat(json.readTree(Files.readString(tasks.resolve("t1.json")))).isEqualTo(json.readTree("""
                {"id": "t1", "type": "turn", "status": "SUSPENDED",
                 "payload": {"namespace": "acme", "userMessage": {"id": "m-1", "type": "USER", "toolCalls": [], "metadata": {},
                             "content": [{"kind": "document", "name": "a.pdf",
                                          "source": {"kind": "inline", "base64Data": "JVBE", "mediaType": "application/pdf"}}]}},
                 "state": {"outcome": {"answer": {"id": "m-2", "type": "ASSISTANT", "toolCalls": [], "metadata": {},
                           "content": [{"kind": "audio", "source": {"kind": "inline", "base64Data": "UklG", "mediaType": "audio/wav"}}]}}}}"""));
        assertThat(new TurnTaskInlineMediaMigration(documents(SCOPE)).migrate()).as("a second run")
                .endsWith("in 0 turn task(s)");
    }

    @Test
    void where_nothing_is_stored_there_is_nothing_to_do() {
        assertThat(new InlineMediaKeysMigration(StoredDocuments.none()).migrate()).contains("in 0 message(s)");
        assertThat(new TurnTaskInlineMediaMigration(StoredDocuments.none()).migrate()).contains("in 0 turn task(s)");
    }
}
