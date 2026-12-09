package ai.mindconnect.demo.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.jdbc.plugin.DataSourceSetting;
import ai.mindconnect.plugin.Persistence;
import ai.mindconnect.plugin.PersistenceSetting;

/**
 * The same for a whole installation on {@link ManagementRuntimeBuilder}: one {@link PersistenceSetting} moves
 * every store — the sessions with their messages, the stored agents and skills, the traces, the todo lists,
 * the user memories and the migration log. The data directory is required all the same; in memory and in
 * Postgres nothing of the stores lands there.
 *
 * <p>Each demo stores an agent, opens a session on it through {@link ScopedManagement}, has one turn on the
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
        haveOneTurn(PersistenceSetting.of(Persistence.MEMORY));

        try (ManagementRuntime runtime = installation(PersistenceSetting.of(Persistence.MEMORY))) {
            ScopedManagement ada = runtime.in(Scope.local().withUser(ADA));
            assertThat(ada.agentManagement().findByName("assistant")).isEmpty();
            assertThat(ada.sessionManagement().getSessions(ADA)).isEmpty();
        }
    }

    @Test
    void on_files_agents_and_sessions_survive_a_restart() {
        SessionId session = haveOneTurn(PersistenceSetting.of(Persistence.FILE));

        assertSurvived(session, PersistenceSetting.of(Persistence.FILE));
    }

    @Test
    void in_postgres_agents_and_sessions_survive_a_restart() {
        DataSourceSetting database = DemoDatabase.freshSchema();
        SessionId session = haveOneTurn(PersistenceSetting.of(Persistence.POSTGRES), database);

        assertSurvived(session, PersistenceSetting.of(Persistence.POSTGRES), database);
    }

    /** The same program whatever the persistence: the settings are the only difference. */
    private ManagementRuntime installation(Object... settings) {
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder()
                .modelGateway(model)
                .dataDirectory(data);
        for (Object setting : settings) {
            builder.setting(setting);
        }
        return builder.build();
    }

    private SessionId haveOneTurn(Object... settings) {
        try (ManagementRuntime runtime = installation(settings)) {
            ScopedManagement ada = runtime.in(Scope.local().withUser(ADA));
            ada.agentManagement().create(ManagedAgent.of(ASSISTANT));
            try (ManagedSessionHandle session = ada.openSession("assistant")) {
                session.ask("I am Ada.");
                return session.getSessionId();
            }
        }
    }

    private void assertSurvived(SessionId session, Object... settings) {
        try (ManagementRuntime runtime = installation(settings)) {
            ScopedManagement ada = runtime.in(Scope.local().withUser(ADA));
            assertThat(ada.agentManagement().findByName("assistant")).isPresent();
            assertThat(ada.sessionManagement().getMessages(session)).extracting(message -> message.message().text())
                    .containsSubsequence("I am Ada.", "Hello, Ada.");
        }
    }
}
