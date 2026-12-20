package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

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
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.schema.Schema;

/**
 * An installation on files goes on in the next runtime over the same data directory — the next
 * process of a command-line tool that runs one command per process: a turn that waits for an
 * approval or an answer is found there and finished there. Each test closes the first runtime
 * before it builds the second.
 */
@Timeout(60)
class TurnAfterRestartTest {

    /**
     * A model the test speaks for: a turn's call stays open until the test gives the answer; the
     * background calls for a title get a title at once.
     */
    private static final class ScriptedModel implements ModelGateway {
        private final BlockingQueue<LlmPrompt> prompts = new LinkedBlockingQueue<>();
        private final BlockingQueue<TurnMessage> answers = new LinkedBlockingQueue<>();

        @Override
        public LlmAnswer ask(ModelRequest request) {
            if (request.turnId().value().startsWith("session-title")) {
                return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), Usage.of(1, 1));
            }
            prompts.add(request.prompt());
            try {
                TurnMessage answer = answers.poll(10, TimeUnit.SECONDS);
                if (answer == null) {
                    throw new IllegalStateException("The test gave no answer");
                }
                return LlmAnswer.of(List.of(answer), Usage.of(10, 1));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for the test's answer", e);
            }
        }

        @Override
        public void cancel(TurnId requestId) {
        }

        /** The next request the model got, waited for. */
        LlmPrompt nextPrompt() throws InterruptedException {
            LlmPrompt prompt = prompts.poll(10, TimeUnit.SECONDS);
            if (prompt == null) {
                throw new IllegalStateException("The model was not asked");
            }
            return prompt;
        }

        void answer(TurnMessage... answer) {
            answers.addAll(List.of(answer));
        }
    }

    private static final UserId ADA = UserId.of("ada");
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Deploys.")
            .withInstructions("You operate.")
            .withTools(List.of("deploy", "ask_user"));
    private static final Pattern ENDED_AT = Pattern.compile("\"endedAt\" : \"([^\"]+)\"");

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel();
    /** The registry of the runtime built last: the test's runtimes follow one another. */
    private PluginRegistry registry;
    private final AtomicInteger deployed = new AtomicInteger();
    private final Tool deploy = Tool.of("deploy", "Deploys.", Schema.object(), arguments -> {
        deployed.incrementAndGet();
        return "deployed";
    });

    @Test
    void an_approval_a_turn_waits_for_is_given_in_the_next_runtime_before_the_time_limit_and_the_tool_runs_once()
            throws InterruptedException {
        SessionId session = turnWaitingFor(call("deploy", Map.of()));

        try (ManagementRuntime after = installation()) {
            Interruption open = onlyOpenInterruption(session);
            assertThat(open.kind()).isEqualTo(Interruption.TOOL_APPROVAL);
            model.answer(TurnMessage.assistant("Deployed."));
            Turn ended = answer(after, open, InterruptionAnswer.approve(open.id()));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Deployed.");
            assertThat(deployed).hasValue(1);
            assertThat(turns().getOpenInterruptions(session)).isEmpty();
        }
    }

    @Test
    void an_approval_a_turn_waits_for_is_rejected_in_the_next_runtime_and_the_tool_does_not_run()
            throws InterruptedException {
        SessionId session = turnWaitingFor(call("deploy", Map.of()));

        try (ManagementRuntime after = installation()) {
            Interruption open = onlyOpenInterruption(session);
            model.answer(TurnMessage.assistant("Not deployed."));
            Turn ended = answer(after, open, InterruptionAnswer.reject(open.id(), "Not today"));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Not deployed.");
            assertThat(deployed).hasValue(0);
        }
    }

    @Test
    void a_question_a_turn_puts_to_the_user_is_answered_in_the_next_runtime() throws InterruptedException {
        SessionId session = turnWaitingFor(call("ask_user", Map.of("question", "Which stage?")));

        try (ManagementRuntime after = installation()) {
            Interruption open = onlyOpenInterruption(session);
            assertThat(open.kind()).isEqualTo(Interruption.USER_INPUT);
            model.answer(TurnMessage.assistant("Staging it is."));
            Turn ended = answer(after, open, InterruptionAnswer.text(open.id(), "Staging"));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(model.prompts.stream().anyMatch(prompt -> prompt.history().getLast().text().contains("Staging")))
                    .isTrue();
        }
    }

    /**
     * A finished turn stays in the queue for an hour — long enough for whoever started it to read
     * how it ended — and is gone in the first runtime after that; its messages stay with the
     * session. The hour is passed on disk: the finished tasks' end is set back by two.
     */
    @Test
    void a_session_with_a_finished_turn_takes_a_new_one_in_the_next_runtime_and_the_old_task_is_gone_after_an_hour()
            throws InterruptedException {
        Session session;
        Turn first;
        try (ManagementRuntime before = installation()) {
            session = open(before);
            model.answer(TurnMessage.assistant("Hello."));
            first = SessionRuntimeUnderneath.of(before).turnService().run(TurnRequest.text(session.id(), "Hi."));
            assertThat(first.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turns().findTurn(first.id())).isPresent();
        }
        endedTwoHoursAgo(data.resolve("task-queue/tasks"));

        try (ManagementRuntime after = installation()) {
            SessionRuntime sessions = SessionRuntimeUnderneath.of(after);
            model.answer(TurnMessage.assistant("Hello again."));
            Turn second = sessions.turnService().run(TurnRequest.text(session.id(), "Still there?"));

            assertThat(second.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turns().findTurn(first.id())).isEmpty();
            assertThat(turns().findTurn(second.id())).isPresent();
            assertThat(taskFiles()).noneMatch(file -> file.getFileName().toString().startsWith(first.id().value()));
            assertThat(model.prompts.stream().filter(prompt -> prompt.history().getLast().text().equals("Still there?"))
                    .findFirst().orElseThrow().history()).extracting(TurnMessage::text).contains("Hi.", "Hello.");
        }
    }

    /**
     * A long time limit keeps the approval waiting for as long — the turn can be answered in any
     * later runtime — and the time limit's own task, due only then, is withdrawn once the approval
     * is given: nothing waits in the queue for a question nobody asks any more.
     */
    @Test
    void with_a_long_approval_time_limit_the_limit_task_is_withdrawn_after_the_approval() throws InterruptedException {
        Duration tenYears = Duration.ofDays(3650);
        SessionId session = turnWaitingFor(tenYears, call("deploy", Map.of()));

        try (ManagementRuntime after = installation(tenYears)) {
            Interruption open = onlyOpenInterruption(session);
            model.answer(TurnMessage.assistant("Deployed."));
            Turn ended = answer(after, open, InterruptionAnswer.approve(open.id()));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(deployed).hasValue(1);
            assertThat(taskFiles()).filteredOn(file -> file.getFileName().toString().startsWith("approval-time-limit"))
                    .singleElement().satisfies(file -> assertThat(Files.readString(file)).contains("\"CANCELLED\""));
        }
    }

    /**
     * Closing is not cancelling: the queue hands a turn that is mid model call back as queued, and
     * the next runtime runs it again from its start; the session goes on with the next turn.
     */
    @Test
    void a_turn_running_when_the_runtime_closes_runs_again_in_the_next_one() throws InterruptedException {
        Session session;
        TurnId running;
        try (ManagementRuntime before = installation()) {
            session = open(before);
            running = SessionRuntimeUnderneath.of(before).turnService().submit(TurnRequest.text(session.id(), "Deploy it."), event -> { });
            model.nextPrompt();
        }

        try (ManagementRuntime after = installation()) {
            SessionRuntime sessions = SessionRuntimeUnderneath.of(after);
            Session resumed = sessions.sessionService().findSession(session.id()).orElseThrow();
            model.answer(TurnMessage.assistant("Done."), TurnMessage.assistant("Still here."));
            Turn ended = turns().awaitStandstill(running);

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(sessions.turnService().ask(resumed.id(), "Are you there?")).isEqualTo("Still here.");
        }
    }

    /**
     * A process that dies leaves the turn RUNNING on disk with nobody running it: the next
     * runtime fails it when its queue starts, and the session goes on with the next turn. The
     * death is a copy of the data directory taken while the model call is under way.
     */
    @Test
    void a_turn_running_when_the_process_dies_has_failed_in_the_next_runtime_and_the_session_goes_on()
            throws InterruptedException {
        Path live = data.resolve("live");
        Path crashed = data.resolve("crashed");
        Session session;
        TurnId running;
        try (ManagementRuntime before = installation(live, PermissionPlugin.APPROVAL_TIME_LIMIT.defaultValue())) {
            session = open(before);
            running = SessionRuntimeUnderneath.of(before).turnService().submit(TurnRequest.text(session.id(), "Deploy it."), event -> { });
            model.nextPrompt();
            copy(live, crashed);
            model.answer(TurnMessage.assistant("Too late."));
            // Closing interrupts a model call that has not taken its answer yet: the answer would
            // stay with the model and go to the next runtime's turn.
            turns().awaitStandstill(running);
        }

        try (ManagementRuntime after = installation(crashed, PermissionPlugin.APPROVAL_TIME_LIMIT.defaultValue())) {
            SessionRuntime sessions = SessionRuntimeUnderneath.of(after);
            Session resumed = sessions.sessionService().findSession(session.id()).orElseThrow();

            assertThat(sessions.turnService().findTurn(running).orElseThrow().status()).isEqualTo(TurnStatus.FAILED);
            model.answer(TurnMessage.assistant("Hello again."));
            assertThat(sessions.turnService().ask(resumed.id(), "Are you there?")).isEqualTo("Hello again.");
        }
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    /** The turn service of the runtime built last. */
    private TurnService turns() {
        return registry.get(TurnService.class);
    }

    private ManagementRuntime installation() {
        return installation(PermissionPlugin.APPROVAL_TIME_LIMIT.defaultValue());
    }

    private ManagementRuntime installation(Duration approvalTimeLimit) {
        return installation(data, approvalTimeLimit);
    }

    private ManagementRuntime installation(Path dataDirectory, Duration approvalTimeLimit) {
        registry = new DefaultPluginRegistry();
        return new ManagementRuntimeBuilder().registry(registry).modelGateway(model).dataDirectory(dataDirectory)
                .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)
                .tool(deploy).agent(OPERATOR).permissionRule(PermissionRule.ask("deploy"))
                .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, approvalTimeLimit).build();
    }

    private static Session open(ManagementRuntime runtime) {
        return SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ADA, OPERATOR));
    }

    private SessionId turnWaitingFor(TurnMessage call) throws InterruptedException {
        return turnWaitingFor(PermissionPlugin.APPROVAL_TIME_LIMIT.defaultValue(), call);
    }

    /** A session whose turn waits for an answer to {@code call} when the runtime it ran in closes. */
    private SessionId turnWaitingFor(Duration approvalTimeLimit, TurnMessage call) throws InterruptedException {
        try (ManagementRuntime before = installation(approvalTimeLimit)) {
            Session session = open(before);
            model.answer(call);
            Turn waiting = SessionRuntimeUnderneath.of(before).turnService().run(TurnRequest.text(session.id(), "Deploy it."));
            assertThat(waiting.waitsForAnswer()).isTrue();
            assertThat(deployed).hasValue(0);
            return session.id();
        }
    }

    private Interruption onlyOpenInterruption(SessionId session) {
        List<Interruption> open = turns().getOpenInterruptions(session);
        assertThat(open).hasSize(1);
        return open.getFirst();
    }

    private static Turn answer(ManagementRuntime runtime, Interruption open, InterruptionAnswer answer) {
        return SessionRuntimeUnderneath.of(runtime).turnService().resume(open.turnId(), List.of(answer));
    }

    private static TurnMessage call(String toolName, Map<String, Object> arguments) {
        return TurnMessage.toolCalls(List.of(ToolCall.of("c1", toolName, arguments)));
    }

    private List<Path> taskFiles() {
        try (Stream<Path> files = Files.list(data.resolve("task-queue/tasks"))) {
            return files.filter(file -> file.getFileName().toString().endsWith(".json")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Sets the end of every finished task in {@code directory} back by two hours. */
    private static void endedTwoHoursAgo(Path directory) {
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.filter(each -> each.getFileName().toString().endsWith(".json")).toList()) {
                Matcher ended = ENDED_AT.matcher(Files.readString(file));
                Files.writeString(file, ended.replaceAll(match -> "\"endedAt\" : \""
                        + Instant.parse(match.group(1)).minus(Duration.ofHours(2)) + "\""));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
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
