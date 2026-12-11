package ai.mindconnect.agent.chat.ui.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import ai.mindconnect.agent.api.rest.service.ChatOpening;
import ai.mindconnect.agent.api.rest.service.SessionFileService;
import ai.mindconnect.agent.chat.ui.ChatHostLinks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.api.rest.service.SessionTurns;
import ai.mindconnect.agent.chat.service.ActiveStreams;
import ai.mindconnect.agent.chat.service.SessionOwnership;
import ai.mindconnect.agent.chat.service.SessionStreams;
import ai.mindconnect.agent.chat.ui.component.TaskCardComponent;
import ai.mindconnect.agent.chat.ui.component.ToolCallHistory;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.scope.Scope;

/**
 * The chat page draws every turn of its session the one way, on a real runtime: a turn that waits
 * for an approval is drawn on through the wait, whoever answers, with the tool that runs after the
 * answer shown running; a page rendered meanwhile shows what the stream shows; a turn nobody watched
 * begin is drawn from what is stored once a page attaches. What a call asks is drawn when it asks,
 * while the calls beside it run on and end with their own results, and stands for as long as the
 * turn service lists it: on the open page and on one rendered meanwhile. What a turn asked goes when
 * the turn is stopped, and a sub-agent in the background is drawn as its own turn stands, its
 * question too, while the chat's turn is over.
 */
