package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;

/**
 * {@code dataDirectory(Path)} keeps the sessions on files, so a second runtime over the same directory
 * continues them; {@code store()} without a plugin keeps them in memory, whatever the directory.
 */
@Timeout(60)
class DataDirectoryTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);

    @TempDir
    Path directory;

    private final ScriptedModel model = new ScriptedModel();

    @Test
    void a_session_kept_under_the_data_directory_is_continued_by_the_next_runtime() {
        Session session;
        try (SessionRuntime before = builder().dataDirectory(directory).build()) {
            session = before.sessionService().createSession(SessionSpec.of(ASSISTANT));
            model.answer(TurnMessage.assistant("Hello, Ada."));
            before.turnService().ask(session.id(), "I am Ada.");
        }
        try (SessionRuntime after = builder().dataDirectory(directory).build()) {
            assertThat(after.sessionService().getMessages(session.id())).extracting(TurnMessage::text).contains("I am Ada.", "Hello, Ada.");
        }
    }

    @Test
    void persistence_memory_keeps_the_sessions_in_memory_whatever_the_directory() {
        Session session;
        try (SessionRuntime before = builder().dataDirectory(directory).setting(PersistenceSetting.of(Persistence.MEMORY)).build()) {
            session = before.sessionService().createSession(SessionSpec.of(ASSISTANT));
        }
        try (SessionRuntime after = builder().dataDirectory(directory).build()) {
            assertThat(registry.get(SessionService.class).findSession(session.id())).isEmpty();
        }
    }

    /** The services of the runtime built last; one registry per runtime. */
    private PluginRegistry registry;

    private SessionRuntimeBuilder builder() {
        registry = new DefaultPluginRegistry();
        return new SessionRuntimeBuilder().registry(registry).modelGateway(model)
                .without(SessionTitleGeneratorPlugin.class);
    }
}
