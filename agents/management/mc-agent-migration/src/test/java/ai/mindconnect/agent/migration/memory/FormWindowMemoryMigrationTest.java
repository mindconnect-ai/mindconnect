package ai.mindconnect.agent.migration.memory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.adapter.file.FileAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.migration.adapter.file.FileStoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/** Stored agents and sessions on files, with the memory settings the versions before stored. */
class FormWindowMemoryMigrationTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("local"));
    private static final Instant THEN = Instant.parse("2026-11-30T00:00:00Z");

    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
            .registerModule(new JavaTimeModule());

    @TempDir
    Path data;

    private FormWindowMemoryMigration migration(ScopeSupplier scope) {
        return new FormWindowMemoryMigration(new FileStoredDocuments(data, json, scope));
    }

    private static AgentDefinition agent(String name, Object memory) {
        return AgentDefinition.of(name, "any")
                .withInstructions("Hoots.")
                .withMaxRounds(10)
                .withMetadata(memory == null ? Map.of("id", name) : Map.of("id", name, "memory", memory));
    }

    private void stored(String name, Object memory) {
        new FileAgentRepository(data, json, SCOPE, AccessFilterSupplier.ALL).insert(new ManagedAgent(AgentId.of(name), agent(name, memory),
                Optional.empty(), Optional.empty(), Optional.empty(), ManagedAgent.Status.ACTIVE, Optional.empty(),
                Optional.empty(), 1));
    }

    private void session(String id, Optional<SessionId> parent, Object memory) {
        new FileSessionRepository(data, json, SCOPE, AccessFilterSupplier.ALL).insert(new Session(SessionId.of(id), UserId.of("ada"), parent,
                agent("owl", memory), Map.of("title", "Owls"), THEN));
    }

    private Object memoryOf(String agent) {
        return new FileAgentRepository(data, json, SCOPE, AccessFilterSupplier.ALL).findById(AgentId.of(agent)).orElseThrow()
                .definition().metadata().get("memory");
    }

    private Object sessionMemoryOf(String session) {
        return new FileSessionRepository(data, json, SCOPE, AccessFilterSupplier.ALL).findById(SessionId.of(session)).orElseThrow()
                .agent().metadata().get("memory");
    }

    @Test
    void it_is_one_of_0_9_0() {
        assertThat(migration(SCOPE).version()).isEqualTo("0.9.0");
    }

    @Test
    void only_the_window_the_form_wrote_goes_from_agents_and_from_the_sessions_copies() throws Exception {
        stored("written-by-the-form", Map.of("strategy", "window"));
        stored("upper-case", Map.of("strategy", "WINDOW"));
        stored("window-of-twenty", Map.of("strategy", "window", "maxMessages", 20));
        stored("window-with-a-ratio", Map.of("strategy", "window", "maxConversationRatio", 0.5));
        stored("stateless", Map.of("strategy", "none"));
        stored("compacting", Map.of("strategy", "compact"));
        stored("saying-nothing", null);
        session("chat-of-its-own", Optional.empty(), Map.of("strategy", "window"));
        session("sub-agent", Optional.of(SessionId.of("chat-of-its-own")), Map.of("strategy", "window"));
        session("chosen", Optional.empty(), Map.of("strategy", "window", "maxMessages", 8));
        String untouched = Files.readString(data.resolve("local/managed-agents/window-of-twenty.json"));

        assertThat(migration(ScopeSupplier.withHome(new Namespace("other"))).migrate())
                .as("another namespace's run finds nothing of its own").contains("from 0 session(s) and 0 managed");
        assertThat(migration(SCOPE).migrate()).isEqualTo(
                "Removed the memory setting the agent form wrote by itself from 2 session(s) and 2 managed agent(s)");

        assertThat(memoryOf("written-by-the-form")).isNull();
        assertThat(memoryOf("upper-case")).isNull();
        assertThat(memoryOf("window-of-twenty")).isEqualTo(Map.of("strategy", "window", "maxMessages", 20));
        assertThat(memoryOf("window-with-a-ratio")).isEqualTo(Map.of("strategy", "window", "maxConversationRatio", 0.5));
        assertThat(memoryOf("stateless")).isEqualTo(Map.of("strategy", "none"));
        assertThat(memoryOf("compacting")).isEqualTo(Map.of("strategy", "compact"));
        assertThat(memoryOf("saying-nothing")).isNull();
        assertThat(sessionMemoryOf("chat-of-its-own")).isNull();
        assertThat(sessionMemoryOf("sub-agent")).isNull();
        assertThat(sessionMemoryOf("chosen")).isEqualTo(Map.of("strategy", "window", "maxMessages", 8));
        assertThat(new FileSessionRepository(data, json, SCOPE, AccessFilterSupplier.ALL).findById(SessionId.of("sub-agent")).orElseThrow()
                .parentId()).contains(SessionId.of("chat-of-its-own"));
        assertThat(Files.readString(data.resolve("local/managed-agents/window-of-twenty.json")))
                .as("a document it leaves is not written").isEqualTo(untouched);

        assertThat(migration(SCOPE).migrate()).as("a restart").contains("from 0 session(s) and 0 managed");
    }

    @Test
    void the_rest_of_a_definition_stays_as_it_was() throws Exception {
        ObjectNode session = (ObjectNode) json.readTree("""
                {"id": "s1", "metadata": {"memory": {"strategy": "window"}},
                 "agent": {"name": "owl", "metadata": {"id": "a1", "memory": {"strategy": "window"},
                           "callable": false}, "tools": []}}""");

        assertThat(FormWindowMemoryMigration.removed(session.get("agent"))).isTrue();

        assertThat(session).isEqualTo(json.readTree("""
                {"id": "s1", "metadata": {"memory": {"strategy": "window"}},
                 "agent": {"name": "owl", "metadata": {"id": "a1", "callable": false}, "tools": []}}"""));
        assertThat(FormWindowMemoryMigration.removed(session.get("agent"))).as("nothing left to do").isFalse();
    }

    @Test
    void where_nothing_is_stored_there_is_nothing_to_do() {
        assertThat(migration(SCOPE).migrate()).contains("from 0 session(s) and 0 managed");
        assertThat(new FormWindowMemoryMigration(StoredDocuments.none()).migrate()).contains("from 0 session(s)");
    }
}
