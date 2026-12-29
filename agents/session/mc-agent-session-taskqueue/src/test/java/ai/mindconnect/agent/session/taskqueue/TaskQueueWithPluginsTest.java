package ai.mindconnect.agent.session.taskqueue;

import static org.assertj.core.api.Assertions.assertThat;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.taskqueue.TaskQueue;
import java.util.ArrayList;
import ai.mindconnect.agent.session.domain.BackgroundModel;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.pebble.PebblePromptPlugin;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.plugin.guard.InputGuardPlugin;
import ai.mindconnect.agent.plugin.guard.OutputGuardPlugin;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.plugin.skill.SkillPlugin;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolsearch.ToolSearchPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.tool.domain.ToolExecution;
import ai.mindconnect.agent.tool.domain.ToolHook;
import ai.mindconnect.plugin.hook.BeforeOutcome;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnAdmission;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.plugin.SessionPlugin;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;
import ai.mindconnect.agent.session.port.out.GuardResolver;
import ai.mindconnect.agent.session.port.out.InputGuard;
import ai.mindconnect.agent.session.port.out.OutputGuard;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.PromptVariableProvider;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * The turn service on the task queue and the plugins put together the way a program embedding
 * the runtime would, with a model that reads from a script. Shows that the
 * two modules, which do not know each other, make one runtime through the
 * API's ports and hook points.
 */
class TaskQueueWithPluginsTest {

    /** Answers from a script and remembers what it was asked. */
    private static final class ScriptedGateway implements ModelGateway {
        private final Deque<TurnMessage> script = new ArrayDeque<>();
        private final List<LlmPrompt> requests = new CopyOnWriteArrayList<>();
        /** The request id of each call, in the order of {@code requests}: in a session, the turn's id. */
        private final List<TurnId> requestIds = new CopyOnWriteArrayList<>();
        /** Answers that come back cut off, as a cancel or the output limit leaves them. */
        private final java.util.Set<String> cutOff = java.util.concurrent.ConcurrentHashMap.newKeySet();

        @Override
        public synchronized LlmAnswer ask(ModelRequest request) {
            requests.add(request.prompt());
            requestIds.add(request.turnId());
            // Past the script's end it is the title that is asked for, after a turn the test did not follow.
            TurnMessage next = script.isEmpty() ? TurnMessage.assistant("Untitled") : script.pop();
            return new LlmAnswer(List.of(next), Usage.of(100, 10), cutOff.contains(next.text()));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }

    private static final AgentDefinition RESEARCHER = AgentDefinition.of("researcher", "small")
            .withDescription("Looks things up.")
            .withInstructions("You research.")
            .withMaxRounds(5);
    private static final AgentDefinition LEAD = AgentDefinition.of("lead", "big")
            .withDescription("Leads.")
            .withInstructions("You lead.")
            .withToolBindings(List.of(ToolBinding.of("bash"), ToolBinding.of("ask_user"), ToolBinding.deferred("read_pdf")))
            .withMaxRounds(10)
            .withSubAgents(List.of("researcher"));

    private final ScriptedGateway model = new ScriptedGateway();
    /** What a hook around the model and tool calls saw of each: which kind, and whether it went through. */
    private final List<String> calls = new CopyOnWriteArrayList<>();
    /** An approved call runs until this lets it end; open unless a test holds it. */
    private volatile java.util.concurrent.CountDownLatch approvedCallMayEnd = new java.util.concurrent.CountDownLatch(0);
    private final java.util.concurrent.CountDownLatch approvedCallRuns = new java.util.concurrent.CountDownLatch(1);
    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private SessionService sessions;
    private TurnService turns;
    private Session session;

