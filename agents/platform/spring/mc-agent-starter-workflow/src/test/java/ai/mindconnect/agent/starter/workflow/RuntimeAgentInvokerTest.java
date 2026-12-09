package ai.mindconnect.agent.starter.workflow;

import ai.mindconnect.agent.loop.domain.PermissionMode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.ManagementPlugin;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.workflow.WorkflowAgentCalls;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;

/** An agent-call step against the runtime: a turn of a stored agent, in a session of the run's own. */
class RuntimeAgentInvokerTest {

    private final Deque<TurnMessage> script = new ArrayDeque<>();
    /** Scripts of their own, for the agents whose instructions hold the key; each step is given the session. */
    private final Map<String, Deque<Function<SessionId, TurnMessage>>> scripts = new ConcurrentHashMap<>();
    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            Function<SessionId, TurnMessage> next;
            synchronized (script) {
                Optional<Deque<Function<SessionId, TurnMessage>>> own = scripts.entrySet().stream()
                        .filter(entry -> request.instructions().contains(entry.getKey()))
                        .map(Map.Entry::getValue).findFirst();
                if (own.isEmpty()) {
                    return LlmAnswer.of(List.of(script.pop()), Usage.of(10, 1));
                }
                next = own.get().pop();
            }
            return LlmAnswer.of(List.of(next.apply(sessionId)), Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    private final PluginRegistry pluginRegistry = new DefaultPluginRegistry();
    private SessionRuntime runtime;
    private RuntimeAgentInvoker invoker;

    @BeforeEach
    void build() {
        ScopeSupplier scope = ScopeSupplier.fixed(Scope.of(new Namespace("test")));
        runtime = new SessionRuntimeBuilder()
                .registry(pluginRegistry)
                .modelGateway(model)
                .tool(sendMail())
                // A tool nobody ruled on asks first: what the server does for a tool that needs approval.
                .permissionMode(PermissionMode.ASK)
                .permissionRule(PermissionRule.allow("run_agent"))
                .plugin(new Plugin() {
                    @Override
                    public String name() {
                        return "scope";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(ScopeSupplier.class, () -> scope);
                    }
                })
                .plugin(new ManagementPlugin())
                .build();
        invoker = new RuntimeAgentInvoker(pluginRegistry, new WorkflowCaller(null), Duration.ofSeconds(10));
    }

    @AfterEach
    void close() {
        runtime.close();
    }

    @Test
    void the_named_agent_answers_in_a_session_of_the_runs_own() {
        pluginRegistry.get(AgentManagement.class).create(ManagedAgent.of(agent("writer", List.of())));
        script.add(TurnMessage.assistant("Done."));

        assertThat(invoker.call("writer", "Write it.", null)).isEqualTo("Done.");

        List<ManagedSession> opened = pluginRegistry.get(SessionManagement.class)
                .getSessions(UserId.of(WorkflowAgentCalls.WORKFLOW_USER));
        assertThat(opened).as("kept out of a user's chats by its type").extracting(ManagedSession::type)
                .containsExactly(WorkflowAgentCalls.SESSION_TYPE);
    }

    @Test
    void a_turn_that_asks_for_an_approval_fails_the_step_and_is_given_up() {
        pluginRegistry.get(AgentManagement.class).create(
                ManagedAgent.of(agent("mailer", ToolBinding.allOf("mail_send"))));
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "mail_send", Map.of()))));

        assertThatThrownBy(() -> invoker.call("mailer", "Send it.", null))
                .hasMessageContaining("approval of mail_send");
    }

    @Test
    void a_sub_agent_in_the_background_that_asks_for_an_approval_does_not_stop_the_step() {
        pluginRegistry.get(AgentManagement.class).create(ManagedAgent.of(AgentDefinition.builder()
                .name("operator")
                .description("Operates.")
                .instructions("You operate.")
                .model("any")
                .toolBindings(ToolBinding.allOf("mail_send"))
                .maxRounds(5)
                .build()));
        pluginRegistry.get(AgentManagement.class).create(ManagedAgent.of(AgentDefinition.builder()
                .name("lead")
                .description("Delegates.")
                .instructions("You delegate.")
                .model("any")
                .maxRounds(5)
                .subAgents(List.of("operator"))
                .build()));
        says("You delegate.", session -> TurnMessage.toolCalls(List.of(ToolCall.of("c1", "run_agent",
                Map.of("name", "operator", "message", "Send it.", "background", true)))));
        says("You operate.", session -> TurnMessage.toolCalls(List.of(ToolCall.of("b1", "mail_send", Map.of()))));
        // The lead answers only once its sub-agent waits for the approval, and its waiting has been told.
        java.util.concurrent.atomic.AtomicBoolean operatorAsked = new java.util.concurrent.atomic.AtomicBoolean();
        says("You delegate.", session -> {
            operatorAsked.set(awaitOpenInterruption(session));
            return TurnMessage.assistant("Started it.");
        });

        assertThat(invoker.call("lead", "Have it sent.", null)).isEqualTo("Started it.");
        assertThat(operatorAsked).isTrue();
    }

    @Test
    void an_unknown_agent_is_named() {
        assertThatThrownBy(() -> invoker.call("nobody", "Hi", null)).hasMessageContaining("No agent named 'nobody'");
    }

    @Test
    void an_inline_agent_is_created_and_then_brought_up_to_its_description() {
        invoker.upsertAgent(Map.of("name", "inline", "systemPrompt", "First.", "llmConfigName", "small",
                "tools", List.of(Map.of("name", "mail_send", "tool", "smtp"))));
        invoker.upsertAgent(Map.of("name", "inline", "systemPrompt", "Second."));

        AgentDefinition stored = pluginRegistry.get(AgentManagement.class).findByName("inline").orElseThrow()
                .definition();
        assertThat(stored.instructions()).isEqualTo("Second.");
        assertThat(stored.modelSettings().model()).as("what the spec leaves out stays").isEqualTo("small");
        assertThat(stored.tools()).as("the tools are the ones the spec names").isEmpty();
    }

    @Test
    void an_inline_agent_gets_the_default_round_limit() {
        invoker.upsertAgent(Map.of("name", "rounds", "systemPrompt", "Work.", "llmConfigName", "small"));

        assertThat(pluginRegistry.get(AgentManagement.class).findByName("rounds").orElseThrow()
                .definition().maxRounds()).isEqualTo(AgentDefinition.DEFAULT_MAX_ROUNDS).isEqualTo(20);
    }

    @Test
    void a_new_inline_agent_naming_no_model_is_refused_where_there_is_no_default_config() {
        assertThatThrownBy(() -> invoker.upsertAgent(Map.of("name", "modelless", "systemPrompt", "Work.")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("llmConfigName");
    }

    private void says(String instructions, Function<SessionId, TurnMessage> answer) {
        synchronized (script) {
            scripts.computeIfAbsent(instructions, key -> new ArrayDeque<>()).add(answer);
        }
    }

    /** Whether something waits for an answer in the session tree, within a few seconds; then waits a little longer. */
    private boolean awaitOpenInterruption(SessionId session) {
        try {
            for (int i = 0; i < 200 && pluginRegistry.get(TurnService.class).getOpenInterruptions(session).isEmpty(); i++) {
                Thread.sleep(25);
            }
            Thread.sleep(300);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return !pluginRegistry.get(TurnService.class).getOpenInterruptions(session).isEmpty();
    }

    private static AgentDefinition agent(String name, List<ToolBinding> tools) {
        return AgentDefinition.builder()
                .name(name)
                .instructions("You work.")
                .model("any")
                .toolBindings(tools)
                .maxRounds(5)
                .build();
    }

    private static Tool sendMail() {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition("mail_send", "Sends a mail.", Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok("sent");
            }
        };
    }
}
