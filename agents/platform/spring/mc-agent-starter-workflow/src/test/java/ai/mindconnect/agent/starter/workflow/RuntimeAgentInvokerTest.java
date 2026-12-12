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
import ai.mindconnect.agent.management.plugin.ManagementPlugin;
import ai.mindconnect.agent.loop.domain.ModelSettings;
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
                        // Users shape no agent; the system shapes every one.
                        registry.provide(ai.mindconnect.agent.access.port.in.AccessGuard.class, () -> new UsersShapeNoAgent(scope));
                        // The checks the access plugin puts around the management's services.
                        ai.mindconnect.namespace.access.check.AccessCheck.install(registry);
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
        pluginRegistry.get(AgentManagement.class).create(ManagedAgent.of(AgentDefinition.of("operator", "any")
                .withDescription("Operates.")
                .withInstructions("You operate.")
                .withToolBindings(ToolBinding.allOf("mail_send"))
                .withMaxRounds(5)));
        pluginRegistry.get(AgentManagement.class).create(ManagedAgent.of(AgentDefinition.of("lead", "any")
                .withDescription("Delegates.")
                .withInstructions("You delegate.")
                .withMaxRounds(5)
                .withSubAgents(List.of("operator"))));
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

        AgentDefinition stored = pluginRegistry.get(AgentManagement.class).findAgentByName("inline").orElseThrow()
                .definition();
        assertThat(stored.instructions()).isEqualTo("Second.");
        assertThat(stored.modelSettings().model()).as("what the spec leaves out stays").isEqualTo("small");
        assertThat(stored.tools()).as("the tools are the ones the spec names").isEmpty();
    }

    @Test
    void another_model_in_the_spec_keeps_the_stored_agents_other_model_settings() {
        AgentManagement agents = pluginRegistry.get(AgentManagement.class);
        pluginRegistry.get(ScopeSupplier.class).callAsSystem(() -> agents.create(ManagedAgent.of(
                AgentDefinition.of("tuned", "small").withModelSettings(ModelSettings.of("small").withTemperature(0.2)
                        .withMaxOutputTokens(900).withReasoningEffort("high")))));

        invoker.upsertAgent(Map.of("name", "tuned", "llmConfigName", "large"));

        assertThat(agents.findAgentByName("tuned").orElseThrow().definition().modelSettings())
                .isEqualTo(ModelSettings.of("large").withTemperature(0.2).withMaxOutputTokens(900)
                        .withReasoningEffort("high"));
    }

    @Test
    void an_inline_agent_gets_the_default_round_limit() {
        invoker.upsertAgent(Map.of("name", "rounds", "systemPrompt", "Work.", "llmConfigName", "small"));

        assertThat(pluginRegistry.get(AgentManagement.class).findAgentByName("rounds").orElseThrow()
                .definition().maxRounds()).isEqualTo(AgentDefinition.DEFAULT_MAX_ROUNDS).isEqualTo(20);
    }

    @Test
    void a_new_inline_agent_naming_no_model_is_refused_where_there_is_no_default_config() {
        assertThatThrownBy(() -> invoker.upsertAgent(Map.of("name", "modelless", "systemPrompt", "Work.")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("llmConfigName");
    }

    @Test
    void an_inline_agent_is_brought_up_as_the_system_though_the_run_is_for_a_user_who_shapes_no_agent() {
        Scope bens = Scope.of(new Namespace("test"), UserId.of("ben"));
        ScopeSupplier scope = pluginRegistry.get(ScopeSupplier.class);

        scope.runIn(bens, () -> invoker.upsertAgent(Map.of("name", "inline", "systemPrompt", "Work.", "llmConfigName", "small")));

        assertThat(pluginRegistry.get(AgentManagement.class).findAgentByName("inline")).isPresent();
        assertThatThrownBy(() -> scope.runIn(bens, () -> pluginRegistry.get(AgentManagement.class)
                .create(ManagedAgent.of(agent("by-ben", List.of())))))
                .as("ben himself may not").isInstanceOf(ai.mindconnect.agent.access.domain.AccessDeniedException.class);
    }

    /** A guard that refuses users to manage anything and lets everything else pass. */
    private record UsersShapeNoAgent(ScopeSupplier scope) implements ai.mindconnect.agent.access.port.in.AccessGuard {

        @Override
        public boolean allows(ai.mindconnect.agent.access.domain.AccessAction action,
                              ai.mindconnect.agent.access.domain.AccessResource what) {
            return allows(scope.get().user(), action, what);
        }

        @Override
        public boolean allows(UserId user, ai.mindconnect.agent.access.domain.AccessAction action,
                              ai.mindconnect.agent.access.domain.AccessResource what) {
            return user == null || action != ai.mindconnect.agent.access.domain.AccessAction.MANAGE;
        }

        @Override
        public void require(ai.mindconnect.agent.access.domain.AccessAction action,
                            ai.mindconnect.agent.access.domain.AccessResource what) {
            if (!allows(action, what)) {
                throw new ai.mindconnect.agent.access.domain.AccessDeniedException(
                        ai.mindconnect.agent.access.domain.AccessPrincipal.of(scope.get()), action, what);
            }
        }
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
        return AgentDefinition.of(name, "any")
                .withInstructions("You work.")
                .withToolBindings(tools)
                .withMaxRounds(5);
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
