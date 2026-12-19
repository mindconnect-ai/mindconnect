package ai.mindconnect.agent.cli.agentclient;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.view.TurnEventView;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.SessionService;

/**
 * What the CLI's prompt answers, against a runtime of files with a model the test speaks for: a
 * turn that asks stops being followed instead of being waited for, what waits anywhere in the
 * session tree is listed — a question, a background sub-agent's approval, and after the runtime
 * was built again — and an answer lets the turn that waited go on.
 */
@Timeout(30)
class AgentClientTest {

    /** Each agent answers from a script of its own, by the start of its instructions; then "Done.". */
    private static final class ScriptedModel implements ModelGateway {
        private final Map<String, Deque<TurnMessage>> scripts = new ConcurrentHashMap<>();
        private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

        ScriptedModel add(String instructions, TurnMessage... answers) {
            scripts.computeIfAbsent(instructions, key -> new ArrayDeque<>()).addAll(List.of(answers));
            return this;
        }

        @Override
        public synchronized LlmAnswer ask(ModelRequest request) {
            prompts.add(request.prompt());
            Deque<TurnMessage> script = scripts.entrySet().stream()
                    .filter(entry -> request.prompt().instructions().startsWith(entry.getKey()))
                    .map(Map.Entry::getValue).findFirst().orElse(new ArrayDeque<>());
            return LlmAnswer.of(List.of(script.isEmpty() ? TurnMessage.assistant("Done.") : script.pop()),
                    Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }

    private static final UserId ADA = UserId.of("ada");
    private static final String LEADS = "You delegate.";
    private static final String OPERATES = "You operate.";
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Deploys.")
            .withInstructions(OPERATES)
            .withTools(List.of("deploy"));
    private static final AgentDefinition LEAD = AgentDefinition.of("lead", "any")
            .withDescription("Delegates.")
            .withInstructions(LEADS)
            .withTools(List.of("ask_user"))
            .withSubAgents(List.of("operator"));
    private static final String BUILDS = "You build.";
    private static final AgentDefinition BUILDER = AgentDefinition.of("builder", "any")
            .withDescription("Builds and deploys.")
            .withInstructions(BUILDS)
            .withTools(List.of("build", "deploy"));

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel();
    private final AtomicInteger deployed = new AtomicInteger();
    /** Changes things, so a call of it waits for an approval. */
    private final Tool deploy = Tool.needingApproval(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> {
        deployed.incrementAndGet();
        return "deployed";
    }));
    private final Tool build = Tool.of("build", "Builds.", Schema.object(), arguments -> "built");
    private final List<TurnEventView> seen = new CopyOnWriteArrayList<>();
    private PluginRegistry registry;
    private ManagementRuntime runtime;

    /** The runtime over the test's data directory, built anew as a process that starts again does. */
    private AgentClient client() {
        if (runtime != null) {
            runtime.close();
        }
        registry = new DefaultPluginRegistry();
        runtime = new ManagementRuntimeBuilder().registry(registry).modelGateway(model).dataDirectory(data)
                .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)
                .tool(deploy).tool(build).agent(LEAD).agent(OPERATOR).agent(BUILDER)
                .without(SessionTitleGeneratorPlugin.class).build();
        return new AgentClient(registry);
    }

    @AfterEach
    void close() {
        if (runtime != null) {
            runtime.close();
        }
    }

    private SessionId lead() {
        return runtime.get(SessionService.class).createSession(SessionSpec.of(ADA, LEAD)).id();
    }

    private static TurnMessage call(String callId, String toolName, Map<String, Object> arguments) {
        return TurnMessage.toolCalls(List.of(ToolCall.of(callId, toolName, arguments)));
    }

    private void follow(AgentClient client, SessionId session, String message) {
        client.submit(session, message, turn -> { }, seen::add);
    }

    /** Answers as the prompt does and shows the turn that goes on; the answers nothing waited for any more. */
    private List<NotDelivered> answer(AgentClient client, SessionId session, InterruptionAnswer answer) {
        return client.submitResume(session, List.of(answer), turn -> { }, seen::add).notDelivered();
    }

    @Test
    void a_question_of_the_agent_ends_the_follow_is_listed_and_its_answer_finishes_the_turn() {
        AgentClient client = client();
        model.add(LEADS, call("q1", "ask_user", Map.of("question", "Which city?")),
                TurnMessage.assistant("Bremen it is."));
        SessionId lead = lead();

        follow(client, lead, "Plan a trip.");

        List<Interruption> open = client.openInterruptions(lead);
        assertThat(open).singleElement().satisfies(asked -> {
            assertThat(asked.id()).isEqualTo("q1");
            assertThat(asked.question()).contains("Which city?");
            assertThat(asked.toolApproval()).isEmpty();
            assertThat(asked.sessionId()).isEqualTo(lead);
        });
        assertThat(seen).noneMatch(TurnEventView.Done.class::isInstance);

        assertThat(answer(client, lead, InterruptionAnswer.text("q1", "Bremen"))).isEmpty();

        assertThat(seen).anyMatch(TurnEventView.Done.class::isInstance);
        assertThat(client.openInterruptions(lead)).isEmpty();
        assertThat(model.prompts.getLast().history()).anyMatch(message -> message.text().contains("Bremen"));
    }