@Timeout(60)
class ChatTurnDrawingTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Runs commands.")
            .withInstructions("You operate.")
            .withToolBindings(List.of(ToolBinding.of("slow"), ToolBinding.of("echo"), ToolBinding.of("hold"), ToolBinding.of("ask_user")))
            .withMaxRounds(5);
    private static final AgentDefinition HELPER = AgentDefinition.of("helper", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withToolBindings(List.of(ToolBinding.of("slow")))
            .withMaxRounds(5);
    private static final AgentDefinition LEAD = AgentDefinition.of("lead", "any")
            .withDescription("Delegates.")
            .withInstructions("You delegate.")
            .withMaxRounds(5)
            .withSubAgents(List.of("helper"));

    @TempDir
    Path dir;

    private final Deque<TurnMessage> script = new ArrayDeque<>();
    /** What the helper answers, called as a sub-agent; it is not asked before the test lets it. */
    private final Deque<TurnMessage> helperScript = new ArrayDeque<>();
    private final CountDownLatch helperMayAnswer = new CountDownLatch(1);
    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            boolean helper = request.instructions().startsWith(HELPER.instructions());
            if (helper) {
                try {
                    helperMayAnswer.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            Deque<TurnMessage> lines = helper ? helperScript : script;
            synchronized (lines) {
                return LlmAnswer.of(List.of(lines.isEmpty() ? TurnMessage.assistant("Done.") : lines.pop()),
                        Usage.of(10, 1));
            }
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };
    /** Holds the slow tool until the test lets it finish. */
    private final CountDownLatch slowMayFinish = new CountDownLatch(1);
    private final CountDownLatch slowRuns = new CountDownLatch(1);
    /** Holds the tool that runs unasked until the test lets it finish. */
    private final CountDownLatch holdMayFinish = new CountDownLatch(1);
    private final CountDownLatch holdRuns = new CountDownLatch(1);
    private PluginRegistry registry;
    private final SessionStreams sessionStreams = new SessionStreams();
    private ManagementRuntime runtime;
    private ChatUiController controller;
    /** Send, Send after this turn, Take back and Branch off while a turn runs. */
    private RunningTurnUiController turnActions;
    private SessionId chat;

    @BeforeEach
    void setUp() {
        start(new ManagementRuntimeBuilder().modelGateway(model));
    }

    private void start(ManagementRuntimeBuilder builder) {
        registry = new DefaultPluginRegistry();
        runtime = builder.registry(registry).dataDirectory(dir.resolve(java.util.UUID.randomUUID().toString()))
                .tool(Tool.of(new ToolDefinition("slow", "Takes its time.", Map.of("type", "object")), arguments -> {
                    slowRuns.countDown();
                    try {
                        slowMayFinish.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return "slow interrupted";
                    }
                    return "slow done";
                }))
                .tool(Tool.of(new ToolDefinition("echo", "Says it back.", Map.of("type", "object")),
                        arguments -> "echo " + arguments.get("say")))
                .tool(Tool.of(new ToolDefinition("hold", "Runs until it is let go.", Map.of("type", "object")), arguments -> {
                    holdRuns.countDown();
                    try {
                        holdMayFinish.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return "hold interrupted";
                    }
                    return "hold done";
                }))
                .permissionRule(PermissionRule.ask("slow"), PermissionRule.allow("echo"), PermissionRule.allow("hold"),
                        PermissionRule.allow("ask_user"))
                .agent(HELPER)
                .without(SessionTitleGeneratorPlugin.class)
                .build();
        var beans = new StaticListableBeanFactory();
        var sessionTurns = new SessionTurns(registry);
        var json = new JsonMapperFactory(List.of(new IdJsonModule())).create();
        controller = new ChatUiController(
                ai.mindconnect.agent.management.directory.WorkingDirPolicy.unrestricted(),
                sessionTurns, registry, mock(ChatOpening.class),
                runtime.in(Scope.local()).sessionManagement(), mock(ai.mindconnect.agent.tools.todo.TodoListService.class),
                json,
                mock(ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository.class),
                new ActiveStreams(), sessionStreams,
                mock(SessionFileService.class),
                beans.getBeanProvider(ChatHostLinks.class),
                mock(ai.mindconnect.llm.management.port.in.LlmConfigService.class),
                mock(ai.mindconnect.agent.tool.port.out.ToolRegistry.class),
                beans.getBeanProvider(ai.mindconnect.agent.management.directory.WorkingDirBrowser.class));
        controller.watchSessions();
        turnActions = new RunningTurnUiController(runtime.in(Scope.local()).sessionManagement(), sessionTurns, sessionStreams, json,
                controller);
        chat = runtime.in(Scope.local()).sessionManagement().createSession(SessionSpec.of(ALICE, OPERATOR)).id();
    }

    @AfterEach
    void close() {
        slowMayFinish.countDown();
        holdMayFinish.countDown();
        helperMayAnswer.countDown();
        runtime.close();
    }

    @Test
    void after_allow_once_the_tool_shows_running_with_the_typing_bubble_until_its_result_and_only_the_end_is_done()
            throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()))));
        script.add(TurnMessage.assistant("It ran."));
        Page page = attach();

        controller.chatStream(chat.value(), Map.of("message", "Run it."), ALICE);
        page.waitFor(frame -> frame.contains("interruption-c1"));
        int answeredAt = page.frames.size();
        controller.interruptionAnswered(chat.value(), "c1", true, false, null, ALICE);

        page.waitFor(frame -> frame.contains("chat-typing"), answeredAt);
        assertThat(page.since(0)).as("the card stands from the call on, as running")
                .anyMatch(frame -> frame.contains(runningCard()) && frame.contains("running"));
        assertThat(page.since(0)).as("a wait is no end").noneMatch(ChatTurnDrawingTest::isDone)
                .noneMatch(frame -> frame.contains("slow done"));

        slowMayFinish.countDown();
        page.waitFor(ChatTurnDrawingTest::isDone, answeredAt);
        List<String> after = page.since(answeredAt);
        assertThat(after).anyMatch(frame -> frame.contains(runningCard()) && frame.contains("slow done"));
        assertThat(after).anyMatch(frame -> frame.contains("It ran."));
        assertThat(after.stream().filter(ChatTurnDrawingTest::isDone)).as("one end, one done").hasSize(1);
    }

    @Test
    void an_approval_answered_elsewhere_is_drawn_on_in_the_open_chat() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()))));
        script.add(TurnMessage.assistant("It ran."));
        slowMayFinish.countDown();
        Page page = attach();

        controller.chatStream(chat.value(), Map.of("message", "Run it."), ALICE);
        page.waitFor(frame -> frame.contains("interruption-c1"));
        int answeredAt = page.frames.size();
        // As the REST API or another tab answers: not through this chat's endpoint.
        registry.get(TurnService.class).submitResume(chat, List.of(InterruptionAnswer.approve("c1"))).turns().stream().findFirst();

        page.waitFor(ChatTurnDrawingTest::isDone, answeredAt);
        List<String> after = page.since(answeredAt);
        assertThat(after).anyMatch(frame -> frame.contains("interruption-c1"));
        assertThat(after).anyMatch(frame -> frame.contains(runningCard()) && frame.contains("slow done"));
        assertThat(after).anyMatch(frame -> frame.contains("It ran."));
    }

    @Test
    void a_page_rendered_while_the_tool_runs_after_the_approval_shows_it_running_and_joins_the_turn()
            throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()))));
        script.add(TurnMessage.assistant("It ran."));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Run it."), ALICE);
        page.waitFor(frame -> frame.contains("interruption-c1"));
        int answeredAt = page.frames.size();
        controller.interruptionAnswered(chat.value(), "c1", true, false, null, ALICE);
        page.waitFor(frame -> frame.contains("chat-typing"), answeredAt);

        String reloaded = new ObjectMapper().writeValueAsString(controller.getSession(chat.value(), ALICE).getBody());

        assertThat(reloaded).contains(runningCard()).contains("slow — running").contains("chat-form--streaming")
                .doesNotContain("interruption-c1");
        assertThat(sessionStreams.catchUp(SessionOwnership.channelOf(chat)).orElseThrow().bubblePatch())
                .as("a page joining now gets the typing bubble").contains("chat-typing");
    }

    @Test
    void a_turn_that_began_with_nobody_listening_is_drawn_from_what_is_stored_once_a_page_attaches()
            throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()))));
        script.add(TurnMessage.assistant("It ran."));
        slowMayFinish.countDown();
        new SessionTurns(registry).submit(chat, List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text("Run it.")), TurnListener.NOBODY);
        eventually(() -> registry.get(TurnService.class).findUnfinishedTurn(chat)
                .filter(ai.mindconnect.agent.session.domain.Turn::waitsForAnswer).isPresent());

        Page page = attach();
        sessionStreams.pageAttached(SessionOwnership.channelOf(chat), page.emitter);

        page.waitFor(frame -> frame.contains("chat-form--streaming"));
        page.waitFor(frame -> frame.contains("\"op\":\"REPLACE\"") && frame.contains("interruption-c1"));
        assertThat(page.since(0)).as("the conversation as stored, with the call running; its question is no part of it")
                .anyMatch(frame -> frame.contains("\"op\":\"REPLACE\"") && frame.contains(runningCard())
                        && !frame.contains("interruption-c1"));
        int answeredAt = page.frames.size();
        controller.interruptionAnswered(chat.value(), "c1", true, false, null, ALICE);

        page.waitFor(ChatTurnDrawingTest::isDone, answeredAt);
        assertThat(page.since(answeredAt)).anyMatch(frame -> frame.contains(runningCard()) && frame.contains("slow done"))
                .anyMatch(frame -> frame.contains("It ran."));
    }

    /**
     * The call a turn is stopped with is closed in the store, with how long it ran, and the page
     * draws it from there: what the open page shows is what a page loaded afterwards shows.
     */
    @Test
    void a_turn_stopped_while_its_tool_runs_shows_the_cancelled_call_the_same_live_and_reloaded() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()))));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Run it."), ALICE);
        page.waitFor(frame -> frame.contains("interruption-c1"));
        controller.interruptionAnswered(chat.value(), "c1", true, false, null, ALICE);
        assertThat(slowRuns.await(10, TimeUnit.SECONDS)).isTrue();
        TimeUnit.MILLISECONDS.sleep(120);

        int stoppedAt = page.frames.size();
        assertThat(controller.cancelChat(chat.value(), ALICE).getStatusCode().value()).isEqualTo(204);

        page.waitFor(ChatTurnDrawingTest::isDone, stoppedAt);
        String notice = "turn-cancelled-" + runtime.in(Scope.local()).sessionManagement().getMessages(chat).get(0).message().turnId().value();
        assertThat(page.since(stoppedAt)).as("the turn's end says it was cancelled and takes Stop away")
                .anyMatch(frame -> frame.contains(notice) && frame.contains("The turn was cancelled.")
                        && frame.contains("\"cssClass\":\"chat-form\""));
        // Whichever is told first, the turn's end or the result that closes its call: the last list is the stored one.
        page.waitFor(frame -> frame.contains("\"op\":\"REPLACE\"") && frame.contains(notice)
                && frame.contains("Cancelled by user before the tool finished"), stoppedAt);
        java.util.regex.Pattern card = java.util.regex.Pattern.compile("✗ slow  \\((\\d+) ms\\)");
        String live = page.since(stoppedAt).stream()
                .filter(frame -> frame.contains("\"op\":\"REPLACE\"") && frame.contains(notice) && card.matcher(frame).find())
                .reduce((first, last) -> last).orElseThrow();
        String reloaded = rendered();

        java.util.regex.Matcher drawnLive = card.matcher(live);
        java.util.regex.Matcher drawnReloaded = card.matcher(reloaded);
        assertThat(drawnLive.find()).isTrue();
        assertThat(live).as("the open page has no running card left").doesNotContain(runningCard());
        assertThat(live.indexOf(notice)).as("the note stands under the card").isGreaterThan(live.indexOf("✗ slow"));
        assertThat(drawnReloaded.find()).as("the reloaded page shows the call failed, with its duration").isTrue();
        assertThat(Long.parseLong(drawnLive.group(1))).as("how long the call ran until the turn was stopped")
                .isGreaterThanOrEqualTo(120);
        assertThat(drawnReloaded.group(1)).as("the reloaded page says what the open page said")
                .isEqualTo(drawnLive.group(1));
        assertThat(reloaded).contains("Cancelled by user before the tool finished").contains(notice)
                .contains("The turn was cancelled.").doesNotContain(runningCard());
        assertThat(reloaded.indexOf(notice)).as("the note stands under the card").isGreaterThan(reloaded.indexOf("✗ slow"));
    }

    /**
     * A turn that fails while a call of it runs stops the call and closes it in the store, as a stop
     * does: the open page is drawn from there, and shows what a page loaded afterwards shows.
     */
    @Test
    void a_turn_that_fails_while_its_tool_runs_shows_the_closed_call_the_same_live_and_reloaded() throws Exception {
        // The turn dies starting its second call, as with a queue that is gone, while the first one runs.
        ((ai.mindconnect.taskqueue.local.LocalTaskQueue) registry.get(ai.mindconnect.taskqueue.TaskQueue.class))
                .addAdvisor(new ai.mindconnect.taskqueue.TaskAdvisor() {
                    @Override
                    public ai.mindconnect.taskqueue.TaskSubmission beforeSubmit(ai.mindconnect.taskqueue.TaskSubmission submission) {
                        if ("e1".equals(submission.payload().get("callId"))) {
                            throw new IllegalStateException("the queue is gone");
                        }
                        return submission;
                    }
                });
        script.add(TurnMessage.toolCalls(List.of(
                ToolCall.of("h1", "hold", Map.of()), ToolCall.of("e1", "echo", Map.of("say", "never")))));
        Page page = attach();

        controller.chatStream(chat.value(), Map.of("message", "Run both."), ALICE);

        String reason = "The turn failed before the tool finished: the queue is gone";
        java.util.regex.Pattern card = java.util.regex.Pattern.compile("✗ hold  \\((\\d+) ms\\)");
        // Whichever is told first, the turn's end or the results that close its calls: the cards say what is stored.
        page.waitFor(frame -> card.matcher(frame).find());
        page.waitFor(frame -> frame.contains("✗ echo"));
        page.waitFor(ChatTurnDrawingTest::isDone);
        String live = page.since(0).stream().filter(frame -> card.matcher(frame).find())
                .reduce((first, last) -> last).orElseThrow();
        String reloaded = rendered();

        java.util.regex.Matcher drawnLive = card.matcher(live);
        java.util.regex.Matcher drawnReloaded = card.matcher(reloaded);
        assertThat(drawnLive.find()).isTrue();
        assertThat(drawnReloaded.find()).as("the reloaded page shows the call failed, with its duration").isTrue();
        assertThat(drawnReloaded.group(1)).as("the reloaded page says what the open page said").isEqualTo(drawnLive.group(1));
        assertThat(live).contains(reason);
        assertThat(reloaded).contains(reason).contains("✗ echo").doesNotContain(runningCard());
        assertThat(page.since(0)).as("the turn's end says that it failed")
                .anyMatch(frame -> frame.contains("The turn failed:") && frame.contains("the queue is gone"));
    }

    /** Stopped while the model writes, the turn keeps what it said and ends as a done whose status is cancelled. */
    @Test
    void a_turn_stopped_while_the_answer_streams_keeps_it_and_says_it_was_cancelled() throws Exception {
        runtime.close();
        CountDownLatch streaming = new CountDownLatch(1);
        start(new ManagementRuntimeBuilder().defaultModel("fast").chatGateway((request, handler, cancellation, listener) -> {
            CountDownLatch aborted = new CountDownLatch(1);
            cancellation.registerAbort(aborted::countDown);
            handler.accept(new ai.mindconnect.llm.model.domain.LlmChatStreamChunk.TextDelta("Once upon a time"));
            streaming.countDown();
            try {
                aborted.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("connection closed");
        }));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Tell me a long story."), ALICE);
        assertThat(streaming.await(10, TimeUnit.SECONDS)).isTrue();
        page.waitFor(frame -> frame.contains("Once upon a time"));

        int stoppedAt = page.frames.size();
        controller.cancelChat(chat.value(), ALICE);

        page.waitFor(ChatTurnDrawingTest::isDone, stoppedAt);
        assertThat(page.since(stoppedAt)).as("drawn as stored, which says that the turn was cancelled")
                .anyMatch(frame -> frame.contains("The turn was cancelled.") && frame.contains("Once upon a time"));
        assertThat(runtime.in(Scope.local()).sessionManagement().getMessages(chat)).extracting(message -> message.message().text())
                .contains("Once upon a time");
    }

    @Test
    void a_turn_stopped_while_it_waits_for_an_approval_takes_the_question_away() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()))));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Run it."), ALICE);
        page.waitFor(frame -> frame.contains("interruption-c1"));

        int stoppedAt = page.frames.size();
        assertThat(controller.cancelChat(chat.value(), ALICE).getStatusCode().value()).isEqualTo(204);

        page.waitFor(ChatTurnDrawingTest::isDone, stoppedAt);
        assertThat(page.since(stoppedAt)).as("the card goes")
                .anyMatch(frame -> takesAway(frame, "interruption-c1"))
                .anyMatch(frame -> frame.contains("The turn was cancelled."));
        // Whichever is told first, the turn's end or the result that closes its call: the last list is the stored one.
        String notice = "turn-cancelled-" + runtime.in(Scope.local()).sessionManagement().getMessages(chat).get(0).message().turnId().value();
        Predicate<String> stored = frame -> frame.contains("\"op\":\"REPLACE\"") && frame.contains(notice)
                && frame.contains("Cancelled by user before the tool finished");
        page.waitFor(stored, stoppedAt);
        String live = page.since(stoppedAt).stream().filter(stored).reduce((first, last) -> last).orElseThrow();
        String reloaded = rendered();
        assertThat(live).as("the open page: the call closed, the note under it, no question")
                .doesNotContain("interruption-c1").doesNotContain(runningCard());
        assertThat(reloaded).as("a page rendered now shows the same")
                .contains("Cancelled by user before the tool finished").contains(notice)
                .doesNotContain("interruption-c1").doesNotContain(runningCard());
    }

    @Test
    void a_question_is_drawn_when_the_call_asks_while_the_call_beside_it_still_runs() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()), ToolCall.of("h1", "hold", Map.of()))));
        script.add(TurnMessage.assistant("Both ran."));
        Page page = attach();

        controller.chatStream(chat.value(), Map.of("message", "Run both."), ALICE);

        assertThat(holdRuns.await(10, TimeUnit.SECONDS)).isTrue();
        page.waitFor(frame -> frame.contains("\"op\":\"APPEND\"") && frame.contains("interruption-c1"));
        assertThat(page.since(0)).as("the call beside it has no result yet").noneMatch(frame -> frame.contains("hold done"));
        assertThat(rendered()).as("a page rendered now shows the question, and both calls running")
                .contains("interruption-c1").contains(runningCard("c1")).contains(runningCard("h1"));

        int answeredAt = page.frames.size();
        slowMayFinish.countDown();
        controller.interruptionAnswered(chat.value(), "c1", true, false, null, ALICE);
        page.waitFor(frame -> frame.contains(runningCard("c1")) && frame.contains("slow done"), answeredAt);
        assertThat(rendered()).as("answered, the question is gone from a page rendered while the other call runs on")
                .doesNotContain("interruption-c1").contains("slow done").contains(runningCard("h1"));

        holdMayFinish.countDown();
        page.waitFor(ChatTurnDrawingTest::isDone, answeredAt);
        assertThat(page.since(answeredAt)).anyMatch(frame -> frame.contains("Both ran."));
    }

    @Test
    void a_call_that_ends_shows_its_result_while_the_call_beside_it_still_asks() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(
                ToolCall.of("c1", "slow", Map.of()), ToolCall.of("e1", "echo", Map.of("say", "early")))));
        script.add(TurnMessage.assistant("Both ran."));
        slowMayFinish.countDown();
        Page page = attach();

        controller.chatStream(chat.value(), Map.of("message", "Run both."), ALICE);

        page.waitFor(frame -> frame.contains("interruption-c1"));
        page.waitFor(frame -> frame.contains("echo early") && frame.contains("-e1-summary"));
        assertThat(page.since(0)).as("the question still stands").noneMatch(ChatTurnDrawingTest::isDone)
                .noneMatch(frame -> takesAway(frame, "interruption-c1"));
        assertThat(rendered()).as("a page rendered now shows the result, the other call running and its question")
                .contains("echo early").contains(runningCard("c1")).contains("interruption-c1");

        controller.interruptionAnswered(chat.value(), "c1", true, false, null, ALICE);
        page.waitFor(ChatTurnDrawingTest::isDone);
    }

    @Test
    void of_two_questions_the_one_answered_goes_and_the_other_stays_on_the_open_page_and_a_rendered_one()
            throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()), ToolCall.of("c2", "slow", Map.of()))));
        script.add(TurnMessage.assistant("Both ran."));
        slowMayFinish.countDown();
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Run both."), ALICE);
        page.waitFor(frame -> frame.contains("\"op\":\"APPEND\"") && frame.contains("interruption-c1"));
        page.waitFor(frame -> frame.contains("\"op\":\"APPEND\"") && frame.contains("interruption-c2"));
        assertThat(rendered()).contains("interruption-c1").contains("interruption-c2");

        int answeredAt = page.frames.size();
        controller.interruptionAnswered(chat.value(), "c1", true, false, null, ALICE);

        page.waitFor(frame -> takesAway(frame, "interruption-c1"), answeredAt);
        page.waitFor(frame -> frame.contains(runningCard("c1")) && frame.contains("slow done"), answeredAt);
        assertThat(page.since(answeredAt)).as("the other question stands on the open page")
                .noneMatch(frame -> takesAway(frame, "interruption-c2"))
                .noneMatch(ChatTurnDrawingTest::isDone);
        assertThat(rendered()).as("and on a page rendered now").contains("interruption-c2").doesNotContain("interruption-c1");

        controller.interruptionAnswered(chat.value(), "c2", true, false, null, ALICE);
        page.waitFor(ChatTurnDrawingTest::isDone, answeredAt);
        assertThat(rendered()).doesNotContain("interruption-c2");
    }

    @Test
    void a_question_answered_twice_keeps_the_first_answer_and_its_card_goes_once() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()))));
        script.add(TurnMessage.assistant("It ran."));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Run it."), ALICE);
        page.waitFor(frame -> frame.contains("interruption-c1"));
        registry.get(TurnService.class).submitResume(chat, List.of(InterruptionAnswer.approve("c1")));

        controller.interruptionAnswered(chat.value(), "c1", false, false, null, ALICE);

        page.waitFor(frame -> takesAway(frame, "interruption-c1"));
        assertThat(page.since(0)).filteredOn(frame -> takesAway(frame, "interruption-c1")).hasSize(1);
        assertThat(slowRuns.await(10, TimeUnit.SECONDS)).as("the first answer counted").isTrue();
    }

    /**
     * A decision is no answer to a question in words: it is not taken, the question stays open and
     * its card stays on the page.
     */
    @Test
    void an_answer_that_is_not_taken_takes_nothing_off_the_page_while_its_question_is_open() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("q1", "ask_user", Map.of("question", "Which stage?")))));
        script.add(TurnMessage.assistant("Staging it is."));
        attach();
        controller.chatStream(chat.value(), Map.of("message", "Deploy."), ALICE);
        eventually(() -> !registry.get(TurnService.class).getOpenInterruptions(chat).isEmpty());

        String decided = new ObjectMapper().writeValueAsString(
                controller.interruptionAnswered(chat.value(), "q1", true, false, null, ALICE).getBody());
        String wordless = new ObjectMapper().writeValueAsString(
                controller.interruptionAnswered(chat.value(), "q1", null, null, Map.of("text", "  "), ALICE).getBody());

        assertThat(registry.get(TurnService.class).getOpenInterruptions(chat)).as("neither answers a question in words")
                .extracting(ai.mindconnect.agent.loop.domain.Interruption::id).containsExactly("q1");
        assertThat(decided).doesNotContain("REMOVE");
        assertThat(wordless).doesNotContain("REMOVE");
        assertThat(rendered()).contains("interruption-q1");
    }

    @Test
    void a_question_to_the_user_has_a_card_with_its_text_live_and_reloaded_and_the_reply_is_the_calls_result()
            throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("q1", "ask_user", Map.of("question", "Which stage?")))));
        script.add(TurnMessage.assistant("Staging it is."));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Deploy."), ALICE);

        page.waitFor(frame -> frame.contains("\"op\":\"APPEND\"") && frame.contains("interruption-q1")
                && frame.contains("Which stage?") && frame.contains("interruption-reply-q1"));
        assertThat(rendered()).as("a page rendered now shows the same card, and the call as running while it asks")
                .contains("interruption-q1").contains("Which stage?").contains("interruption-reply-q1")
                .contains(runningCard("q1"));

        int answeredAt = page.frames.size();
        controller.interruptionAnswered(chat.value(), "q1", null, null, Map.of("text", "On staging"), ALICE);

        page.waitFor(frame -> takesAway(frame, "interruption-q1"), answeredAt);
        page.waitFor(frame -> frame.contains(runningCard("q1")) && frame.contains("On staging"), answeredAt);
        page.waitFor(ChatTurnDrawingTest::isDone, answeredAt);
        assertThat(rendered()).as("a page rendered now shows the answer as the call's result, and no card")
                .contains("On staging").contains("Staging it is.").doesNotContain(runningCard("q1"))
                .doesNotContain("interruption-q1");
    }

    @Test
    void a_question_told_at_every_standstill_is_one_card_and_its_answer_leaves_none() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()), ToolCall.of("h1", "hold", Map.of()))));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Run both."), ALICE);
        page.waitFor(frame -> frame.contains("\"op\":\"APPEND\"") && frame.contains("interruption-c1"));
        holdMayFinish.countDown();
        eventually(() -> registry.get(TurnService.class).findUnfinishedTurn(chat)
                .filter(ai.mindconnect.agent.session.domain.Turn::waitsForAnswer).isPresent());

        int answeredAt = page.frames.size();
        slowMayFinish.countDown();
        controller.interruptionAnswered(chat.value(), "c1", true, false, null, ALICE);
        page.waitFor(ChatTurnDrawingTest::isDone, answeredAt);

        assertThat(page.since(0)).as("one card comes").filteredOn(frame -> frame.contains("\"op\":\"APPEND\"")
                && frame.contains("interruption-c1")).hasSize(1);
        assertThat(page.since(0)).as("and goes once").filteredOn(frame -> frame.contains("\"op\":\"REMOVE\"")
                && frame.contains("interruption-c1")).hasSize(1);
    }

    @Test
    void a_second_page_is_sent_the_open_cards_and_a_redrawn_conversation_leaves_them_alone() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()))));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Run it."), ALICE);
        page.waitFor(frame -> frame.contains("interruption-c1"));
        int secondAt = page.frames.size();

        Page second = attach();
        sessionStreams.pageAttached(SessionOwnership.channelOf(chat), second.emitter);
        second.waitFor(frame -> frame.contains("\"op\":\"REPLACE\"") && frame.contains("interruption-c1"));

        controller.interruptionAnswered(chat.value(), "c1", true, false, null, ALICE);
        page.waitFor(frame -> takesAway(frame, "interruption-c1"), secondAt);
        assertThat(page.since(secondAt)).as("the first page's card is touched by its answer only")
                .filteredOn(frame -> frame.contains("interruption-c1")).hasSize(1);
        slowMayFinish.countDown();
        page.waitFor(ChatTurnDrawingTest::isDone, secondAt);
    }

    @Test
    void the_second_question_of_a_call_keeps_its_card_after_the_answer_to_the_first() throws Exception {
        runtime.close();
        start(new ManagementRuntimeBuilder().modelGateway(model).permissionRule(PermissionRule.ask("ask_user")));
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("q1", "ask_user", Map.of("question", "Which stage?")))));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Deploy."), ALICE);
        page.waitFor(frame -> frame.contains("Approval required"));
        String approval = cardOf(page, "Approval required");

        String answered = new ObjectMapper().writeValueAsString(
                controller.interruptionAnswered(chat.value(), "q1", true, false, null, ALICE).getBody());
        page.waitFor(frame -> frame.contains("The agent asks:"));
        String question = cardOf(page, "The agent asks:");

        assertThat(answered).as("the stream draws; the answer's own response, which may arrive late, does not")
                .contains("\"patches\":[]");
        assertThat(question).as("a card belongs to one question").isNotEqualTo(approval);
        assertThat(page.since(0)).anyMatch(frame -> takesAway(frame, "\"" + approval + "\""))
                .noneMatch(frame -> frame.contains("\"op\":\"REMOVE\"") && frame.contains("\"" + question + "\""));
        assertThat(rendered()).contains("\"" + question + "\"").doesNotContain("\"" + approval + "\"");
    }

    @Test
    void a_question_answered_elsewhere_takes_its_card_off_the_open_page() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("q1", "ask_user", Map.of("question", "Which stage?")))));
        script.add(TurnMessage.assistant("Staging it is."));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Deploy."), ALICE);
        page.waitFor(frame -> frame.contains("interruption-q1"));

        int answeredAt = page.frames.size();
        registry.get(TurnService.class).submitResume(chat, List.of(InterruptionAnswer.text("q1", "On staging")));

        page.waitFor(frame -> takesAway(frame, "interruption-q1"), answeredAt);
        page.waitFor(frame -> frame.contains(runningCard("q1")) && frame.contains("On staging"), answeredAt);
        page.waitFor(ChatTurnDrawingTest::isDone, answeredAt);
    }

    @Test
    void an_approval_nobody_answered_in_time_says_so_on_the_calls_card_live_and_reloaded() throws Exception {
        runtime.close();
        start(new ManagementRuntimeBuilder().modelGateway(model)
                .setting(ai.mindconnect.agent.plugin.permission.PermissionPlugin.APPROVAL_TIME_LIMIT,
                        java.time.Duration.ofMillis(300)));
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()))));
        script.add(TurnMessage.assistant("Nobody said yes."));
        Page page = attach();

        controller.chatStream(chat.value(), Map.of("message", "Run it."), ALICE);
        page.waitFor(frame -> frame.contains("interruption-c1"));
        page.waitFor(ChatTurnDrawingTest::isDone);

        String timedOut = TaskCardComponent.failedToolHeader("slow", 0, "", true);
        assertThat(page.since(0)).as("the question goes, and the call's card says why it did not run")
                .anyMatch(frame -> takesAway(frame, "interruption-c1"))
                .anyMatch(frame -> frame.contains(runningCard("c1")) && frame.contains(timedOut));
        assertThat(rendered()).as("a page rendered now says the same").contains(timedOut)
                .doesNotContain("(not approved)").doesNotContain("interruption-c1");
    }

    @Test
    void a_sub_agent_in_the_background_is_drawn_running_until_its_own_turn_ends_and_asks_while_the_chat_is_idle()
            throws Exception {
        chat = runtime.in(Scope.local()).sessionManagement().createSession(SessionSpec.of(ALICE, LEAD)).id();
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("r1", "run_agent",
                Map.of("name", "helper", "message", "Run it.", "background", true)))));
        script.add(TurnMessage.assistant("Started it."));
        helperScript.add(TurnMessage.toolCalls(List.of(ToolCall.of("h1", "slow", Map.of()))));
        helperScript.add(TurnMessage.assistant("It ran."));
        slowMayFinish.countDown();
        Page page = attach();

        controller.chatStream(chat.value(), Map.of("message", "Have it run."), ALICE);
        page.waitFor(ChatTurnDrawingTest::isDone);
        int idleAt = page.frames.size();

        assertThat(page.since(0)).as("the end of the chat's turn draws the sub-agent as it stands: at work")
                .anyMatch(frame -> frame.contains("Started it.") && frame.contains(TaskCardComponent.runningSubAgentHeader("helper")))
                .noneMatch(frame -> frame.contains(TaskCardComponent.failedSubAgentHeader("helper")));
        assertThat(rendered()).as("and so does a page rendered now")
                .contains(TaskCardComponent.runningSubAgentHeader("helper"))
                .doesNotContain(TaskCardComponent.failedSubAgentHeader("helper"));

        helperMayAnswer.countDown();
        page.waitFor(frame -> frame.contains("\"op\":\"APPEND\"") && frame.contains("interruption-h1"), idleAt);
        assertThat(page.since(idleAt)).as("no turn of the chat began for it").noneMatch(frame -> frame.contains("chat-form--streaming"));
        assertThat(rendered()).as("a page rendered now shows the same card").contains("interruption-h1");

        controller.interruptionAnswered(chat.value(), "h1", true, false, null, ALICE);

        // The sub-agent's turn ends, and its report starts a turn of the chat, which ends too.
        eventually(() -> registry.get(TurnService.class).getSessionStatus(chat)
                == ai.mindconnect.agent.session.domain.SessionStatus.IDLE);
        assertThat(rendered()).contains(TaskCardComponent.historicSubAgentHeader("helper"))
                .doesNotContain(TaskCardComponent.runningSubAgentHeader("helper")).doesNotContain("interruption-h1");
    }

    @Test
    void two_calls_of_one_tool_are_two_cards_each_finished_by_its_own_result() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(
                ToolCall.of("e1", "echo", Map.of("say", "one")), ToolCall.of("e2", "echo", Map.of("say", "two")))));
        script.add(TurnMessage.assistant("Both said."));
        Page page = attach();

        controller.chatStream(chat.value(), Map.of("message", "Echo twice."), ALICE);

        page.waitFor(ChatTurnDrawingTest::isDone);
        List<String> frames = page.since(0);
        assertThat(frames.stream().filter(frame -> frame.contains("echo — running")).count()).isEqualTo(2);
        assertThat(frames).anyMatch(frame -> frame.contains("echo one") && frame.contains("-e1-summary"))
                .anyMatch(frame -> frame.contains("echo two") && frame.contains("-e2-summary"));
    }

    @Test
    void a_message_sent_while_a_turn_runs_is_drawn_as_the_next_turn_after_the_first_ended() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "slow", Map.of()))));
        script.add(TurnMessage.assistant("First answer."));
        script.add(TurnMessage.assistant("Second answer."));
        Page page = attach();

        controller.chatStream(chat.value(), Map.of("message", "First question."), ALICE);
        page.waitFor(frame -> frame.contains("interruption-c1"));
        turnActions.queue(chat.value(), Map.of("message", "Second question."), ALICE);
        controller.interruptionAnswered(chat.value(), "c1", true, false, null, ALICE);
        slowMayFinish.countDown();

        eventually(() -> page.since(0).stream().filter(ChatTurnDrawingTest::isDone).count() == 2);
        List<String> frames = page.since(0);
        int firstDone = frames.indexOf("done|");
        assertThat(indexOf(page, "First answer.")).isBetween(0, firstDone);
        assertThat(indexOf(page, "After this turn: Second question.")).as("it waits meanwhile, above the composer")
                .isBetween(0, firstDone);
        int drawn = -1;
        for (int i = 0; i < frames.size() && drawn < 0; i++) {
            if (frames.get(i).contains("Second question.") && !frames.get(i).contains("After this turn")) drawn = i;
        }
        assertThat(drawn).as("the second turn is drawn once the first ended").isGreaterThan(firstDone);
        assertThat(frames.subList(firstDone, frames.size())).anyMatch(frame -> frame.contains("Second answer."));
    }

    @Test
    void a_message_sent_into_the_running_turn_waits_for_the_next_step_then_is_drawn_as_sent_during_the_turn()
            throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("h1", "hold", Map.of()))));
        script.add(TurnMessage.assistant("Shorter it is."));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Write it up."), ALICE);
        assertThat(holdRuns.await(10, TimeUnit.SECONDS)).isTrue();

        turnActions.steer(chat.value(), Map.of("message", "Shorter, please."), ALICE);
        page.waitFor(frame -> frame.contains("Waiting for the next step: Shorter, please."));
        assertThat(rendered()).as("a page rendered meanwhile lists it too")
                .contains("Waiting for the next step: Shorter, please.");
        int steeredAt = page.frames.size();
        holdMayFinish.countDown();

        page.waitFor(frame -> frame.contains("Shorter, please.") && frame.contains("sent during the turn"), steeredAt);
        eventually(() -> page.since(0).stream().anyMatch(ChatTurnDrawingTest::isDone));
        assertThat(page.since(0).stream().filter(ChatTurnDrawingTest::isDone)).as("it went into the one turn").hasSize(1);
        assertThat(registry.get(TurnService.class).getWaitingMessages(chat)).isEmpty();
        assertThat(rendered()).contains("sent during the turn").doesNotContain("Waiting for the next step");
    }

    @Test
    void a_message_sent_into_a_turn_that_has_ended_is_the_next_turn() throws Exception {
        Page page = attach();

        turnActions.steer(chat.value(), Map.of("message", "Anyone there?"), ALICE);

        eventually(() -> page.since(0).stream().anyMatch(ChatTurnDrawingTest::isDone));
        assertThat(page.since(0)).anyMatch(frame -> frame.contains("Anyone there?"))
                .noneMatch(frame -> frame.contains("sent during the turn"));
        assertThat(rendered()).contains("Anyone there?", "Done.");
    }

    @Test
    void a_message_sent_for_after_the_turn_waits_until_it_is_taken_back() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("h1", "hold", Map.of()))));
        script.add(TurnMessage.assistant("Written up."));
        Page page = attach();
        controller.chatStream(chat.value(), Map.of("message", "Write it up."), ALICE);
        assertThat(holdRuns.await(10, TimeUnit.SECONDS)).isTrue();

        turnActions.queue(chat.value(), Map.of("message", "Then mail it."), ALICE);
        page.waitFor(frame -> frame.contains("After this turn: Then mail it."));
        String waiting = registry.get(TurnService.class).getWaitingMessages(chat).getFirst().id();
        int queuedAt = page.frames.size();
        turnActions.withdrawMessage(chat.value(), waiting, ALICE);

        page.waitFor(frame -> frame.contains("-waiting") && !frame.contains("Then mail it."), queuedAt);
        holdMayFinish.countDown();
        eventually(() -> page.since(0).stream().anyMatch(ChatTurnDrawingTest::isDone));
        assertThat(registry.get(TurnService.class).awaitIdle(chat)).isNotNull();
        assertThat(page.since(0).stream().filter(ChatTurnDrawingTest::isDone)).as("no turn of its own").hasSize(1);
        assertThat(rendered()).contains("Written up.").doesNotContain("Then mail it.");
    }

    @Test
    void branching_off_a_running_chat_opens_its_child_listed_under_it_while_the_turn_runs_on() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("h1", "hold", Map.of()))));
        controller.chatStream(chat.value(), Map.of("message", "Write it up."), ALICE);
        assertThat(holdRuns.await(10, TimeUnit.SECONDS)).isTrue();

        var page = turnActions.branchOff(chat.value(), ALICE).getBody();

        var children = runtime.in(Scope.local()).sessionManagement().getChildSessions(chat);
        assertThat(children).hasSize(1);
        SessionId child = children.getFirst().id();
        String json = new ObjectMapper().writeValueAsString(page);
        assertThat(json).contains("\"/chat/sessions/" + child.value() + "\"", "↳ ");
        assertThat(runtime.in(Scope.local()).sessionManagement().getMessages(child)).extracting(message -> message.message().text())
                .contains("Write it up.");
        assertThat(registry.get(TurnService.class).findUnfinishedTurn(chat)).as("the turn runs on here").isPresent();
        assertThat(registry.get(TurnService.class).findUnfinishedTurn(child)).isEmpty();
    }

    /** The node of the slow call's card, named after the turn that made the call. */
    private String runningCard() {
        return runningCard("c1");
    }

    /** The node of a call's card while it runs. */
    private String runningCard(String callId) {
        return runtime.in(Scope.local()).sessionManagement().getMessages(chat).stream()
                .map(ai.mindconnect.agent.management.domain.ManagedMessage::message)
                .filter(message -> message.type() == TurnMessage.Type.TOOL_CALL)
                .findFirst()
                .map(call -> ToolCallHistory.runningCallNodeId(call.turnId(), callId))
                .orElse("no call yet");
    }

    /** The chat's page as a browser loads it now. */
    private String rendered() throws IOException {
        return new ObjectMapper().writeValueAsString(controller.getSession(chat.value(), ALICE).getBody());
    }

    private static int indexOf(Page page, String text) {
        List<String> frames = page.since(0);
        for (int i = 0; i < frames.size(); i++) {
            if (frames.get(i).contains(text)) return i;
        }
        return -1;
    }

    /** Whether the frame takes the card away. */
    private static boolean takesAway(String frame, String card) {
        return frame.contains("\"op\":\"REMOVE\"") && frame.contains(card);
    }

    /** The id of the card that came with this text. */
    private static String cardOf(Page page, String text) {
        String frame = page.since(0).stream().filter(sent -> sent.contains(text)).findFirst().orElseThrow();
        var id = java.util.regex.Pattern.compile("\"id\":\"(interruption-q1[^\"]*)\"").matcher(frame);
        assertThat(id.find()).isTrue();
        return id.group(1);
    }

    private static boolean isDone(String frame) {
        return frame.startsWith("done|");
    }

    /** A page listening to the chat's stream, as the browser's does. */
    private Page attach() {
        Page page = new Page();
        sessionStreams.bus(SessionOwnership.channelOf(chat)).attach(page.emitter, 0);
        return page;
    }

    /** What reached a page, one frame per event: its name, a bar, its data. */
    private static final class Page {
        final List<String> frames = new CopyOnWriteArrayList<>();
        final SseEmitter emitter = new SseEmitter(0L) {
            @Override
            public void send(SseEventBuilder builder) throws IOException {
                // Spring splits one event into its id/event/data parts; joined they are the frame.
                StringBuilder frame = new StringBuilder();
                for (var part : builder.build()) {
                    frame.append(part.getData());
                }
                java.util.regex.Matcher name = java.util.regex.Pattern.compile("(?m)^event:(.*)$").matcher(frame);
                java.util.regex.Matcher data = java.util.regex.Pattern.compile("(?s)data:(.*)").matcher(frame);
                frames.add((name.find() ? name.group(1).strip() : "") + "|" + (data.find() ? data.group(1).strip() : ""));
            }
        };

        void waitFor(Predicate<String> frame) throws InterruptedException {
            waitFor(frame, 0);
        }

        void waitFor(Predicate<String> frame, int from) throws InterruptedException {
            for (int i = 0; i < 500; i++) {
                if (since(from).stream().anyMatch(frame)) return;
                Thread.sleep(20);
            }
            throw new AssertionError("No such frame among " + since(from));
        }

        List<String> since(int from) {
            List<String> all = List.copyOf(frames);
            return all.subList(Math.min(from, all.size()), all.size());
        }
    }

    private static void eventually(java.util.function.BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 500 && !condition.getAsBoolean(); i++) {
            TimeUnit.MILLISECONDS.sleep(20);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
