package ai.mindconnect.demo.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.jdbc.plugin.DataSourceSetting;
import ai.mindconnect.plugin.Persistence;
import ai.mindconnect.plugin.PersistenceSetting;

/**
 * One {@link SessionRuntimeBuilder} program, three places to keep its sessions — chosen by a
 * {@link PersistenceSetting} alone, never by another plugin or another builder call. The stores of every kind
 * are on the class path ({@code mc-agent-session-file}, {@code mc-agent-session-pg}); each looks at the setting
 * and only the one it names provides. A Postgres store reaches its database through a {@link DataSourceSetting}
 * — in a server the properties {@code persistence.kind=postgres} and {@code datasource.url=…} say the same.
 *
 * <p>Each demo opens a session, has one turn, builds the runtime again and looks for the session.
 */
class SessionPersistenceDemoTest {

    static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "fast").withInstructions("You help.");

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("Hello, Ada.");

    @Test
    void in_memory_a_session_ends_with_the_runtime() {
        SessionId session = haveOneTurn(PersistenceSetting.of(Persistence.MEMORY));

        try (SessionRuntime runtime = runtime(PersistenceSetting.of(Persistence.MEMORY))) {
            assertThat(runtime.openExistingSession(session)).isEmpty();
        }
    }

    @Test
    void on_files_a_session_survives_a_restart() {
        SessionId session = haveOneTurn(PersistenceSetting.of(Persistence.FILE));

        try (SessionRuntime runtime = runtime(PersistenceSetting.of(Persistence.FILE))) {
            assertThat(runtime.openExistingSession(session).orElseThrow().getMessages()).extracting(TurnMessage::text)
                    .containsSubsequence("I am Ada.", "Hello, Ada.");
        }
        assertThat(data.resolve("local")).isDirectory();
    }

    @Test
    void in_postgres_a_session_survives_a_restart() {
        DataSourceSetting database = DemoDatabase.freshSchema();
        SessionId session = haveOneTurn(PersistenceSetting.of(Persistence.POSTGRES), database);

        try (SessionRuntime runtime = runtime(PersistenceSetting.of(Persistence.POSTGRES), database)) {
            assertThat(runtime.openExistingSession(session).orElseThrow().getMessages()).extracting(TurnMessage::text)
                    .containsSubsequence("I am Ada.", "Hello, Ada.");
        }
    }

    /** The same program whatever the persistence: the settings are the only difference. */
    private SessionRuntime runtime(Object... settings) {
        SessionRuntimeBuilder builder = new SessionRuntimeBuilder()
                .modelGateway(model)
                .dataDirectory(data)
                .agent(ASSISTANT);
        for (Object setting : settings) {
            builder.setting(setting);
        }
        return builder.build();
    }

    private SessionId haveOneTurn(Object... settings) {
        try (SessionRuntime runtime = runtime(settings);
             SessionHandle session = runtime.openSession(SessionSpec.of(ASSISTANT))) {
            session.ask("I am Ada.");
            return session.getSessionId();
        }
    }
}