    @Test
    void the_approval_a_background_sub_agent_asks_for_is_listed_at_the_lead_and_answered_there() throws Exception {
        AgentClient client = client();
        model.add(LEADS, call("r1", "run_agent", Map.of("name", "operator", "message", "Deploy.", "background", true)),
                TurnMessage.assistant("Started."));
        model.add(OPERATES, call("d1", "deploy", Map.of()), TurnMessage.assistant("Deployed."));
        SessionId lead = lead();
        TurnService turns = registry.get(TurnService.class);

        follow(client, lead, "Have it deployed.");
        // The lead's turn has ended; the operator goes on in the background until it asks.
        assertThat(turns.awaitIdle(lead, Duration.ofSeconds(10))).isEqualTo(SessionStatus.NEEDS_APPROVAL);

        List<Interruption> open = client.openInterruptions(lead);
        assertThat(open).singleElement().satisfies(asked -> {
            assertThat(asked.id()).isEqualTo("d1");
            assertThat(asked.toolApproval()).map(ToolCall::toolName).contains("deploy");
            assertThat(asked.sessionId()).isNotEqualTo(lead.value());
        });
        assertThat(deployed).hasValue(0);

        assertThat(answer(client, lead, InterruptionAnswer.approve("d1"))).isEmpty();

        assertThat(turns.awaitIdle(lead, Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
        assertThat(deployed).hasValue(1);
        assertThat(client.openInterruptions(lead)).isEmpty();
        assertThat(model.prompts).anyMatch(prompt -> prompt.instructions().startsWith(LEADS)
                && prompt.history().stream().anyMatch(message -> message.text().contains("Deployed.")));
    }

    /**
     * The stop that ends the follow too early is one of timing: it is on its way when the answer
     * comes, about once in twenty approvals. A hundred of them miss it about once in five hundred runs.
     */
    @Test
    @Timeout(120)
    void an_approved_turn_is_followed_to_its_end_also_when_a_stop_from_before_the_answer_comes_late() {
        AgentClient client = client();
        TurnService turns = registry.get(TurnService.class);
        for (int i = 0; i < 100; i++) {
            model.add(BUILDS, TurnMessage.toolCalls(List.of(ToolCall.of("b" + i, "build", Map.of()),
                    ToolCall.of("d" + i, "deploy", Map.of()), ToolCall.of("c" + i, "build", Map.of()))),
                    TurnMessage.assistant("Built and deployed."));
            SessionId builder = runtime.get(SessionService.class).createSession(SessionSpec.of(ADA, BUILDER)).id();
            follow(client, builder, "Ship it.");
            seen.clear();

            answer(client, builder, InterruptionAnswer.approve("d" + i));

            assertThat(seen).as("approval %d", i).anyMatch(TurnEventView.Done.class::isInstance);
            turns.awaitIdle(builder, Duration.ofSeconds(10));
        }
    }

    @Test
    void a_question_left_open_is_listed_after_the_runtime_was_built_again_and_answered_there() {
        AgentClient before = client();
        model.add(LEADS, call("q1", "ask_user", Map.of("question", "Which city?")),
                TurnMessage.assistant("Bremen it is."));
        SessionId lead = lead();
        follow(before, lead, "Plan a trip.");

        AgentClient after = client();

        assertThat(after.openInterruptions(lead)).extracting(Interruption::id).containsExactly("q1");
        assertThat(answer(after, lead, InterruptionAnswer.text("q1", "Bremen"))).isEmpty();
        assertThat(after.openInterruptions(lead)).isEmpty();
        assertThat(seen).anyMatch(TurnEventView.Done.class::isInstance);
    }

    @Test
    void an_answer_to_what_no_longer_waits_is_reported_and_nothing_is_followed() {
        AgentClient client = client();
        SessionId lead = lead();

        assertThat(answer(client, lead, InterruptionAnswer.text("gone", "Too late.")))
                .containsExactly(new NotDelivered(InterruptionAnswer.text("gone", "Too late."), NotDelivered.Reason.NOT_WAITING));
        assertThat(seen).isEmpty();
    }

    @Test
    void a_line_no_turn_takes_any_more_starts_the_next_turn_which_is_found_and_followed() {
        AgentClient client = client();
        model.add(LEADS, TurnMessage.assistant("Hello."), call("q1", "ask_user", Map.of("question", "Which city?")),
                TurnMessage.assistant("Bremen it is."));
        SessionId lead = lead();
        follow(client, lead, "Hi.");

        assertThat(client.say(lead, "Plan a trip.")).isFalse();

        Turn next = client.nextTurn(lead, Duration.ofSeconds(5)).orElseThrow();
        client.follow(next.id(), turn -> { }, seen::add);
        assertThat(client.openInterruptions(lead)).extracting(Interruption::id).containsExactly("q1");
        seen.clear();
        assertThat(answer(client, lead, InterruptionAnswer.text("q1", "Bremen"))).isEmpty();
        assertThat(seen).anyMatch(TurnEventView.Done.class::isInstance);
        assertThat(model.prompts.getLast().history()).anyMatch(message -> message.text().contains("Plan a trip."));
        assertThat(client.nextTurn(lead, Duration.ofSeconds(5))).isEmpty();
    }
}
