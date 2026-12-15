package ai.mindconnect.agent.starter.session;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.plugin.Plugin;
import java.nio.file.Files;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;

/** The beans an application brings, and a turn through the services the starter hands out. */
class SessionAutoConfigurationTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("test"));
    private static final AgentDefinition HELPER = AgentDefinition.of("helper", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);

    @TempDir
    Path dataDirectory;

    @Test
    void a_turn_runs_through_the_services_the_starter_hands_out() {
        LlmChatGateway chat = (request, handler, cancellation, listener) ->
                handler.accept(new LlmChatStreamChunk.TextDelta("Hello."));
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory)
                .withBean(ScopeSupplier.class, () -> SCOPE)
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                // The application's own plugin comes after the starter's: its model is the one that answers.
                .withBean(Plugin.class, () -> new Plugin() {
                    @Override
                    public String name() {
                        return "test-model";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(LlmChatGateway.class, () -> chat);
                    }
                })
                .run(context -> {
                    SessionService sessions = context.getBean(PluginRegistry.class).get(SessionService.class);
                    TurnService turns = context.getBean(PluginRegistry.class).get(TurnService.class);
                    Session session = sessions.createSession(SessionSpec.of(UserId.of("ada"), HELPER));

                    TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY);
                    Turn ended = awaitEnd(turns, turnId);

                    assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
                    assertThat(context.getBean(PluginRegistry.class).get(SessionStore.class).findMessages(session.id()))
                            .extracting(TurnMessage::text).containsExactly("Hi", "Hello.");
                    // The same messages, as the management API reads them.
                    assertThat(context.getBean(PluginRegistry.class).get(SessionManagement.class).getMessages(session.id()))
                            .extracting(managed -> managed.message().text()).containsExactly("Hi", "Hello.");
                    // An agent kept in the management is one the runtime finds by name.
                    context.getBean(PluginRegistry.class).get(AgentManagement.class).create(ManagedAgent.of(HELPER));
                    assertThat(context.getBean(PluginRegistry.class).all(SessionAgentResolver.class).stream()
                            .flatMap(resolver -> resolver.forSession(session).resolve("helper").stream())
                            .map(AgentDefinition::name)).contains("helper");
                    // The same session, as the management API lists it.
                    assertThat(context.getBean(PluginRegistry.class).get(SessionManagement.class).getSessions(UserId.of("ada")))
                            .extracting(listed -> listed.id()).containsExactly(session.id());
                    assertThat(dataDirectory.resolve("test/sessions/" + session.id().value() + "/runtime-session.json"))
                            .exists();
                });
    }

    @Test
    void a_deleted_session_keeps_its_directory_unless_the_installation_says_otherwise() {
        assertThat(directoryAfterDelete()).exists();
        assertThat(directoryAfterDelete("mindconnect.sessions.delete-directory=true")).doesNotExist();
    }

    /** Opens a session, puts a file into its own directory, deletes the session; the directory. */
    private Path directoryAfterDelete(String... properties) {
        Path[] directory = new Path[1];
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory)
                .withPropertyValues(properties)
                .withBean(ScopeSupplier.class, () -> SCOPE)
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                .withBean(Plugin.class, () -> new Plugin() {
                    @Override
                    public String name() {
                        return "test-model";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { });
                    }
                })
                .run(context -> {
                    Session session = context.getBean(PluginRegistry.class).get(SessionService.class)
                            .createSession(SessionSpec.of(UserId.of("ada"), HELPER));
                    directory[0] = context.getBean(PluginRegistry.class).get(UserHome.class)
                            .sessionDirOf("ada", session.id().value()).orElseThrow();
                    Files.createDirectories(directory[0]);
                    Files.writeString(directory[0].resolve("notes.md"), "kept");

                    context.getBean(PluginRegistry.class).get(SessionManagement.class).delete(session.id());
                });
        return directory[0];
    }

    @Test
    void the_management_runtime_and_its_view_of_the_threads_scope_are_beans_and_close_once_with_the_context() {
        AtomicInteger closed = new AtomicInteger();
        ConfigurableApplicationContext[] started = new ConfigurableApplicationContext[1];
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory)
                .withBean(ScopeSupplier.class, () -> SCOPE)
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                // Closed when the registry is: once for each time the runtime is closed.
                .withBean(Plugin.class, () -> new Plugin() {
                    @Override
                    public String name() {
                        return "counting";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { });
                        registry.after(RegistryHook.CLOSE, (closing, none) -> {
                            closed.incrementAndGet();
                            return none;
                        });
                    }
                })
                .run(context -> {
                    started[0] = context.getSourceApplicationContext();
                    ManagementRuntime runtime = context.getBean(ManagementRuntime.class);
                    assertThat(runtime).isSameAs(context.getBean(LocalManagementRuntime.class));
                    assertThat(context.getBean(PluginRegistry.class)).isSameAs(runtime.get(PluginRegistry.class));
                    assertThat(context.getBean(LocalManagementRuntime.class).scopeSupplier().get()).isEqualTo(SCOPE.get());
                    assertThat(context.getBeanNamesForType(SessionRuntime.class)).isEmpty();
                    assertThat(closed).hasValue(0);
                });
        assertThat(started[0].isActive()).isFalse();
        assertThat(closed).as("closed once, by the application runtime").hasValue(1);
    }

    private static Turn awaitEnd(TurnService turns, TurnId turnId) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            Turn turn = turns.findTurn(turnId).orElseThrow();
            if (turn.status() != TurnStatus.QUEUED && turn.status() != TurnStatus.RUNNING) {
                return turn;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("The turn did not end");
    }
}
