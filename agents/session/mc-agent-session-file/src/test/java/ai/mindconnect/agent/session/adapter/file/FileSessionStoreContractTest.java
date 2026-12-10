package ai.mindconnect.agent.session.adapter.file;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.service.SessionStoreContract;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/** The store that keeps a session's messages in a repository of their own, over the repositories on files. */
class FileSessionStoreContractTest extends SessionStoreContract {

    private static final ScopeSupplier SCOPE = ScopeSupplier.fixed(new Namespace("test"));

    @TempDir
    Path directory;

    private SessionRepository sessions;

    @Override
    protected SessionRepository sessions() {
        return sessions;
    }

    @Override
    protected SessionStore store() {
        ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
                .registerModule(new JavaTimeModule());
        sessions = new FileSessionRepository(directory, json, SCOPE, AccessFilterSupplier.ALL);
        return new DefaultSessionStore(sessions,
                new FileSessionMessageRepository(directory, json, SCOPE, Clock.systemUTC()));
    }

    @Test
    void the_messages_of_a_deleted_session_leave_no_directory_behind() {
        SessionStore store = store();
        SessionId id = SessionId.of("s1");
        store.insert(new Session(id, UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.parse("2026-11-29T10:00:00Z")));
        store.append(id, List.of(ai.mindconnect.agent.loop.domain.TurnMessage.user("Hello")));
        Path messages = directory.resolve("test").resolve("sessions").resolve("s1").resolve("messages");
        assertThat(messages).isDirectory();

        store.deleteMessages(id);

        assertThat(messages).doesNotExist();
    }

    @Test
    void a_deleted_session_leaves_no_folder_behind_unless_something_else_is_still_in_it() throws Exception {
        SessionStore store = store();
        for (String name : List.of("s1", "s2")) {
            SessionId id = SessionId.of(name);
            store.insert(new Session(id, UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.parse("2026-11-29T10:00:00Z")));
            store.append(id, List.of(ai.mindconnect.agent.loop.domain.TurnMessage.user("Hello")));
        }
        Path folder = directory.resolve("test").resolve("sessions");
        java.nio.file.Files.writeString(folder.resolve("s2").resolve("todos.json"), "{}");

        for (String name : List.of("s1", "s2")) {
            store.deleteMessages(SessionId.of(name));
            sessions.deleteById(SessionId.of(name));
        }

        assertThat(folder.resolve("s1")).doesNotExist();
        assertThat(folder.resolve("s2")).isDirectory();
    }

    @Test
    void a_steering_message_is_still_there_for_a_store_opened_again_on_the_same_directory() {
        SessionStore before = store();
        SessionId id = SessionId.of("s1");
        before.insert(new Session(id, UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.parse("2026-11-29T10:00:00Z")));
        WaitingMessage message = new WaitingMessage("m1", WaitingMessage.Kind.STEERING, TurnId.of("t1"),
                List.of(ai.mindconnect.agent.loop.domain.ContentPart.text("Skip vendor C.")), Instant.parse("2026-11-29T10:01:00Z"));
        before.updateSteering(id, steering -> steering.with(message).closedFor(TurnId.of("t0")));

        SessionSteering after = store().getSteering(id);

        assertThat(after.waiting()).containsExactly(message);
        assertThat(after.accepts(TurnId.of("t0"))).isFalse();
    }

    @Test
    void a_steering_message_stored_as_text_before_steering_took_content_parts_is_read() throws Exception {
        SessionStore store = store();
        SessionId id = SessionId.of("s1");
        store.insert(new Session(id, UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.parse("2026-11-29T10:00:00Z")));
        ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
                .registerModule(new JavaTimeModule());
        Map<String, Object> waiting = new java.util.LinkedHashMap<>();
        waiting.put("id", "m1");
        waiting.put("kind", "STEERING");
        waiting.put("turnId", "t1");
        waiting.put("text", "Skip vendor C.");
        waiting.put("createdAt", Instant.parse("2026-11-29T10:01:00Z"));
        Map<String, Object> old = new java.util.LinkedHashMap<>();
        old.put("sessionId", "s1");
        old.put("waiting", List.of(waiting));
        old.put("closedTurn", null);
        json.writeValue(directory.resolve("test").resolve("sessions").resolve("s1").resolve("steering.json").toFile(), old);

        assertThat(store.getSteering(id).waiting()).containsExactly(new WaitingMessage("m1",
                WaitingMessage.Kind.STEERING, TurnId.of("t1"),
                List.of(ai.mindconnect.agent.loop.domain.ContentPart.text("Skip vendor C.")),
                Instant.parse("2026-11-29T10:01:00Z")));
    }
}
