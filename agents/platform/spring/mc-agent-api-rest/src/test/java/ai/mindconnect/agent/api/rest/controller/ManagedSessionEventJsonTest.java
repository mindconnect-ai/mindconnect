package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.ManagedSessionEvent;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The frames of the user stream keep the keys clients read: {@code type}, {@code sessionId}, {@code status},
 * {@code title}, {@code agentId}, {@code sessionType} — the REST stream and the Admin UI send the same type.
 */
class ManagedSessionEventJsonTest {

    private static final SessionId SESSION = SessionId.of("s-1");
    private static final List<String> KEYS = List.of("type", "sessionId", "status", "title", "agentId", "sessionType");

    @Test
    void anOpenedSessionSaysItsAgentAndKind() {
        Session session = new Session(SESSION, UserId.of("alice"), Optional.empty(),
                AgentDefinition.of("helper", "any"),
                Map.of(ManagedSession.AGENT_ID, "a-1", ManagedSession.TYPE, ManagedSession.CHAT), Instant.now());

        JsonNode frame = json(new SessionLifecycleEvent.Opened(session));

        assertThat(frame.path("type").asText()).isEqualTo("session_started");
        assertThat(frame.path("sessionId").asText()).isEqualTo("s-1");
        assertThat(frame.path("agentId").asText()).isEqualTo("a-1");
        assertThat(frame.path("sessionType").asText()).isEqualTo("chat");
    }

    @Test
    void aTitleAStatusAndADeletionEachSayWhatChanged() {
        JsonNode titled = json(new SessionLifecycleEvent.Renamed(SESSION, "Plan"));
        JsonNode status = json(new SessionLifecycleEvent.StatusChanged(SESSION, SessionStatus.IDLE));
        JsonNode deleted = json(new SessionLifecycleEvent.Deleted(SESSION));

        assertThat(titled.path("type").asText()).isEqualTo("session_titled");
        assertThat(titled.path("title").asText()).isEqualTo("Plan");
        assertThat(status.path("type").asText()).isEqualTo("session_status");
        assertThat(status.path("status").asText()).isEqualTo("idle");
        assertThat(deleted.path("type").asText()).isEqualTo("session_deleted");
        assertThat(deleted.path("sessionId").asText()).isEqualTo("s-1");
    }

    private static JsonNode json(SessionLifecycleEvent event) {
        JsonNode frame = HostJson.MAPPER.valueToTree(ManagedSessionEvent.of(event));
        List<String> names = new ArrayList<>();
        frame.fieldNames().forEachRemaining(names::add);
        assertThat(KEYS).containsAll(names);
        return frame;
    }
}
