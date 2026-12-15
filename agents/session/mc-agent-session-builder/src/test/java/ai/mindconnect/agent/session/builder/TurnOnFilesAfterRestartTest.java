package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * Turns on files: with {@code FileTaskQueuePlugin} beside {@code FileSessionRepositoryPlugin} a
 * runtime over a data directory keeps its turns there, and a runtime started anew over the same
 * directory — as after a restart of the program — goes on with them. No database.
 */
@Timeout(60)
class TurnOnFilesAfterRestartTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withToolBindings(List.of(ToolBinding.of("bash")))
            .withMaxRounds(5);

    @TempDir
    Path directory;

    private final ScriptedModel model = new ScriptedModel();

    /** The services of the runtime built last; one registry per runtime. */
    private PluginRegistry registry;

    private TurnService turnService() {
        return registry.get(TurnService.class);
    }

    private SessionRuntime runtime(Path dataDirectory) {
        return runtimeBuilder(dataDirectory).build();
    }

    private SessionRuntimeBuilder runtimeBuilder(Path dataDirectory) {
        registry = new DefaultPluginRegistry();
        return new SessionRuntimeBuilder().registry(registry).modelGateway(model)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"))
                .plugin(new FileSessionRepositoryPlugin())
                .plugin(new FileTaskQueuePlugin())
                .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)
                .setting(InstallationSetting.DATA_DIRECTORY, dataDirectory)
                .without(SessionTitleGeneratorPlugin.class);
    }

    @Test
    void a_turn_waiting_for_an_approval_outlives_the_runtime_and_the_next_one_resumes_it() throws Exception {
        Session session;
        Turn waiting;
        try (SessionRuntime before = runtime(directory)) {
            session = before.sessionService().createSession(SessionSpec.of(ASSISTANT));
            model.answer(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
            waiting = before.turnService().run(TurnRequest.text(session.id(), "Deploy it."));
            assertThat(waiting.waitsForAnswer()).isTrue();
        }

        try (SessionRuntime after = runtime(directory)) {
            Session resumed = after.sessionService().findSession(session.id()).orElseThrow();
            Optional<Turn> open = turnService().findUnfinishedTurn(resumed.id());

            assertThat(open).hasValueSatisfying(turn -> {
                assertThat(turn.id()).isEqualTo(waiting.id());
                assertThat(turn.waitsForAnswer()).isTrue();
            });
            model.answer(TurnMessage.assistant("Deployed."));
            Turn ended = after.turnService().resume(open.get().id(), List.of(InterruptionAnswer.approve(open.get().interruptions().getFirst().id())));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(model.nextRequest().userTexts()).containsExactly("Deploy it.");
            assertThat(turnService().findUnfinishedTurn(resumed.id())).isEmpty();
        }
    }

    /**
     * Closing is not cancelling: the queue hands a running turn back as queued, and the next
     * runtime runs it again from its start — the model is asked the same question once more.
     */
    @Test
    void a_turn_mid_model_call_when_the_runtime_closes_runs_again_in_the_next_one() throws Exception {
        Session session;
        TurnId running;
        try (SessionRuntime before = runtime(directory)) {
            session = before.sessionService().createSession(SessionSpec.of(ASSISTANT));
            running = turnService().submit(TurnRequest.text(session.id(), "Deploy it."), TurnListener.NOBODY);
            model.nextRequest();                    // the model call is under way when the runtime closes
        }

        try (SessionRuntime after = runtime(directory)) {
            Session resumed = after.sessionService().findSession(session.id()).orElseThrow();

            assertThat(turnService().findUnfinishedTurn(resumed.id())).hasValueSatisfying(turn ->
                    assertThat(turn.id()).isEqualTo(running));
            assertThat(model.nextRequest().userTexts()).containsExactly("Deploy it.");
            model.answer(TurnMessage.assistant("Deployed."));
            Turn ended = turnService().awaitStandstill(running);

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turnService().findUnfinishedTurn(resumed.id())).isEmpty();
        }
    }

    /**
     * A runtime that runs no workers reads the turns on disk and leaves them as they are: the turn
     * handed back when the runtime before closed is still queued after it, the model is not asked,
     * and a turn submitted meanwhile is only queued — both run in the next runtime with workers.
     */
    @Test
    void a_runtime_without_workers_leaves_handed_back_and_submitted_turns_queued() throws Exception {
        Session session;
        TurnId handedBack;
        try (SessionRuntime before = runtime(directory)) {
            session = before.sessionService().createSession(SessionSpec.of(ASSISTANT));
            handedBack = turnService().submit(TurnRequest.text(session.id(), "Deploy it."), TurnListener.NOBODY);
            model.nextRequest();                    // closed mid model call: handed back as queued
        }

        TurnId queued;
        try (SessionRuntime reading = runtimeBuilder(directory).setting(TaskQueuePlugin.RUN_WORKERS, false)
                .build()) {
            Session found = reading.sessionService().findSession(session.id()).orElseThrow();
            // Handed back, it reads as begun (RUNNING) until a worker takes it up again.
            assertThat(turnService().findUnfinishedTurn(found.id())).hasValueSatisfying(turn ->
                    assertThat(turn.id()).isEqualTo(handedBack));
            queued = turnService().submit(TurnRequest.text(session.id(), "And test it."), TurnListener.NOBODY);
            assertThat(model.isAskedWithin(Duration.ofMillis(500))).as("nothing runs without workers").isFalse();
            assertThat(turnService().findTurn(queued)).hasValueSatisfying(turn ->
                    assertThat(turn.status()).isEqualTo(TurnStatus.QUEUED));
        }

        try (SessionRuntime after = runtime(directory)) {
            Session resumed = after.sessionService().findSession(session.id()).orElseThrow();
            assertThat(turnService().findUnfinishedTurn(resumed.id())).hasValueSatisfying(turn ->
                    assertThat(turn.id()).isEqualTo(handedBack));
            assertThat(model.nextRequest().userTexts()).containsExactly("Deploy it.");
            model.answer(TurnMessage.assistant("Deployed."));
            assertThat(turnService().awaitStandstill(handedBack).status())
                    .isEqualTo(TurnStatus.COMPLETED);
            model.answer(TurnMessage.assistant("Tested."));
            assertThat(turnService().awaitStandstill(queued).status())
                    .isEqualTo(TurnStatus.COMPLETED);
            assertThat(turnService().findUnfinishedTurn(resumed.id())).isEmpty();
        }
    }

    /**
     * A crash leaves the turn RUNNING on disk with nobody running it; the next runtime's queue
     * fails it on start ("interrupted by restart"), and the session goes on with the next turn.
     */
    @Test
    void a_turn_mid_model_call_when_the_process_dies_has_failed_when_the_next_one_starts() throws Exception {
        Path crashed = directory.resolve("crashed");
        Session session;
        TurnId running;
        Path live = directory.resolve("live");
        try (SessionRuntime before = runtime(live)) {
            session = before.sessionService().createSession(SessionSpec.of(ASSISTANT));
            running = turnService().submit(TurnRequest.text(session.id(), "Deploy it."), TurnListener.NOBODY);
            model.nextRequest();
            // What a crash leaves: the files as they are while the model call is under way.
            copy(live, crashed);
            model.answer(TurnMessage.assistant("Too late."));
        }

        try (SessionRuntime after = runtime(crashed)) {
            Session resumed = after.sessionService().findSession(session.id()).orElseThrow();

            assertThat(turnService().findTurn(running)).hasValueSatisfying(turn ->
                    assertThat(turn.status()).isEqualTo(TurnStatus.FAILED));
            assertThat(turnService().findUnfinishedTurn(resumed.id())).isEmpty();
            model.answer(TurnMessage.assistant("Hello again."));
            assertThat(after.turnService().ask(resumed.id(), "Are you there?")).isEqualTo("Hello again.");
        }
    }

    private static void copy(Path from, Path to) {
        try (Stream<Path> files = Files.walk(from)) {
            for (Path file : files.toList()) {
                Path target = to.resolve(from.relativize(file).toString());
                if (Files.isDirectory(file)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(file, target);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
