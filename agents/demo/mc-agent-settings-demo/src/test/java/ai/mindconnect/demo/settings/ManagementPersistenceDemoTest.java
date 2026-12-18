package ai.mindconnect.demo.settings;

import static ai.mindconnect.demo.settings.DemoDatabase.PASSWORD;
import static ai.mindconnect.demo.settings.DemoDatabase.USER;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.jdbc.plugin.DataSourceSetting;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;

/**
 * The same for a whole installation on {@link ManagementRuntimeBuilder}: one {@link PersistenceSetting} moves
 * every store — the sessions with their messages, the stored agents and skills, the traces, the todo lists,
 * the user memories and the migration log. The data directory is required all the same; in memory and in
 * Postgres nothing of the stores lands there.
 *
 * <p>Each demo stores an agent, opens a session on it through {@link ManagementRuntime}, has one turn on the
 * {@link ManagedSessionHandle}, builds the installation again and looks for both.
 */
class ManagementPersistenceDemoTest {

    static final UserId ADA = UserId.of("ada");
    static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "fast").withInstructions("You help.");

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("Hello, Ada.");

    @Test
    void in_memory_the_installation_forgets_with_the_process() {
        haveOneTurnIn(this::inMemory);

        try (LocalManagementRuntime runtime = inMemory()) {
            ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, ADA));
            assertThat(ada.agentManagement().findAgentByName("assistant")).isEmpty();
            assertThat(ada.sessionManagement().getSessions(ADA)).isEmpty();
        }
    }

    @Test
    void on_files_agents_and_sessions_survive_a_restart() {
        assertSurvived(this::onFiles, haveOneTurnIn(this::onFiles));
    }

    @Test
    void in_postgres_agents_and_sessions_survive_a_restart() {
        String jdbcUrl = DemoDatabase.freshSchemaUrl();
        assertSurvived(() -> inPostgres(jdbcUrl), haveOneTurnIn(() -> inPostgres(jdbcUrl)));
    }

    /** Stores the agent and has one turn in a session on it; the session's id. */
    private static SessionId haveOneTurnIn(Supplier<LocalManagementRuntime> installation) {
        try (LocalManagementRuntime runtime = installation.get()) {
            ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, ADA));
            ManagedAgent assistant = ada.agentManagement().create(ManagedAgent.of(ASSISTANT));
            try (ManagedSessionHandle session = ada.openSession(assistant.id())) {
                session.ask("I am Ada.");
                return session.sessionId();
            }
        }
    }

    /** Builds the installation again and finds the agent and what was said in the session. */
    private static void assertSurvived(Supplier<LocalManagementRuntime> installation, SessionId session) {
        try (LocalManagementRuntime runtime = installation.get()) {
            ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, ADA));
            assertThat(ada.agentManagement().findAgentByName("assistant")).isPresent();
            assertThat(ada.sessionManagement().getMessages(session)).extracting(message -> message.message().text())
                    .containsSubsequence("I am Ada.", "Hello, Ada.");
        }
    }

    private LocalManagementRuntime inMemory() {
        return new ManagementRuntimeBuilder()
                .modelGateway(model)
                .dataDirectory(data)
                .setting(PersistenceSetting.of(Persistence.MEMORY))
                .build();
    }

    private LocalManagementRuntime onFiles() {
        return new ManagementRuntimeBuilder()
                .modelGateway(model)
                .dataDirectory(data)
                .setting(PersistenceSetting.of(Persistence.FILE))
                .build();
    }

    private LocalManagementRuntime inPostgres(String jdbcUrl) {
        return new ManagementRuntimeBuilder()
                .modelGateway(model)
                .dataDirectory(data)
                .setting(PersistenceSetting.of(Persistence.POSTGRES))
                .setting(DataSourceSetting.of(jdbcUrl, USER, PASSWORD))
                .build();
    }
}
