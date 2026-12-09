package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.taskqueue.TaskAdvisor;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A stop that follows the answer to an approval ends the turn there, wherever the turn stands when the
 * stop arrives: the model is not asked again, nothing of a continued answer is kept, and the call that
 * was answered runs to its end or not at all.
 */
@Timeout(30)
class StopAfterApprovalAnswerTest {

    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("operator")
            .description("Operates.")
            .instructions("You operate.")
            .model("any")
            .toolBindings(ToolBinding.of("deploy"))
            .build();
    private static final String CANCELLED = "Cancelled by user before the tool finished";

    private final ScriptedModel model = new ScriptedModel();
    private final AtomicInteger deployed = new AtomicInteger();
    /** What stops the turn at the moment a test names; nothing until the turn has asked. */
    private final AtomicReference<Runnable> stop = new AtomicReference<>(() -> { });
    private final AtomicReference<String> stopAt = new AtomicReference<>("");
    /** One task at a time, so that a turn held in its model call keeps every other task in the queue. */
    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore(), 1);
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
            .agent(AGENT)
            .tool(Tool.needingApproval(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> {
                deployed.incrementAndGet();
                return "deployed";
            })))
            .plugin(Plugin.of("stop-at", into -> {
                into.provide(TaskQueue.class, () -> queue);
                into.contribute(SessionListener.class, SessionRecording.ofEvents(event -> {
                    if (event.kind().equals(EventType.APPROVAL_RESOLVED.kind())) {
                        stopAt("the worker applies the answer");
                    }
                }));
                into.around(SessionHook.MODEL_CALL, (call, next) -> {
                    stopAt("the model call is on its way");
                    return next.apply(call);
                });
            }))
            .without(SessionTitleGeneratorPlugin.class).build();
    private final TurnService turnService = registry.get(TurnService.class);
    private final Session session = runtime.sessionService().open(SessionSpec.of(AGENT));

    @AfterEach
    void close() {
        runtime.close();
        queue.close();
    }

    @Test
    void a_stop_before_a_worker_picks_the_answered_turn_up_closes_the_call_and_runs_nothing() throws Exception {
        TurnId turnId = askedForApproval();
        // Another session's turn holds the one worker: the answered turn waits in the queue.
        CompletableFuture<Void> release = new CompletableFuture<>();
        model.hold(release).answer("Elsewhere.");
        Session other = runtime.sessionService().open(SessionSpec.of(AGENT));
        turnService.submit(TurnRequest.text(other.id(), "Something else."), TurnListener.NOBODY);
        model.nextRequest();

        turnService.submitResume(session.id(), List.of(InterruptionAnswer.approve("c1")));
        turnService.cancel(turnId);
        release.complete(null);

        assertThat(turnService.awaitIdle(other.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
        assertStopped(turnId);
        assertThat(deployed).as("the approved call did not run").hasValue(0);
        assertThat(toolResults(turnId)).containsExactly(CANCELLED);
        assertThat(model.requests()).as("the turn asked the model once, the other turn once").hasSize(2);
    }

    @Test
    void a_stop_as_a_worker_picks_the_answered_call_up_closes_the_call_and_runs_nothing() throws Exception {
        TurnId turnId = askedForApproval();
        queue.addAdvisor(new TaskAdvisor() {
            @Override
            public TaskOutcome aroundExecute(TaskContext taskContext, Execution chain) throws Exception {
                if (turnId.value().equals(taskContext.task().parentTaskId())) {
                    stopAt("a worker picked the call up");
                }
                return chain.proceed(taskContext);
            }
        });
        stopAt.set("a worker picked the call up");

        turnService.submitResume(session.id(), List.of(InterruptionAnswer.approve("c1")));

        assertStopped(turnId);
        assertThat(deployed).as("the approved call did not run").hasValue(0);
        assertThat(toolResults(turnId)).containsExactly(CANCELLED);
        assertThat(model.requests()).hasSize(1);
    }

    @Test
    void a_stop_while_the_worker_applies_the_answer_closes_the_call_and_runs_nothing() throws Exception {
        TurnId turnId = askedForApproval();
        stopAt.set("the worker applies the answer");

        turnService.submitResume(session.id(), List.of(InterruptionAnswer.approve("c1")));

        assertStopped(turnId);
        assertThat(deployed).as("the approved call did not run").hasValue(0);
        assertThat(toolResults(turnId)).containsExactly(CANCELLED);
        assertThat(model.requests()).hasSize(1);
    }

    @Test
    void a_stop_between_the_rounds_look_and_the_model_call_leaves_the_model_unasked() throws Exception {
        TurnId turnId = askedForApproval();
        model.answer("finished");
        stopAt.set("the model call is on its way");

        turnService.submitResume(session.id(), List.of(InterruptionAnswer.approve("c1")));

        assertStopped(turnId);
        assertThat(deployed).as("the call ran before the stop").hasValue(1);
        assertThat(toolResults(turnId)).containsExactly("deployed");
        assertThat(model.requests()).as("the model is not asked for the continued turn").hasSize(1);
    }

    /** A turn that called the tool and waits for its approval; from here on a stop is the turn's. */
    private TurnId askedForApproval() throws InterruptedException {
        model.callTool("c1", "deploy", Map.of("to", "production"));
        TurnId turnId = turnService.submit(TurnRequest.text(session.id(), "Deploy it."), TurnListener.NOBODY);
        model.nextRequest();
        assertThat(turnService.awaitIdle(session.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        stop.set(() -> turnService.cancel(turnId));
        return turnId;
    }

    /** Stops the turn if {@code moment} is the one the test named, once. */
    private void stopAt(String moment) {
        if (stopAt.compareAndSet(moment, "")) {
            stop.get().run();
        }
    }

    private void assertStopped(TurnId turnId) {
        assertThat(turnService.awaitIdle(session.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
        assertThat(turnService.findTurn(turnId).orElseThrow().status()).isEqualTo(TurnStatus.CANCELLED);
        assertThat(turnService.getMessages(session.id(), turnId)).extracting(TurnMessage::type)
                .as("nothing of a continued answer is kept").doesNotContain(TurnMessage.Type.ASSISTANT);
    }

    /** The results of the turn's calls, once the calls the stop left open are closed. */
    private List<String> toolResults(TurnId turnId) {
        queue.await("turn-close-" + turnId.value(), Duration.ofSeconds(10));
        return turnService.getMessages(session.id(), turnId).stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .map(TurnMessage::text).toList();
    }
}
