package ai.mindconnect.agent.migration.keys;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.migration.adapter.file.FileStoredDocuments;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.file.FileSessionMessageRepository;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** Message files as the versions before the rename wrote them: a call named its name {@code name}. */
class ToolCallKeysMigrationTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("local"));
    private static final SessionId SESSION = SessionId.of("s1");

    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
            .registerModule(new JavaTimeModule());

    @TempDir
    Path data;

    private ToolCallKeysMigration migration(ScopeSupplier scope) {
        return new ToolCallKeysMigration(new FileStoredDocuments(data, json, scope));
    }

    @Test
    void it_runs_after_the_other_migrations_of_0_9_0() {
        assertThat(migration(SCOPE).version()).isEqualTo("0.9.0");
        assertThat(migration(SCOPE).id()).isGreaterThan("stored-keys-follow-java-names")
                .isGreaterThan("session-conversations").isGreaterThan("earlier-runtime");
    }

    @Test
    void messages_stored_before_read_as_the_current_code_writes_them() throws Exception {
        FileSessionMessageRepository messages = new FileSessionMessageRepository(data, json, SCOPE, Clock.systemUTC());
        TurnId turn = TurnId.of("t1");
        messages.append(SESSION, List.of(
                TurnMessage.user("What is in my notes?").inTurn(turn).stored("m-1"),
                TurnMessage.toolCalls(List.of(ToolCall.of("c1", "read_file", Map.of("path", "notes.md")),
                        ToolCall.of("c2", "read_howto", Map.of()).withTool("skill"))).inTurn(turn).stored("m-2")));
        Map<Path, String> current = files();
        for (Path file : current.keySet()) {
            Files.writeString(file, current.get(file).replace("\"toolName\":", "\"name\":"));
        }
        assertThat(String.join("", files().values())).contains("\"name\":\"read_file\"").doesNotContain("\"toolName\"");

        assertThat(migration(ScopeSupplier.withHome(new Namespace("other"))).migrate())
                .as("another namespace's run finds nothing of its own").endsWith("in 0 message(s)");
        assertThat(migration(SCOPE).migrate()).isEqualTo("Renamed the name of tool calls to toolName in 1 message(s)");

        Map<Path, String> migrated = files();
        for (Path file : current.keySet()) {
            assertThat(migrated.get(file)).as(file.getFileName().toString()).isEqualTo(current.get(file));
        }
        assertThat(messages.findBySession(SESSION)).extracting(StoredMessage::message)
                .flatExtracting(TurnMessage::toolCalls).extracting(ToolCall::toolName, ToolCall::tool)
                .containsExactly(tuple("read_file", "read_file"),
                        tuple("read_howto", "skill"));
        assertThat(migration(SCOPE).migrate()).as("a second run").endsWith("in 0 message(s)");
    }

    @Test
    void a_tool_name_that_is_there_already_wins_and_the_name_goes() throws Exception {
        ObjectNode message = (ObjectNode) json.readTree("""
                {"id": "m-2", "type": "TOOL_CALL", "content": [],
                 "toolCalls": [{"callId": "c1", "name": "old", "toolName": "read_file", "arguments": {}, "tool": "read_file"},
                               {"callId": "c2", "name": "glob", "arguments": {"pattern": "*.md"}, "tool": "glob"}],
                 "metadata": {"name": "kept"}}""");

        assertThat(ToolCallKeysMigration.message(message)).isTrue();

        assertThat(message).isEqualTo(json.readTree("""
                {"id": "m-2", "type": "TOOL_CALL", "content": [],
                 "toolCalls": [{"callId": "c1", "toolName": "read_file", "arguments": {}, "tool": "read_file"},
                               {"callId": "c2", "toolName": "glob", "arguments": {"pattern": "*.md"}, "tool": "glob"}],
                 "metadata": {"name": "kept"}}"""));
        assertThat(message.get("toolCalls").get(1).fieldNames()).toIterable()
                .as("a renamed field stays where it stood").containsExactly("callId", "toolName", "arguments", "tool");
        assertThat(ToolCallKeysMigration.message(message)).as("nothing left to do").isFalse();
    }

    @Test
    void where_nothing_is_stored_there_is_nothing_to_do() {
        assertThat(migration(SCOPE).migrate()).endsWith("in 0 message(s)");
        assertThat(new ToolCallKeysMigration(StoredDocuments.none()).migrate()).endsWith("in 0 message(s)");
    }

    private Map<Path, String> files() throws Exception {
        Path folder = data.resolve("local/sessions/s1/messages");
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> file.getFileName().toString().endsWith(".json"))
                    .collect(Collectors.toMap(file -> file, file -> {
                        try {
                            return Files.readString(file);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }));
        }
    }
}