    @BeforeEach
    void assemble_the_runtime() {
        registry.add(new Plugin() {
            @Override
            public String name() {
                return "namespace-fixed";
            }

            @Override
            public void install(PluginRegistry into) {
                into.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(new Namespace("test")));
            }
        });
        registry.add(new JacksonPlugin());
        registry.add(new SessionPlugin());
        registry.add(new PebblePromptPlugin());
        registry.add(new Plugin() {
            @Override
            public String name() {
                return "model-scripted";
            }

            @Override
            public void install(PluginRegistry into) {
                into.provide(ModelGateway.class, () -> model);
            }
        });
        registry.provide(TaskQueue.class, () -> queue);
        registry.add(new TaskQueuePlugin());
        registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(AgentResolver.of(LEAD, RESEARCHER)));
        registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(SkillResolver.of(
                SkillDefinition.of("citations", "How to cite sources.", "Cite like this."))));
        registry.contribute(SessionToolResolver.class,
                SessionToolResolver.of(ToolResolver.of(List.of(tool("bash"), tool("read_pdf")))));
        registry.add(new SkillPlugin());
        registry.add(new ToolSearchPlugin());
        registry.add(new SubAgentPlugin());
        registry.add(new PermissionPlugin());
        registry.around(SessionHook.MODEL_CALL, (call, next) -> watched("model_call " + call.purpose(),
                () -> next.apply(call)));
        registry.around(SessionHook.TOOL_CALL, (invocation, next) -> watched("tool_call " + invocation.call().toolName(),
                () -> {
                    if (invocation.answer().isPresent()) {
                        approvedCallRuns.countDown();
                        try {
                            approvedCallMayEnd.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    return next.apply(invocation);
                }));
        registry.add(new InputGuardPlugin());
        registry.add(new OutputGuardPlugin());
        registry.add(new ResponseReviewPlugin());
        registry.add(new SessionTitleGeneratorPlugin());
        registry.contribute(PermissionRuleSource.class, (user, directories) -> List.of(
                new PermissionRule("bash", PermissionEffect.ASK)));
        registry.start();
        sessions = registry.get(SessionService.class);
        turns = registry.get(TurnService.class);
        session = sessions.createSession(SessionSpec.of(UserId.of("ada"), LEAD));
    }

    @AfterEach
    void stop() {
        queue.close();
        registry.close();
    }

    @Test
    void a_turn_answers_and_the_model_was_offered_what_the_capabilities_decided() throws InterruptedException {
        model.script.add(TurnMessage.assistant("Hello."));

        Turn turn = awaitRest(turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY));

        assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turn.outcome().orElseThrow().text()).isEqualTo("Hello.");
        // read back from the finished task's state: the stored message, with its id
        assertThat(turn.outcome().orElseThrow().answer()).contains(turns.getMessages(turn.sessionId(), turn.id()).getLast());
        LlmPrompt asked = model.requests.get(0);
        assertThat(asked.instructions()).startsWith("You lead.").contains("citations: How to cite sources.");
        assertThat(asked.tools()).extracting(ToolDefinition::name).containsExactlyInAnyOrder(
                "bash", "ask_user", "skill", "tool_search", "run_agent", "run_agents", "list_agents", "send_to_agent");
        // The session's title is asked through the same hook, in the background: it may or may not be there yet.
        assertThat(calls).filteredOn(call -> !call.startsWith("model_call session-title"))
                .containsExactly("model_call turn ok");
    }

    @Test
    void a_tool_that_needs_approval_interrupts_the_turn_and_runs_once_approved() throws InterruptedException {
        model.script.add(call("c1", "bash", Map.of()));
        model.script.add(TurnMessage.assistant("Done."));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        Turn interrupted = awaitRest(turnId);
        assertThat(interrupted.status()).isEqualTo(TurnStatus.INTERRUPTED);
        Interruption interruption = interrupted.interruptions().get(0);
        assertThat(interruption.kind()).isEqualTo(Interruption.TOOL_APPROVAL);
        List<TurnEvent> heard = new CopyOnWriteArrayList<>();
        sessions.listen(session.id(), SessionRecording.ofEvents(heard::add));

        turns.submitResume(turnId, List.of(InterruptionAnswer.approve(interruption.id())));
        Turn ended = awaitRest(turnId);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(turnId)).containsExactly("ran bash");
        // That the turn goes on is told with the answer, before the tool has run and the model is asked again.
        assertThat(heard).extracting(TurnEvent::kind)
                .containsSubsequence("resumed", "tool_call_result", "asking_llm", "done");
    }

    @Test
    void a_hook_of_every_tool_call_stands_before_the_sessions_own_and_reads_whose_call_it_is() throws InterruptedException {
        List<ToolExecution> seen = new CopyOnWriteArrayList<>();
        registry.before(ToolHook.CALL, execution -> {
            seen.add(execution);
            return BeforeOutcome.stop(ToolOutput.failed("Error: not here"));
        });
        model.script.add(call("c1", "bash", Map.of()));
        model.script.add(TurnMessage.assistant("Done."));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        Turn ended = awaitRest(turnId);

        // bash asks first, at the session's hook: stopped before it, the call neither asks nor runs.
        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(turnId)).containsExactly("Error: not here");
        assertThat(calls).noneMatch(call -> call.startsWith("tool_call"));
        ToolExecution execution = seen.get(0);
        assertThat(execution.call().toolName()).isEqualTo("bash");
        assertThat(execution.binding()).isEqualTo(ToolBinding.of("bash"));
        assertThat(execution.scope().userId()).contains(UserId.of("ada"));
        assertThat(execution.scope().sessionId()).contains(session.id());
    }

    @Test
    void the_sessions_running_turn_is_the_one_that_has_not_ended() throws InterruptedException {
        model.script.add(call("c1", "bash", Map.of()));
        model.script.add(TurnMessage.assistant("Done."));
        assertThat(turns.findUnfinishedTurn(session.id())).isEmpty();

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        Turn interrupted = awaitRest(turnId);
        // A turn that waits for an answer has not ended, and one lined up behind it is not the running one.
        TurnId behind = turns.submit(TurnRequest.text(session.id(), "And then?"), TurnListener.NOBODY);
        assertThat(turns.findUnfinishedTurn(session.id())).map(Turn::id).contains(turnId);

        model.script.add(TurnMessage.assistant("Nothing."));
        turns.submitResume(turnId, List.of(InterruptionAnswer.approve(interrupted.interruptions().get(0).id())));
        awaitRest(turnId);
        awaitRest(behind);

        assertThat(turns.findUnfinishedTurn(session.id())).isEmpty();
    }

    @Test
    void a_report_still_underway_of_the_last_turn_that_ran_keeps_the_session_busy_behind_a_withdrawn_one()
            throws InterruptedException {
        model.script.add(call("c1", "bash", Map.of()));
        TurnId ran = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        Interruption interruption = awaitRest(ran).interruptions().get(0);
        TurnId withdrawn = turns.submit(TurnRequest.text(session.id(), "And then?"), TurnListener.NOBODY);
        assertThat(turns.withdrawMessage(session.id(), withdrawn.value())).isTrue();
        // The report of the turn that ran, as it stands while it hands the end on: a task no worker claims here.
        queue.submit(TaskSubmission.of("report-standing-in", Map.of()).withId("background-turn-report:" + ran.value()));

        model.script.add(TurnMessage.assistant("Done."));
        turns.submitResume(ran, List.of(InterruptionAnswer.approve(interruption.id())));
        assertThat(awaitRest(ran).status()).isEqualTo(TurnStatus.COMPLETED);

        assertThat(turns.getSessionStatus(session.id())).isEqualTo(SessionStatus.BUSY);
    }

    @Test
    void a_sub_agents_turn_names_the_turn_that_called_it() throws InterruptedException {
        model.script.add(call("c1", "run_agent", Map.of("name", "researcher", "message", "Find the capital of France.")));
        model.script.add(call("c2", "bash", Map.of()));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Capital of France?"), TurnListener.NOBODY);
        Turn interrupted = awaitRest(turnId);
        TurnId subAgent = interrupted.interruptions().get(0).turnId();

        assertThat(interrupted.parentId()).isEmpty();
        assertThat(turns.findTurn(subAgent)).flatMap(Turn::parentId).contains(turnId);
        turns.cancel(turnId);
    }

    @Test
    void a_cancelled_turn_leaves_no_call_unanswered_and_the_session_takes_the_next_turn() throws InterruptedException {
        model.script.add(call("c1", "bash", Map.of()));
        model.script.add(TurnMessage.assistant("Five."));

        TurnId cancelled = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        awaitRest(cancelled);
        turns.cancel(cancelled);

        TurnId next = turns.submit(TurnRequest.text(session.id(), "2 + 3?"), TurnListener.NOBODY);
        assertThat(awaitRest(next).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(cancelled)).singleElement().asString().contains("Cancelled by user");
        // The call asked and never ran: it has no duration.
        assertThat(turns.getMessages(session.id(), cancelled)).filteredOn(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .singleElement().satisfies(closing -> assertThat(closing.metadata()).doesNotContainKey("durationMs"));
    }

    @Test
    void a_call_a_turn_is_stopped_with_is_closed_with_how_long_it_ran_and_told_as_written()
            throws InterruptedException {
        model.script.add(call("c1", "bash", Map.of()));
        approvedCallMayEnd = new java.util.concurrent.CountDownLatch(1);
        List<TurnEvent> heard = new CopyOnWriteArrayList<>();
        sessions.listen(session.id(), SessionRecording.ofEvents(heard::add));
        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        turns.submitResume(turnId, List.of(InterruptionAnswer.approve(awaitRest(turnId).interruptions().get(0).id())));
        assertThat(approvedCallRuns.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        Thread.sleep(120);

        turns.cancel(turnId);
        approvedCallMayEnd.countDown();
        for (int i = 0; i < 500 && toolResults(turnId).isEmpty(); i++) {
            Thread.sleep(10);
        }

        TurnMessage closing = turns.getMessages(session.id(), turnId).stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT).findFirst().orElseThrow();
        assertThat(closing.failed()).isTrue();
        assertThat(closing.text()).contains("Cancelled by user");
        assertThat(closing.metadata().get("durationMs")).isInstanceOfSatisfying(Number.class,
                ran -> assertThat(ran.longValue()).isBetween(120L, 5_000L));
        // Told as every message of the turn is; the turn's end is told beside it, before or after.
        for (int i = 0; i < 500 && heard.stream().noneMatch(event -> event.is(EventType.CANCELLED)); i++) {
            Thread.sleep(10);
        }
        awaitRest(turnId);
        assertThat(heard).filteredOn(event -> event.is(EventType.CANCELLED)).hasSize(1);
        assertThat(heard).map(event -> event.as(EventType.MESSAGE_WRITTEN).map(TurnStreamEvent.MessageWritten::message))
                .contains(java.util.Optional.of(closing));
    }

    @Test
    void a_turn_submitted_while_another_waits_for_approval_leaves_that_call_to_it() throws InterruptedException {
        model.script.add(call("c1", "bash", Map.of()));
        model.script.add(TurnMessage.assistant("Done."));
        model.script.add(TurnMessage.assistant("Five."));
        TurnId waiting = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        Interruption interruption = awaitRest(waiting).interruptions().get(0);

        TurnId next = turns.submit(TurnRequest.text(session.id(), "2 + 3?"), TurnListener.NOBODY);
        Thread.sleep(100);
        turns.submitResume(waiting, List.of(InterruptionAnswer.approve(interruption.id())));

        assertThat(awaitRest(waiting).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(awaitRest(next).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(waiting)).containsExactly("ran bash");
        assertThat(toolResults(next)).isEmpty();
    }

    @Test
    void a_rejected_approval_is_an_error_the_model_reads() throws InterruptedException {
        model.script.add(call("c1", "bash", Map.of()));
        model.script.add(TurnMessage.assistant("Then not."));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        Interruption interruption = awaitRest(turnId).interruptions().get(0);
        turns.submitResume(turnId, List.of(InterruptionAnswer.reject(interruption.id(), "too risky")));
        Turn ended = awaitRest(turnId);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(turnId)).singleElement().asString().contains("did not approve", "too risky");
    }

    @Test
    void the_same_call_asked_again_after_a_rejection_is_rejected_without_asking_the_user_again()
            throws InterruptedException {
        model.script.add(call("c1", "bash", Map.of("command", "rm -rf build")));
        model.script.add(call("c2", "bash", Map.of("command", "rm -rf build")));
        model.script.add(call("c3", "bash", Map.of("command", "ls")));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Clean up"), TurnListener.NOBODY);
        Interruption first = awaitRest(turnId).interruptions().get(0);
        turns.submitResume(turnId, List.of(InterruptionAnswer.reject(first.id(), "")));
        Turn askedAgain = awaitRest(turnId);

        // Only the call with other arguments asks; the repeated one has the rejection as its result at once.
        assertThat(askedAgain.status()).isEqualTo(TurnStatus.INTERRUPTED);
        assertThat(askedAgain.interruptions()).singleElement()
                .satisfies(waiting -> assertThat(waiting.call().arguments()).containsEntry("command", "ls"));
        assertThat(toolResults(turnId)).hasSize(2).allSatisfy(result -> assertThat(result).asString()
                .contains("The user did not approve this call", "Do not request it again"));
        turns.cancel(turnId);
    }

    @Test
    void the_same_call_with_its_numbers_read_back_in_another_type_is_still_the_same_call()
            throws InterruptedException {
        // The refused call's arguments as a store reads them back (a Long), the repeat as the model wrote it.
        model.script.add(call("c1", "bash", Map.of("lines", 3L)));
        model.script.add(call("c2", "bash", Map.of("lines", 3)));
        model.script.add(TurnMessage.assistant("Then not."));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Show it"), TurnListener.NOBODY);
        Interruption first = awaitRest(turnId).interruptions().get(0);
        turns.submitResume(turnId, List.of(InterruptionAnswer.reject(first.id(), "")));

        assertThat(awaitRest(turnId).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(turnId)).hasSize(2);
    }

    @Test
    void a_question_to_the_user_interrupts_and_the_answer_is_the_tools_result() throws InterruptedException {
        model.script.add(call("c1", "ask_user", Map.of("question", "Which city?")));
        model.script.add(TurnMessage.assistant("Berlin it is."));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Weather?"), TurnListener.NOBODY);
        Interruption interruption = awaitRest(turnId).interruptions().get(0);
        assertThat(interruption.kind()).isEqualTo(Interruption.USER_INPUT);
        turns.submitResume(turnId, List.of(InterruptionAnswer.text(interruption.id(), "Berlin")));
        Turn ended = awaitRest(turnId);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(turnId)).containsExactly("Berlin");
    }

    @Test
    void instructions_are_a_template_rendered_with_what_plugins_contribute() throws InterruptedException {
        registry.contribute(PromptVariableProvider.class, (agent, in) -> Map.of("user", in.userId().value()));
        AgentDefinition greeter = AgentDefinition.of("greeter", "any")
                .withDescription("Greets.")
                .withInstructions("You talk to {{ user }}.{% if missing %} Never shown.{% endif %}")
                .withMaxRounds(5);
        model.script.add(TurnMessage.assistant("Hello."));

        awaitRest(turns.submit(TurnRequest.text(sessions.changeAgent(session.id(), greeter).id(), "Hi"), TurnListener.NOBODY));

        assertThat(model.requests.get(0).instructions()).startsWith("You talk to ada.").doesNotContain("Never shown");
    }

    @Test
    void a_listener_a_plugin_contributes_hears_sessions_it_did_not_subscribe_to() throws InterruptedException {
        List<TurnEvent> heard =
                new CopyOnWriteArrayList<>();
        registry.contribute(SessionListener.class, SessionRecording.ofEvents(heard::add));
        model.script.add(TurnMessage.assistant("Hello."));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY);
        awaitRest(turnId);

        assertThat(heard).anyMatch(event -> event.is(EventType.ASKING_LLM))
                .allMatch(event -> event.sessionId().equals(session.id()));
    }

    @Test
    void whoever_follows_a_session_hears_what_its_turns_report() throws InterruptedException {
        List<TurnEvent> heard =
                new CopyOnWriteArrayList<>();
        registry.get(SessionService.class).listen(session.id(), SessionRecording.ofEvents(heard::add));
        model.script.add(call("c1", "bash", Map.of()));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        awaitRest(turnId);

        // The one stream tells all of it: the question, the model being asked, the tool it calls, the stop to ask.
        assertThat(heard).extracting(TurnEvent::kind)
                .containsSubsequence("message", "asking_llm", "tool_call_started", "approval_requested");
        // The model was asked once: a turn that is woken and only goes on waiting does not say it is asking.
        assertThat(heard).filteredOn(event -> event.is(EventType.ASKING_LLM)).hasSize(1);
        assertThat(heard).filteredOn(event -> event.is(EventType.TOOL_CALL_STARTED)).singleElement()
                .satisfies(event -> assertThat(event.as(EventType.TOOL_CALL_STARTED).orElseThrow())
                        .isEqualTo(new TurnStreamEvent.ToolCallStarted("c1", "bash", Map.of())));
        // A turn that waits has not finished.
        assertThat(heard).noneMatch(event -> event.is(EventType.DONE) || event.is(EventType.FAILED) || event.is(EventType.CANCELLED));
        turns.cancel(turnId);
    }

    @Test
    void whoever_waits_for_a_turn_that_ended_before_is_given_it_at_once() throws Exception {
        model.script.add(TurnMessage.assistant("Hello."));
        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY);
        awaitRest(turnId);

        Turn ended = turns.awaitStandstill(turnId, java.time.Duration.ZERO);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(ended.text()).isEqualTo("Hello.");
    }

    @Test
    void whoever_reconnects_is_replayed_the_stream_after_the_number_it_names() throws InterruptedException {
        model.script.add(call("c1", "run_agent", Map.of("name", "researcher", "message", "Find the capital of France.")));
        model.script.add(TurnMessage.assistant("Paris."));
        model.script.add(TurnMessage.assistant("The capital is Paris."));
        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Capital of France?"), TurnListener.NOBODY);
        awaitRest(turnId);
        SessionEventHub events = registry.get(SessionEventHub.class);
        List<SessionEventHub.Numbered<TurnEvent>> all = new CopyOnWriteArrayList<>();
        List<SessionEventHub.Numbered<TurnEvent>> rest = new CopyOnWriteArrayList<>();

        events.replay(session.id(), 0, all::add, piece -> { });
        Thread.sleep(50);
        long seen = all.get(2).seq();
        events.replay(session.id(), seen, rest::add, piece -> { });
        Thread.sleep(50);

        // The stream also numbers what changes about its sessions, which a replay of the turns leaves out.
        assertThat(all.get(all.size() - 1).seq()).isLessThanOrEqualTo(events.lastSeq(session.id()));
        assertThat(all).last().satisfies(last -> assertThat(last.told().endsTurn()).isTrue());
        assertThat(all).extracting(SessionEventHub.Numbered::seq).isSorted();
        assertThat(rest).containsExactlyElementsOf(all.subList(3, all.size()));
        // What a sub-agent says is on the stream too, under the turn that was submitted.
        assertThat(all).filteredOn(numbered -> numbered.told().ofSubAgent()).isNotEmpty()
                .extracting(SessionEventHub.Numbered::submittedTurn).containsOnly(turnId);
    }

    @Test
    void a_sub_agent_runs_a_turn_of_its_own_and_its_answer_is_the_tools_result() throws InterruptedException {
        model.script.add(call("c1", "run_agent", Map.of("name", "researcher", "message", "Find the capital of France.")));
        model.script.add(TurnMessage.assistant("Paris."));
        model.script.add(TurnMessage.assistant("The capital is Paris."));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Capital of France?"), TurnListener.NOBODY);
        Turn ended = awaitRest(turnId);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(turnId)).containsExactly("[sub-agent session researcher-1]\n\nParis.");
        LlmPrompt subAgentCall = model.requests.get(1);
        assertThat(subAgentCall.instructions()).startsWith("You research.");
        assertThat(subAgentCall.modelSettings().model()).isEqualTo("small");
        assertThat(subAgentCall.history()).extracting(TurnMessage::text)
                .containsExactly("Find the capital of France.");
        // Its session stands under the caller's and names the call that opened it.
        Session called = sessions.findSession(turns.findTurn(model.requestIds.get(1)).orElseThrow().sessionId()).orElseThrow();
        assertThat(called.parentId()).contains(session.id());
        assertThat(called.metadata()).containsEntry(Session.PARENT_TOOL_CALL_ID, "c1");
    }

    @Test
    void send_to_agent_continues_the_sub_agents_session_and_its_new_turn_sees_the_first()
            throws InterruptedException {
        model.script.add(call("c1", "run_agent", Map.of("name", "researcher", "message", "Capital of France?",
                "session", "geo")));
        model.script.add(TurnMessage.assistant("Paris."));
        model.script.add(call("c2", "send_to_agent", Map.of("session", "geo", "message", "And of Germany?")));
        model.script.add(TurnMessage.assistant("Berlin."));
        // A name already given is not given again: the lead is pointed to send_to_agent.
        model.script.add(call("c3", "run_agent", Map.of("name", "researcher", "message", "Again?", "session", "geo")));
        model.script.add(call("c4", "send_to_agent", Map.of("session", "nobody", "message", "Hello?")));
        model.script.add(TurnMessage.assistant("Paris and Berlin."));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Two capitals?"), TurnListener.NOBODY);
        Turn ended = awaitRest(turnId);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(turnId)).containsExactly(
                "[sub-agent session geo]\n\nParis.",
                "[sub-agent session geo]\n\nBerlin.",
                "Error: you already have a sub-agent session named geo; continue it with send_to_agent, "
                        + "or give the new one another name",
                "Error: you have no sub-agent session named nobody. Yours: geo");
        // Both of the sub-agent's turns ran in one session, and the second read what the first said.
        TurnId first = model.requestIds.get(1);
        TurnId second = model.requestIds.get(3);
        assertThat(turns.findTurn(second).orElseThrow().sessionId()).isEqualTo(turns.findTurn(first).orElseThrow().sessionId());
        assertThat(model.requests.get(3).history()).extracting(TurnMessage::text)
                .containsExactly("Capital of France?", "Paris.", "And of Germany?");
        Session called = sessions.findSession(turns.findTurn(second).orElseThrow().sessionId()).orElseThrow();
        assertThat(called.metadata()).containsEntry(Session.SUB_AGENT_SESSION_NAME, "geo")
                .containsEntry(Session.PARENT_TOOL_CALL_ID, "c1");
    }

    @Test
    void a_steering_message_with_an_image_reaches_the_model_once_the_waiting_turn_goes_on() throws InterruptedException {
        model.script.add(call("c1", "bash", Map.of()));
        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it."), TurnListener.NOBODY);
        assertThat(awaitRest(turnId).status()).isEqualTo(TurnStatus.INTERRUPTED);
        ContentPart.Image chart = ContentPart.Image.of(new byte[]{1, 2, 3}, "image/png");

        assertThat(turns.steer(turnId, List.of(ContentPart.text("Mind this chart."), chart))).isEqualTo(Steering.ACCEPTED);
        model.script.add(TurnMessage.assistant("Ran it, minding the chart."));
        turns.submitResume(turnId, List.of(InterruptionAnswer.approve("c1")));

        assertThat(awaitRest(turnId).status()).isEqualTo(TurnStatus.COMPLETED);
        // The model call after the resume reads it last; a title asked afterwards does not count.
        assertThat(model.requests).anySatisfy(request -> assertThat(request.history().getLast().content())
                .containsExactly(ContentPart.text("Mind this chart."), chart));
    }

    @Test
    void a_message_for_a_sub_agent_whose_turn_runs_is_steered_into_it_and_the_call_does_not_wait()
            throws InterruptedException {
        AgentDefinition operator = AgentDefinition.of("operator", "any")
                .withDescription("Runs commands.")
                .withInstructions("You operate.")
                .withToolBindings(ToolBinding.allOf("bash"))
                .withMaxRounds(5);
        registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(AgentResolver.of(operator)));
        AgentDefinition boss = AgentDefinition.of("boss", "any")
                .withDescription("Delegates.")
                .withInstructions("You delegate.")
                .withMaxRounds(5)
                .withSubAgents(List.of("operator"));
        Session lead = sessions.changeAgent(session.id(), boss);
        // The sub-agent's session with a turn that waits for an approval: it has not ended.
        Session child = registry.get(ChildSessionFactory.class)
                .open(List.of(new AgentTask("operator", "Run it.", null, false, false)), boss, lead, "c0").get(0);
        model.script.add(call("c1", "bash", Map.of()));
        TurnId running = turns.submit(TurnRequest.text(child.id(), "Run it."), TurnListener.NOBODY);
        assertThat(awaitRest(running).status()).isEqualTo(TurnStatus.INTERRUPTED);
        model.script.add(call("c2", "send_to_agent", Map.of("session", "operator-1", "message", "Use -v.")));
        model.script.add(TurnMessage.assistant("Told it."));

        Turn ended = awaitRest(turns.submit(TurnRequest.text(lead.id(), "Tell the operator to use -v."), TurnListener.NOBODY));

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(ended.id())).containsExactly("[sub-agent session operator-1]\n\n"
                + "The message was delivered into the running turn of "
                + "sub-agent operator; its result comes with the call that started that turn.");
        assertThat(turns.getWaitingMessages(child.id())).extracting(WaitingMessage::text).containsExactly("Use -v.");
        assertThat(turns.findTurn(running).orElseThrow().status()).isEqualTo(TurnStatus.INTERRUPTED);
        turns.cancel(running);
    }

    @Test
    void a_sub_agent_as_deep_as_sub_agents_may_go_calls_nobody() {
        ChildSessionFactory childSessionFactory = registry.get(ChildSessionFactory.class);
        // The chat, and below it sub-agents' sessions one under the other.
        List<Session> chain = new ArrayList<>(List.of(session));
        for (int depth = 1; depth <= SubAgentPlugin.DEFAULT_MAX_DEPTH; depth++) {
            chain.add(sessions.createSession(new SessionSpec(UserId.of("ada"), Optional.of(chain.get(depth - 1).id()), LEAD, Map.of(), Optional.empty())));
        }
        Session deepest = chain.get(SubAgentPlugin.DEFAULT_MAX_DEPTH);
        Session above = chain.get(SubAgentPlugin.DEFAULT_MAX_DEPTH - 1);
        AgentTask task = new AgentTask("researcher", "Find the capital of France.", null, false, false);

        assertThatThrownBy(() -> childSessionFactory.open(List.of(task), LEAD, deepest, "c1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Sub-agent depth limit (5) exceeded");
        assertThat(childSessionFactory.open(List.of(task), LEAD, above, "c3").get(0).parentId()).contains(above.id());
    }

    @Test
    void several_sub_agents_run_side_by_side_and_their_answers_are_the_tools_result_together()
            throws InterruptedException {
        model.script.add(call("c1", "run_agents", Map.of("tasks", List.of(
                Map.of("name", "researcher", "message", "Capital of France?"),
                Map.of("name", "researcher", "message", "Capital of France, again?")))));
        // Both sub-agents answer the same, so it does not matter which one asks first.
        model.script.add(TurnMessage.assistant("Paris."));
        model.script.add(TurnMessage.assistant("Paris."));
        model.script.add(TurnMessage.assistant("Both say Paris."));

        Turn ended = awaitRest(turns.submit(TurnRequest.text(session.id(), "Ask twice."), TurnListener.NOBODY));

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(ended.id()))
                .containsExactly("## 1. researcher\n[sub-agent session researcher-1]\n\nParis.\n\n"
                        + "## 2. researcher\n[sub-agent session researcher-2]\n\nParis.");
        assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Both say Paris.");
    }

    @Test
    void an_approval_a_sub_agent_needs_comes_back_on_the_callers_turn() throws InterruptedException {
        registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(AgentResolver.of(
                AgentDefinition.of("operator", "any")
                        .withDescription("Runs commands.")
                        .withInstructions("You operate.")
                        .withToolBindings(ToolBinding.allOf("bash"))
                        .withMaxRounds(5))));
        AgentDefinition boss = AgentDefinition.of("boss", "any")
                .withDescription("Delegates.")
                .withInstructions("You delegate.")
                .withMaxRounds(5)
                .withSubAgents(List.of("operator"));
        model.script.add(call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.")));
        model.script.add(call("c2", "bash", Map.of()));
        model.script.add(TurnMessage.assistant("Ran."));
        model.script.add(TurnMessage.assistant("The operator ran it."));

        TurnId turnId = turns.submit(TurnRequest.text(sessions.changeAgent(session.id(), boss).id(), "Go"), TurnListener.NOBODY);
        Turn interrupted = awaitRest(turnId);
        assertThat(interrupted.status()).isEqualTo(TurnStatus.INTERRUPTED);
        Interruption interruption = interrupted.interruptions().get(0);
        assertThat(interruption.turnId()).isNotEqualTo(turnId.value());

        turns.submitResume(turnId, List.of(InterruptionAnswer.approve(interruption.id())));
        Turn ended = awaitRest(turnId);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(ended.outcome().orElseThrow().text()).isEqualTo("The operator ran it.");
    }

    @Test
    void a_session_gets_a_title_in_the_background_and_its_listeners_hear_of_it() throws InterruptedException {
        SessionRecording recording = new SessionRecording();
        List<TurnEvent> heard = recording.events;
        sessions.listen(session.id(), recording);
        model.script.add(TurnMessage.assistant("Hello."));
        model.script.add(TurnMessage.assistant("A greeting"));

        awaitRest(turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY));
        long deadline = System.currentTimeMillis() + 5_000;
        while (recording.lifecycle.stream().noneMatch(SessionLifecycleEvent.Renamed.class::isInstance)
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }

        assertThat(recording.lifecycle).filteredOn(SessionLifecycleEvent.Renamed.class::isInstance).singleElement()
                .isEqualTo(new SessionLifecycleEvent.Renamed(session.id(), "A greeting"));
        assertThat(heard).as("a title is no event of a turn").noneMatch(event -> event.turnId().isEmpty());
        assertThat(sessions.findSession(session.id()).orElseThrow().metadata()).containsEntry("title", "A greeting");
        // Asked of the session agent's own model: the assembly names none for such tasks.
        assertThat(model.requests.get(model.requests.size() - 1).modelSettings()).isEqualTo(LEAD.modelSettings());
        assertThat(heard).anyMatch(event -> event.is(EventType.ASKING_LLM));
        assertThat(heard).anyMatch(event -> event.is(EventType.DONE));
    }

    @Test
    void a_title_is_found_by_the_model_the_assembly_names_for_such_tasks() throws InterruptedException {
        registry.provide(BackgroundModel.class,
                () -> BackgroundModel.named("small"));
        model.script.add(TurnMessage.assistant("Hello."));
        model.script.add(TurnMessage.assistant("A greeting"));

        awaitRest(turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY));
        long deadline = System.currentTimeMillis() + 5_000;
        while (!sessions.findSession(session.id()).orElseThrow().metadata().containsKey("title")
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }

        assertThat(sessions.findSession(session.id()).orElseThrow().metadata()).containsEntry("title", "A greeting");
        assertThat(model.requests.get(model.requests.size() - 1).modelSettings().model()).isEqualTo("small");
    }

    @Test
    void an_input_guard_refuses_a_turn_before_it_exists() {
        registry.contribute(GuardResolver.class, new GuardResolver() {
            @Override
            public List<InputGuard> inputGuards(Session in) {
                return List.of(input -> new TurnAdmission.Refused("not here"));
            }
        });

        assertThatThrownBy(() -> turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY))
                .isInstanceOfSatisfying(TurnRefusedException.class,
                        refused -> assertThat(refused.reason()).isEqualTo("not here"));
        assertThat(model.requests).isEmpty();
    }

    @Test
    void an_output_guard_replaces_the_answer_the_session_keeps() throws InterruptedException {
        registry.contribute(GuardResolver.class, new GuardResolver() {
            @Override
            public List<OutputGuard> outputGuards(Session in) {
                return List.of((context, answer) -> answer.withText(answer.text() + " This is not investment advice."));
            }
        });
        model.script.add(TurnMessage.assistant("Buy."));

        Turn ended = awaitRest(turns.submit(TurnRequest.text(session.id(), "What now?"), TurnListener.NOBODY));

        assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Buy. This is not investment advice.");
        assertThat(turns.getMessages(ended.sessionId(), ended.id())).last().extracting(TurnMessage::text)
                .isEqualTo("Buy. This is not investment advice.");
    }

    @Test
    void reviewers_read_the_answer_one_after_the_other_and_the_session_keeps_what_they_left()
            throws InterruptedException {
        AgentDefinition advisor = AgentDefinition.of("advisor", "big")
                .withDescription("Advises.")
                .withInstructions("You advise.")
                .withMaxRounds(5)
                .withMetadata(ResponseReviewPlugin.REVIEWERS, List.of("lenient", "missing", "editor"));
        registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(AgentResolver.of(
                AgentDefinition.of("lenient", "small")
                        .withDescription("Lets things pass.")
                        .withInstructions("Pass what is fine.")
                        .withMaxRounds(1),
                AgentDefinition.of("editor", "small")
                        .withDescription("Adds the disclaimer.")
                        .withInstructions("The user asked: {{ user_message }}. The draft: {{ agent_response }}.")
                        .withMaxRounds(1))));
        model.script.add(TurnMessage.assistant("Buy."));
        model.script.add(TurnMessage.assistant("`PASS`"));
        model.script.add(TurnMessage.assistant("Buy. This is not investment advice."));
        List<TurnEvent> heard = new CopyOnWriteArrayList<>();
        sessions.listen(session.id(), SessionRecording.ofEvents(heard::add));

        Turn ended = awaitRest(turns.submit(TurnRequest.text(sessions.changeAgent(session.id(), advisor).id(), "What now?"), TurnListener.NOBODY));

        assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Buy. This is not investment advice.");
        assertThat(turns.getMessages(ended.sessionId(), ended.id())).last().extracting(TurnMessage::text)
                .isEqualTo("Buy. This is not investment advice.");
        // The reviewer reads the question and the draft in its instructions, and is asked without tools.
        LlmPrompt review = model.requests.get(2);
        assertThat(review.instructions()).startsWith("The user asked: What now?. The draft: Buy..");
        assertThat(review.tools()).isEmpty();
        assertThat(review.history().get(0).text()).contains("<agent_response>\nBuy.\n</agent_response>");
        // Whoever follows the session hears each reviewer begin and what it decided; a missing one says nothing.
        assertThat(heard).extracting(event -> event.kind() + " " + event.details())
                .filteredOn(line -> line.startsWith("review."))
                .containsExactly(
                        "review.started {reviewer=lenient}",
                        "review.finished {reviewer=lenient, verdict=PASSED}",
                        "review.started {reviewer=editor}",
                        "review.finished {reviewer=editor, verdict=MODIFIED}");
    }

    @Test
    void a_reviewer_that_blocks_replaces_the_answer_and_ends_the_review() throws InterruptedException {
        AgentDefinition advisor = AgentDefinition.of("advisor", "big")
                .withDescription("Advises.")
                .withInstructions("You advise.")
                .withMaxRounds(5)
                .withMetadata(ResponseReviewPlugin.REVIEWERS, List.of("researcher", "researcher"));
        model.script.add(TurnMessage.assistant("Buy."));
        model.script.add(TurnMessage.assistant("BLOCK: I cannot advise on that."));

        Turn ended = awaitRest(turns.submit(TurnRequest.text(sessions.changeAgent(session.id(), advisor).id(), "What now?"), TurnListener.NOBODY));

        assertThat(ended.outcome().orElseThrow().text()).isEqualTo("I cannot advise on that.");
        assertThat(model.requests.stream().filter(request -> request.modelSettings().model().equals("small")))
                .hasSize(1);
    }

    @Test
    void a_review_that_came_back_cut_off_leaves_the_answer_as_it_was() throws InterruptedException {
        AgentDefinition advisor = AgentDefinition.of("advisor", "big")
                .withDescription("Advises.")
                .withInstructions("You advise.")
                .withMaxRounds(5)
                .withMetadata(ResponseReviewPlugin.REVIEWERS, List.of("researcher"));
        model.script.add(TurnMessage.assistant("Buy."));
        model.script.add(TurnMessage.assistant("Buy. This is"));
        model.cutOff.add("Buy. This is");
        List<TurnEvent> heard = new CopyOnWriteArrayList<>();
        sessions.listen(session.id(), SessionRecording.ofEvents(heard::add));

        Turn ended = awaitRest(turns.submit(TurnRequest.text(sessions.changeAgent(session.id(), advisor).id(), "What now?"), TurnListener.NOBODY));

        assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Buy.");
        assertThat(heard).extracting(event -> event.kind() + " " + event.details())
                .contains("review.finished {reviewer=researcher, verdict=FAILED}");
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    /** Waits until the turn stands still: ended, or interrupted and waiting for an answer. */
    private Turn awaitRest(TurnId turnId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        Turn turn = turns.findTurn(turnId).orElseThrow();
        while (!turn.status().isFinal() && turn.status() != TurnStatus.INTERRUPTED
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
            turn = turns.findTurn(turnId).orElseThrow();
        }
        // A listener is told on a thread of its own, a moment after the turn stands still.
        Thread.sleep(50);
        return turn;
    }

    private List<String> toolResults(TurnId turnId) {
        return turns.getMessages(session.id(), turnId).stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .map(TurnMessage::text)
                .toList();
    }

    private static TurnMessage call(String callId, String toolName, Map<String, Object> arguments) {
        return TurnMessage.toolCalls(List.of(ToolCall.of(callId, toolName, arguments)));
    }

    private static Tool tool(String name) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "Does " + name + ".", Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok("ran " + name);
            }
        };
    }

    /** Runs the call and notes it, failed or not: the hook sees every model and tool call as it happens. */
    private <R> R watched(String what, Supplier<R> call) {
        try {
            R result = call.get();
            calls.add(what + " ok");
            return result;
        } catch (RuntimeException e) {
            calls.add(what + " failed");
            throw e;
        }
    }
}
