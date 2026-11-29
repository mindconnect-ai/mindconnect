package ai.mindconnect.agent.session.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSteering;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.WaitingMessage;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.service.SessionStoreContract;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;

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
        sessions = new FileSessionRepository(directory, json, SCOPE);
        return new DefaultSessionStore(sessions,
                new FileSessionMessageRepository(directory, json, SCOPE, Clock.systemUTC()));
    }

    @Test
    void a_steering_message_is_still_there_for_a_store_opened_again_on_the_same_directory() {
        SessionStore before = store();
        SessionId id = SessionId.of("s1");
        before.create(new Session(id, UserId.of("ada"), null, null, Map.of(), Instant.parse("2026-11-29T10:00:00Z")));
        WaitingMessage message = new WaitingMessage("m1", WaitingMessage.Kind.STEERING, TurnId.of("t1"),
                "Skip vendor C.", Instant.parse("2026-11-29T10:01:00Z"));
        before.updateSteering(id, steering -> steering.with(message).closedFor(TurnId.of("t0")));

        SessionSteering after = store().steering(id);

        assertThat(after.waiting()).containsExactly(message);
        assertThat(after.accepts(TurnId.of("t0"))).isFalse();
    }
}
