package ai.mindconnect.agent.migration.turn;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.migration.adapter.file.FileStoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepository;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Steering files as the versions before wrote them: a message stored before content parts kept its words in {@code text}. */
class SteeringContentMigrationTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("local"));
    private static final SessionId SESSION = SessionId.of("s1");

    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
            .registerModule(new JavaTimeModule());

    @TempDir
    Path data;

    private SteeringContentMigration migration(ScopeSupplier scope) {
        return new SteeringContentMigration(new FileStoredDocuments(data, json, scope));
    }

    @Test
    void it_runs_per_namespace_with_the_other_migrations_of_0_9_0() {
        assertThat(migration(SCOPE).version()).isEqualTo("0.9.0");
        assertThat(migration(SCOPE).installationWide()).isFalse();
    }

    @Test
    void a_waiting_message_kept_as_text_reads_back_with_its_words_as_content() throws Exception {
        Path file = Files.createDirectories(data.resolve("local/sessions/s1")).resolve("steering.json");
        Files.writeString(file, """
                {"sessionId":"s1","waiting":[
                 {"id":"w1","kind":"STEERING","turnId":"t1","content":null,"text":"Skip vendor C.","createdAt":"2026-11-02T10:00:00Z"},
                 {"id":"w2","kind":"STEERING","turnId":"t1","content":[{"kind":"text","text":"Keep it short."}],"text":null,
                  "createdAt":"2026-11-02T10:01:00Z"}],"closedTurn":null}""");

        assertThat(migration(ScopeSupplier.withHome(new Namespace("other"))).migrate())
                .as("another namespace's run finds nothing of its own").endsWith("of 0 session(s)");
        assertThat(migration(SCOPE).migrate())
                .isEqualTo("Moved the text of waiting messages into their content in the steering of 1 session(s)");

        assertThat(json.readTree(Files.readString(file))).isEqualTo(json.readTree("""
                {"sessionId":"s1","waiting":[
                 {"id":"w1","kind":"STEERING","turnId":"t1","content":[{"kind":"text","text":"Skip vendor C."}],
                  "createdAt":"2026-11-02T10:00:00Z"},
                 {"id":"w2","kind":"STEERING","turnId":"t1","content":[{"kind":"text","text":"Keep it short."}],
                  "createdAt":"2026-11-02T10:01:00Z"}],"closedTurn":null}"""));
        assertThat(new FileSessionRepository(data, json, SCOPE, AccessFilterSupplier.ALL).getSteering(SESSION).waiting())
                .containsExactly(
                        new WaitingMessage("w1", WaitingMessage.Kind.STEERING, TurnId.of("t1"),
                                List.of(new ContentPart.Text("Skip vendor C.")), Instant.parse("2026-11-02T10:00:00Z")),
                        new WaitingMessage("w2", WaitingMessage.Kind.STEERING, TurnId.of("t1"),
                                List.of(new ContentPart.Text("Keep it short.")), Instant.parse("2026-11-02T10:01:00Z")));
        assertThat(migration(SCOPE).migrate()).as("a second run").endsWith("of 0 session(s)");
    }

    @Test
    void content_that_is_there_already_is_kept() throws Exception {
        ObjectNode steering = (ObjectNode) json.readTree("""
                {"waiting":[{"id":"w1","content":[{"kind":"text","text":"New."}],"text":"Old."}]}""");

        assertThat(SteeringContentMigration.steering(steering)).isTrue();

        assertThat(steering).isEqualTo(json.readTree("""
                {"waiting":[{"id":"w1","content":[{"kind":"text","text":"New."}]}]}"""));
        assertThat(SteeringContentMigration.steering(steering)).as("nothing left to do").isFalse();
    }

    @Test
    void where_nothing_is_stored_there_is_nothing_to_do() {
        assertThat(migration(SCOPE).migrate()).endsWith("of 0 session(s)");
        assertThat(new SteeringContentMigration(StoredDocuments.none()).migrate()).endsWith("of 0 session(s)");
    }
}
