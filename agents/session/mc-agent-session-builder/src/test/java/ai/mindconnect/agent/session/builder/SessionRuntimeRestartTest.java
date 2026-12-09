package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemorySharedStateStore;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/**
 * A session continued by a runtime started anew: sessions on files, and the turns' tasks in a
 * store both runtimes share, as a queue on a database would keep them.
 */
@Timeout(30)
class SessionRuntimeRestartTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.builder()
            .name("assistant")
            .description("Helps.")
            .instructions("You help.")
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash")))
            .maxRounds(5)
            .build();

    @TempDir
    Path directory;

    private final ScriptedModel model = new ScriptedModel();
    private final InMemoryTaskStore tasks = new InMemoryTaskStore();
    private final SharedStateStore sharedState = new InMemorySharedStateStore();

    /** The services of the runtime built last; one registry per runtime. */
    private PluginRegistry services;

    private TurnService turnService() {
        return services.get(TurnService.class);
    }

    private SessionRuntime runtime(TaskQueue queue) {
        services = new DefaultPluginRegistry();
        return new SessionRuntimeBuilder().registry(services).modelGateway(model)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"))
                .plugin(new FileSessionRepositoryPlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, directory)
                .plugin(new Plugin() {
                    @Override
                    public String name() {
                        return "durable-queue";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(TaskQueue.class, () -> queue);
                        registry.provide(SharedStateStore.class, () -> sharedState);
                    }
                })
                .without(SessionTitleGeneratorPlugin.class).build();
    }

    @Test
    void a_session_and_a_steering_message_outlive_the_runtime_and_the_next_one_goes_on_with_them() throws Exception {
        Session session;
        Turn waiting;
        try (LocalTaskQueue queue = new LocalTaskQueue(tasks); SessionRuntime before = runtime(queue)) {
            session = before.sessionService().open(SessionSpec.of(ASSISTANT));
            model.answer(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
            waiting = before.turnService().run(TurnRequest.text(session.id(), "Deploy it."));
            assertThat(waiting.waitsForAnswer()).isTrue();
            assertThat(before.turnService().steer(waiting.id(), List.of(ContentPart.text("Use the staging server."))))
                    .isEqualTo(Steering.ACCEPTED);
        }

        try (LocalTaskQueue queue = new LocalTaskQueue(tasks); SessionRuntime after = runtime(queue)) {
            Session resumed = after.sessionService().findSession(session.id()).orElseThrow();
            Optional<Turn> open = turnService().findUnfinishedTurn(resumed.id());

            assertThat(resumed.id()).isEqualTo(session.id());
            assertThat(open).hasValueSatisfying(turn -> assertThat(turn.id()).isEqualTo(waiting.id()));
            model.nextRequest();
            model.answer(TurnMessage.assistant("Deployed to staging."));
            Turn ended = after.turnService().resume(open.get().id(), InterruptionAnswer.approve(open.get().interruptions().getFirst().id()));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(model.nextRequest().userTexts()).containsExactly("Deploy it.", "Use the staging server.");
        }
    }
}
