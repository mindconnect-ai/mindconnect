package ai.mindconnect.agent.session.taskqueue;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.taskqueue.TaskQueue;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.concurrent.Callable;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.pebble.PebblePromptPlugin;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.plugin.SessionPlugin;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * Two namespaces that hold a session of the same id. The namespace is not
 * on the session; it is whatever is current where the caller stands, and it
 * has to arrive on the workers that run the turn — through tool calls and
 * sub-agents — or one tenant reads the other's conversation.
 */
class NamespaceIsolationTest {

    private static final SessionId SAME_ID = SessionId.of("s1");
    private static final AgentDefinition RESEARCHER = AgentDefinition.of("researcher", "any")
            .withDescription("Looks things up.")
            .withInstructions("You research.")
            .withMaxRounds(5);
    private static final AgentDefinition LEAD = AgentDefinition.of("lead", "any")
            .withDescription("Leads.")
            .withInstructions("You lead.")
            .withMaxRounds(5)
            .withSubAgents(List.of("researcher"));

    private final Deque<TurnMessage> script = new ArrayDeque<>();
    private final List<LlmPrompt> requests = new CopyOnWriteArrayList<>();
    /** The organisation in the scope of each model call, in order. */
    private final List<String> organisations = new CopyOnWriteArrayList<>();
    /** While set, the model does not answer until the turn is told to stop: the turn keeps running. */
    private volatile boolean holdUntilCancelled;
    private final ScopeSupplier namespaces = new ThreadBoundScope();
    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private TurnService turns;

