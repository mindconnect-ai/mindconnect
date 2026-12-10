package ai.mindconnect.demo.settings;

import static ai.mindconnect.demo.settings.DemoDatabase.PASSWORD;
import static ai.mindconnect.demo.settings.DemoDatabase.USER;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.jdbc.plugin.DataSourceSetting;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;

/**
 * One {@link SessionRuntimeBuilder} program, three places to keep its sessions — chosen by a
 * {@link PersistenceSetting} alone, never by another plugin or another builder call. The stores of every kind
 * are on the class path ({@code mc-agent-session-file}, {@code mc-agent-session-pg}); each looks at the setting
 * and only the one it names provides. A Postgres store reaches its database through a {@link DataSourceSetting}
 * — in a server the properties {@code persistence.kind=postgres} and {@code datasource.url=…} say the same.
 *
 * <p>Each demo builds its runtime, opens a session, has one turn, builds the runtime again and looks for the
 * session.
 */
class SessionPersistenceDemoTest {

    static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "fast").withInstructions("You help.");

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("Hello, Ada.");

    @Test
    void in_memory_a_session_ends_with_the_runtime() {
        assertThat(afterRestart(this::inMemory)).isEmpty();
    }

    @Test
    void on_files_a_session_survives_a_restart() {
        assertThat(afterRestart(this::onFiles)).hasValueSatisfying(said -> assertThat(said)
                .containsSubsequence("I am Ada.", "Hello, Ada."));
        assertThat(data.resolve("local")).isDirectory();
    }

    @Test
    void in_postgres_a_session_survives_a_restart() {
        String jdbcUrl = DemoDatabase.freshSchemaUrl();
        assertThat(afterRestart(() -> inPostgres(jdbcUrl))).hasValueSatisfying(said -> assertThat(said)
                .containsSubsequence("I am Ada.", "Hello, Ada."));
    }

    /**
     * Has one turn in a session of the first runtime, builds the runtime again and reads what was said in
     * that session there; empty when the second runtime does not know it.
     */
    private static Optional<List<String>> afterRestart(Supplier<SessionRuntime> build) {
        SessionId sessionId;
        try (SessionRuntime runtime = build.get();
             SessionHandle session = runtime.openSession(SessionSpec.of(ASSISTANT))) {
            session.ask("I am Ada.");
            sessionId = session.sessionId();
        }
        try (SessionRuntime runtime = build.get()) {
            return runtime.openExistingSession(sessionId).map(session -> {
                try (session) {
                    return session.getMessages().stream().map(TurnMessage::text).toList();
                }
            });
        }
    }

    private SessionRuntime inMemory() {
        return new SessionRuntimeBuilder()
                .modelGateway(model)
                .dataDirectory(data)
                .agent(ASSISTANT)
                .setting(PersistenceSetting.of(Persistence.MEMORY))
                .build();
    }

    private SessionRuntime onFiles() {
        return new SessionRuntimeBuilder()
                .modelGateway(model)
                .dataDirectory(data)
                .agent(ASSISTANT)
                .setting(PersistenceSetting.of(Persistence.FILE))
                .build();
    }

    private SessionRuntime inPostgres(String jdbcUrl) {
        return new SessionRuntimeBuilder()
                .modelGateway(model)
                .dataDirectory(data)
                .agent(ASSISTANT)
                .setting(PersistenceSetting.of(Persistence.POSTGRES))
                .setting(DataSourceSetting.of(jdbcUrl, USER, PASSWORD))
                .build();
    }
}
