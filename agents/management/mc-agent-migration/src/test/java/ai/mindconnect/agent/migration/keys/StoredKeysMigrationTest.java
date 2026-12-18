package ai.mindconnect.agent.migration.keys;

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
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.adapter.file.FileAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.migration.adapter.file.FileStoredDocuments;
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

/** Stored sessions and managed agents on files, as the versions before the rename wrote them. */
class StoredKeysMigrationTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("local"));

    /** Each current key and the key it was stored under before. */
    private static final Map<String, String> EARLIER = Map.of(
            "\"workingDirectory\"", "\"workingDir\"",
            "\"additionalDirectories\"", "\"additionalDirs\"",
            "\"attachments\"", "\"attachedFiles\"",
            "\"callable\"", "\"callableByAgents\"",
            "\"reviewers\"", "\"responseReviewers\"",
            "\"toolBindingId\"", "\"agentToolId\"",
            "\"fixedParameters\"", "\"params\"",
            "\"requiredParameters\"", "\"requiredParams\"");

    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
            .registerModule(new JavaTimeModule());

    @TempDir
    Path data;

    private StoredKeysMigration migration(ScopeSupplier scope) {
        return new StoredKeysMigration(new FileStoredDocuments(data, json, scope));
    }

    private static AgentDefinition agent() {
        ToolBinding binding = ToolBinding.of("web_read").withMetadata("toolBindingId", "t7")
                .withFixedParameter("site", "example.org").withRequiredParameter("query");
        return AgentDefinition.of("owl", "any")
                .withInstructions("Hoots.")
                .withToolBindings(List.of(binding))
                .withMaxRounds(10)
                .withMetadata("callable", false)
                .withMetadata("reviewers", List.of("checker"))
                .withMetadata("id", "a1");
    }

    /** The file as the current code writes it, then put back into the form before the rename. */
    private static String earlier(Path file) throws Exception {
        String text = Files.readString(file);
        for (Map.Entry<String, String> rename : EARLIER.entrySet()) {
            text = text.replace(rename.getKey(), rename.getValue());
        }
        Files.writeString(file, text);
        return text;
    }

    @Test
    void it_runs_after_the_other_migrations_of_0_9_0() {
        assertThat(migration(SCOPE).version()).isEqualTo("0.9.0");
        assertThat(migration(SCOPE).id()).isGreaterThan("session-conversations")
                .isGreaterThan("namespace-created-by-and-users").isGreaterThan("earlier-runtime");
    }

    @Test
    void sessions_and_agents_stored_before_read_as_the_current_code_writes_them() throws Exception {
        SessionId sessionId = SessionId.of("s1");
        Session session = new Session(sessionId, UserId.of("ada"), Optional.empty(), agent(), Map.of(
                Session.WORKING_DIRECTORY, "/work/owls",
                Session.ADDITIONAL_DIRECTORIES, List.of("/work/mice"),
                "attachments", List.of(Map.of("id", "f1", "name", "owl.png")),
                "title", "Owls"), Instant.parse("2026-11-02T00:00:00Z"));
        new FileSessionRepository(data, json, SCOPE, AccessFilterSupplier.ALL).insert(session);
        ManagedAgent managed = new ManagedAgent(AgentId.of("a1"), agent(), Optional.empty(), Optional.empty(),
                Optional.empty(), ManagedAgent.Status.ACTIVE, Optional.empty(), Optional.empty(), 1);
        new FileAgentRepository(data, json, SCOPE, AccessFilterSupplier.ALL).insert(managed);
        Path sessionFile = data.resolve("local/sessions/s1/runtime-session.json");
        Path agentFile = data.resolve("local/managed-agents/a1.json");
        String currentSession = Files.readString(sessionFile);
        String currentAgent = Files.readString(agentFile);
        assertThat(earlier(sessionFile)).contains("\"workingDir\"", "\"agentToolId\"", "\"requiredParams\"")
                .doesNotContain("\"workingDirectory\"");
        earlier(agentFile);

        assertThat(migration(ScopeSupplier.withHome(new Namespace("other"))).migrate())
                .as("another namespace's run finds nothing of its own").contains("in 0 session(s) and 0 managed");
        assertThat(migration(SCOPE).migrate()).isEqualTo(
                "Renamed stored keys to the Java names in 1 session(s) and 1 managed agent(s)");

        assertThat(json.readTree(sessionFile.toFile())).isEqualTo(json.readTree(currentSession));
        assertThat(json.readTree(agentFile.toFile())).isEqualTo(json.readTree(currentAgent));
        Session read = new FileSessionRepository(data, json, SCOPE, AccessFilterSupplier.ALL).findById(sessionId).orElseThrow();
        assertThat(read.directories().workingDirectory()).contains(Path.of("/work/owls"));
        assertThat(read.agent().tools().getFirst().fixedParameters()).isEqualTo(Map.of("site", "example.org"));
        assertThat(migration(SCOPE).migrate()).as("a second run").contains("in 0 session(s) and 0 managed");
    }

    @Test
    void a_new_key_that_is_there_already_wins_and_the_old_one_goes() throws Exception {
        ObjectNode session = (ObjectNode) json.readTree("""
                {"id": "s1", "metadata": {"title": "Owls", "workingDir": "/old", "workingDirectory": "/new",
                 "additionalDirs": ["/mice"]},
                 "agent": {"metadata": {"callableByAgents": false},
                           "tools": [{"name": "web_read", "metadata": {"agentToolId": "t7",
                                      "overrides": {"tool": "fetch", "requiredParams": ["query"]}}},
                                     {"name": "glob", "metadata": {}}]}}""");

        assertThat(StoredKeysMigration.session(session)).isTrue();

        assertThat(session).isEqualTo(json.readTree("""
                {"id": "s1", "metadata": {"title": "Owls", "workingDirectory": "/new",
                 "additionalDirectories": ["/mice"]},
                 "agent": {"metadata": {"callable": false},
                           "tools": [{"name": "web_read", "metadata": {"toolBindingId": "t7",
                                      "overrides": {"tool": "fetch", "requiredParameters": ["query"]}}},
                                     {"name": "glob", "metadata": {}}]}}"""));
        assertThat(session.get("metadata").fieldNames()).toIterable()
                .as("a renamed field stays where it stood").containsExactly("title", "workingDirectory",
                        "additionalDirectories");
        assertThat(StoredKeysMigration.session(session)).as("nothing left to do").isFalse();
    }

    @Test
    void where_nothing_is_stored_there_is_nothing_to_do() {
        assertThat(migration(SCOPE).migrate()).contains("in 0 session(s) and 0 managed");
        assertThat(new StoredKeysMigration(StoredDocuments.none()).migrate()).contains("in 0 session(s)");
    }
}