    @BeforeEach
    void assemble_a_runtime_for_several_namespaces() {
        registry.install(provides(into -> {
            into.provide(ScopeSupplier.class, () -> namespaces);
            into.provide(ModelGateway.class, () -> new ModelGateway() {
                @Override
                public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                                  BooleanSupplier cancelRequested) {
                    requests.add(request);
                    organisations.add(namespaces.get().attribute("organisation").orElse("none"));
                    long deadline = System.currentTimeMillis() + 5_000;
                    while (holdUntilCancelled && !cancelRequested.getAsBoolean() && System.currentTimeMillis() < deadline) {
                        Thread.onSpinWait();
                    }
                    return LlmAnswer.of(List.of(script.pop()), Usage.of(10, 1));
                }

                @Override
                public void cancel(TurnId requestId) {
                }
            });
            into.contribute(SessionAgentResolver.class, SessionAgentResolver.of(AgentResolver.of(LEAD, RESEARCHER)));
        }));
        registry.install(new JacksonPlugin());
        registry.install(new SessionPlugin());
        registry.install(new PebblePromptPlugin());
        registry.provide(TaskQueue.class, () -> queue);
        registry.install(new TaskQueuePlugin());
        registry.install(new SubAgentPlugin());
        registry.install(new PermissionPlugin());
        registry.start();
        registry.startWork();
        turns = registry.get(TurnService.class);
        for (String namespace : List.of("a", "b")) {
            in(namespace, () -> {
                registry.get(SessionStore.class).insert(new Session(SAME_ID, UserId.of("ada"), Optional.empty(), LEAD,
                        Map.of(), Instant.EPOCH));
                return null;
            });
        }
    }

    @AfterEach
    void stop() {
        queue.close();
        registry.close();
    }

    @Test
    void a_turn_with_a_sub_agent_stays_in_the_namespace_it_was_submitted_in() {
        List<TurnEvent> heardInA = new CopyOnWriteArrayList<>();
        in("a", () -> registry.get(SessionService.class).listen(SAME_ID, SessionRecording.ofEvents(heardInA::add)));
        script.add(TurnMessage.toolCalls(List.of(
                ToolCall.of("c1", "run_agent", Map.of("name", "researcher", "message", "Find it.")))));
        script.add(TurnMessage.assistant("Found."));
        script.add(TurnMessage.assistant("Answer for A."));
        script.add(TurnMessage.assistant("Answer for B."));

        Turn inA = in("a", () -> awaitEnd(turns.submit(TurnRequest.text(SAME_ID, "Question of A"), TurnListener.NOBODY)));
        int eventsOfA = heardInA.size();
        Turn inB = in("b", () -> awaitEnd(turns.submit(TurnRequest.text(SAME_ID, "Question of B"), TurnListener.NOBODY)));

        assertThat(inA.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(inB.status()).isEqualTo(TurnStatus.COMPLETED);
        // What the model was sent for B is B's conversation alone, though A's session has the same id.
        assertThat(requests.getLast().history()).extracting(TurnMessage::text).containsExactly("Question of B");
        assertThat(in("a", () -> conversation())).contains("Question of A", "[sub-agent session researcher-1]\n\nFound.", "Answer for A.")
                .doesNotContain("Question of B", "Answer for B.");
        assertThat(in("b", () -> conversation())).containsExactly("Question of B", "Answer for B.");
        assertThat(eventsOfA).isPositive();
        assertThat(heardInA).as("a listener in A hears nothing of B's session of the same id").hasSize(eventsOfA);
    }

    @Test
    void a_turn_its_tool_call_and_its_sub_agent_act_in_the_whole_scope_it_was_submitted_in() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(
                ToolCall.of("c1", "run_agent", Map.of("name", "researcher", "message", "Find it.")))));
        script.add(TurnMessage.assistant("Found."));
        script.add(TurnMessage.assistant("Answer."));
        Scope submitted = Scope.of(new Namespace("a"), UserId.of("ada")).withAttribute("organisation", "acme");

        Turn turn = namespaces.callIn(submitted, () -> awaitEnd(turns.submit(TurnRequest.text(SAME_ID, "Question"), TurnListener.NOBODY)));

        assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
        // The lead's call, the sub-agent's — submitted by the tool call — and the lead's answer.
        assertThat(organisations).containsExactly("acme", "acme", "acme");
    }

    @Test
    void a_turn_does_not_exist_for_another_namespace() {
        script.add(TurnMessage.assistant("Answer for A."));
        Turn inA = in("a", () -> awaitEnd(turns.submit(TurnRequest.text(SAME_ID, "Question of A"), TurnListener.NOBODY)));

        assertThat(in("b", () -> turns.findTurn(inA.id()))).isEmpty();
        assertThat(in("b", () -> turns.getMessages(inA.sessionId(), inA.id()))).isEmpty();
        assertThat(in("a", () -> turns.findTurn(inA.id()))).isPresent();
    }

    @Test
    void a_turn_cannot_be_cancelled_from_another_namespace() throws Exception {
        holdUntilCancelled = true;
        script.add(TurnMessage.assistant("Answer for A."));
        TurnId running = in("a", () -> turns.submit(TurnRequest.text(SAME_ID, "Question of A"), TurnListener.NOBODY));
        awaitModelAsked();

        in("b", () -> {
            turns.cancel(running);
            return null;
        });

        Thread.sleep(100);
        assertThat(queue.get(running.value()).orElseThrow().cancelRequested()).isFalse();
        assertThat(queue.get("turn-close-" + running.value())).as("no closing task for a foreign turn").isEmpty();
        assertThat(queue.children(running.value())).isEmpty();
        assertThat(in("a", () -> turns.findTurn(running)).orElseThrow().status()).isEqualTo(TurnStatus.RUNNING);

        in("a", () -> {
            turns.cancel(running);
            return null;
        });

        assertThat(in("a", () -> awaitEnd(running)).status()).isEqualTo(TurnStatus.CANCELLED);
    }

    @Test
    void without_a_namespace_nothing_is_submitted() {
        assertThatThrownBy(() -> turns.submit(TurnRequest.text(SAME_ID, "Question of nobody"), TurnListener.NOBODY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("namespace");
        assertThat(requests).isEmpty();
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private <T> T in(String namespace, Supplier<T> body) {
        try {
            return namespaces.callIn(Scope.of(new Namespace(namespace)), body::get);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The scope of the thread, as a server binds it: for the length of a
     * request by whoever receives it, and by the task queue's workers for the
     * length of a task. A thread nobody bound has none and is told so.
     */
    private static final class ThreadBoundScope implements ScopeSupplier {

        private final ThreadLocal<Scope> bound = new ThreadLocal<>();

        @Override
        public Scope get() {
            Scope scope = bound.get();
            if (scope == null) {
                throw new IllegalStateException("No namespace is bound to this thread");
            }
            return scope;
        }

        @Override
        public <T> T callIn(Scope scope, Callable<T> body) throws Exception {
            Scope before = bound.get();
            bound.set(scope);
            try {
                return body.call();
            } finally {
                if (before == null) {
                    bound.remove();
                } else {
                    bound.set(before);
                }
            }
        }
    }

    private List<String> conversation() {
        return registry.get(SessionStore.class).findMessages(SAME_ID).stream()
                .filter(message -> message.type() == TurnMessage.Type.USER
                        || message.type() == TurnMessage.Type.ASSISTANT
                        || message.type() == TurnMessage.Type.TOOL_RESULT)
                .map(TurnMessage::text)
                .toList();
    }

    private void awaitModelAsked() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (requests.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertThat(requests).as("the turn is running").isNotEmpty();
    }

    private Turn awaitEnd(TurnId turnId) {
        long deadline = System.currentTimeMillis() + 5_000;
        Turn turn = turns.findTurn(turnId).orElseThrow();
        while (!turn.status().isFinal() && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            turn = turns.findTurn(turnId).orElseThrow();
        }
        // A listener is told on a thread of its own, a moment after the turn stands still.
        try {
            Thread.sleep(50);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        return turn;
    }

    private static Plugin provides(Consumer<PluginRegistry> install) {
        return new Plugin() {
            @Override
            public String name() {
                return "test-parts";
            }

            @Override
            public void install(PluginRegistry registry) {
                install.accept(registry);
            }
        };
    }
}
