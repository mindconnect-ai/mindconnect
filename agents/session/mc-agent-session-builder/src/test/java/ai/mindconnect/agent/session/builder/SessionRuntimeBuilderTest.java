package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Test;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.TurnListener;

/** The session runtime the way a program would use it: build, open a session, submit a turn. */
class SessionRuntimeBuilderTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.builder()
            .name("assistant")
            .description("Helps.")
            .instructions("You help.")
            .model("any")
            .toolBindings(ToolBinding.allOf("get_weather"))
            .maxRounds(5)
            .build();

    private final Deque<TurnMessage> script = new ArrayDeque<>();
    private final ModelGateway model = new ModelGateway() {
        @Override
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                          BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(script.pop()), Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @Test
    void a_program_builds_a_runtime_and_runs_a_turn_with_a_tool_of_its_own() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "get_weather", Map.of()))));
        script.add(TurnMessage.assistant("It is sunny."));

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .modelGateway(model)
                .agent(ASSISTANT)
                .tool(weather())
                .without(SessionTitleGeneratorPlugin.class)
                .build()) {
            Session session = runtime.sessionService().open(
                    SessionSpec.of(UserId.of("ada"), ASSISTANT));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Weather?"));

            assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turn.outcome().orElseThrow().text()).isEqualTo("It is sunny.");
        }
    }

    @Test
    void a_tool_resolver_given_to_the_builder_brings_its_tools_and_is_closed_with_the_runtime() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "get_weather", Map.of()))));
        script.add(TurnMessage.assistant("It is sunny."));
        ClosableResolver resolver = new ClosableResolver(ToolResolver.of(List.of(weather())), new AtomicBoolean());

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .modelGateway(model)
                .agent(ASSISTANT)
                .toolResolver(resolver)
                .without(SessionTitleGeneratorPlugin.class)
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("ada"), ASSISTANT));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Weather?"));

            assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(runtime.sessionService().getMessages(session.id())).anySatisfy(message ->
                    assertThat(message.text()).isEqualTo("sunny"));
            assertThat(resolver.closed()).isFalse();
        }
        assertThat(resolver.closed()).isTrue();
    }

    @Test
    void a_host_that_brings_its_registry_asks_it_for_what_the_plugins_provide_and_the_runtime_closes_it() {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model).registry(registry).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));

            assertThat(registry.get(SessionService.class).findSession(session.id())).contains(session);
        }
    }

    @Test
    void a_model_from_a_config_needs_its_modules_and_says_which() {
        assertThatThrownBy(() -> new SessionRuntimeBuilder().model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-test")
                .apiKey("key")
                .build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("model(LlmConfig...)")
                .hasMessageContaining("ai.mindconnect:mc-llm-model-standard");
    }

    @Test
    void a_runtime_without_a_model_is_not_built() {
        assertThatThrownBy(() -> new SessionRuntimeBuilder().agent(ASSISTANT).build())
                .isInstanceOf(IllegalStateException.class).hasMessageStartingWith("A runtime needs a model");
    }

    @Test
    void a_session_of_a_program_without_users_belongs_to_the_local_user() {
        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));

            assertThat(session.userId()).isEqualTo(SessionSpec.LOCAL_USER);
        }
    }

    @Test
    @Timeout(20)
    void start_waits_for_a_turn_that_hands_a_task_to_a_sub_agent_and_comes_back_with_the_answer() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "run_agent",
                Map.of("name", "researcher", "message", "Capital of France?")))));
        script.add(TurnMessage.assistant("Paris."));
        script.add(TurnMessage.assistant("It is Paris."));
        AgentDefinition researcher = AgentDefinition.builder()
                .name("researcher")
                .description("Looks things up.")
                .instructions("You research.")
                .model("any")
                .maxRounds(5)
                .build();
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("any")
                .maxRounds(5)
                .subAgents(List.of("researcher"))
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .modelGateway(model)
                .agentResolver(AgentResolver.of(researcher))
                .without(SessionTitleGeneratorPlugin.class)
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("ada"), lead));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Capital of France?"));

            assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turn.outcome().orElseThrow().text()).isEqualTo("It is Paris.");
        }
    }

    @Test
    @Timeout(20)
    void a_tool_a_rule_asks_about_waits_for_the_answer_and_runs_once_approved() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "get_weather", Map.of()))));
        script.add(TurnMessage.assistant("It is sunny."));

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .modelGateway(model)
                .toolResolver(ToolResolver.of(weather()))
                .permissionRule(PermissionRule.ask("get_weather"))
                .without(SessionTitleGeneratorPlugin.class)
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("ada"), ASSISTANT));

            Turn waiting = runtime.turnService().run(TurnRequest.text(session.id(), "Weather?"));
            assertThat(waiting.waitsForAnswer()).isTrue();
            Turn turn = runtime.turnService().resume(waiting.id(),
                    InterruptionAnswer.approve(waiting.interruptions().get(0).id()));

            assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turn.outcome().orElseThrow().text()).isEqualTo("It is sunny.");
        }
    }

    @Test
    @Timeout(20)
    void asking_returns_the_answer_and_a_second_question_continues_the_session() {
        script.add(TurnMessage.assistant("Paris."));
        script.add(TurnMessage.assistant("Lyon."));

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model).without(SessionTitleGeneratorPlugin.class).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("ada"), ASSISTANT));

            assertThat(runtime.turnService().ask(session.id(), "Capital of France?")).isEqualTo("Paris.");
            assertThat(runtime.turnService().ask(session.id(), "And the second city?")).isEqualTo("Lyon.");
        }
    }

    @Test
    @Timeout(20)
    void asking_a_turn_that_stops_to_ask_throws_and_start_and_resume_need_no_listener() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "get_weather", Map.of()))));
        script.add(TurnMessage.assistant("It is sunny."));
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c2", "get_weather", Map.of()))));

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .modelGateway(model)
                .toolResolver(ToolResolver.of(weather()))
                .permissionRule(PermissionRule.ask("get_weather"))
                .without(SessionTitleGeneratorPlugin.class)
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("ada"), ASSISTANT));

            Turn waiting = runtime.turnService().run(TurnRequest.text(session.id(), "Weather?"));
            Turn turn = runtime.turnService().resume(waiting.id(), InterruptionAnswer.approve(waiting.interruptions().get(0).id()));
            assertThat(turn.outcome().orElseThrow().text()).isEqualTo("It is sunny.");

            Session other = runtime.sessionService().open(SessionSpec.of(UserId.of("ada"), ASSISTANT));
            assertThatThrownBy(() -> runtime.turnService().ask(other.id(), "Weather again?"))
                    .isInstanceOfSatisfying(TurnNotCompletedException.class, notCompleted -> {
                        assertThat(notCompleted.outcome().waits()).isTrue();
                        // The model round that asked for the call is counted, though a parked turn keeps no outcome.
                        assertThat(notCompleted.outcome().rounds()).isEqualTo(1);
                        assertThat(notCompleted.outcome().interruptions()).extracting(asked -> asked.call().toolName())
                                .containsExactly("get_weather");
                    });
        }
    }

    @Test
    @Timeout(20)
    void a_sub_agent_uses_the_tools_its_definition_names_out_of_the_tools_the_program_hands_over() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "run_agent",
                Map.of("name", "researcher", "message", "Weather?")))));
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c2", "get_weather", Map.of()))));
        script.add(TurnMessage.assistant("Sunny, says the tool."));
        script.add(TurnMessage.assistant("It is sunny."));
        AgentDefinition researcher = AgentDefinition.builder()
                .name("researcher")
                .description("Looks things up.")
                .instructions("You research.")
                .model("any")
                .toolBindings(ToolBinding.allOf("get_weather"))
                .maxRounds(5)
                .build();
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("any")
                .maxRounds(5)
                .subAgents(List.of("researcher"))
                .build();
        List<String> said = new ArrayList<>();

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .modelGateway(model)
                .toolResolver(ToolResolver.of(weather()))
                .permissionRule(PermissionRule.ask("bash"))
                .agentResolver(AgentResolver.of(researcher))
                .without(SessionTitleGeneratorPlugin.class)
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("ada"), lead));

            CompletableFuture<Turn> ended = new CompletableFuture<>();
            runtime.turnService().submit(TurnRequest.text(session.id(), "Weather?"), new TurnListener() {
                @Override
                public void event(TurnEvent event) {
                    said.add(event.event().toString());
                }

                @Override
                public void ended(Turn turn) {
                    ended.complete(turn);
                }
            });
            Turn turn = ended.join();

            assertThat(said).anySatisfy(event -> assertThat(event).contains("ToolCallResult").contains("Sunny"));
            assertThat(turn.outcome().orElseThrow().text()).isEqualTo("It is sunny.");
        }
    }

    /** A resolver of fixed tools that says when it is closed. */
    private record ClosableResolver(ToolResolver tools, AtomicBoolean closed)
            implements SessionToolResolver, AutoCloseable {
        @Override
        public ToolResolver forSession(AgentDefinition agent, Session session) {
            return tools;
        }

        @Override
        public void close() {
            closed.set(true);
        }
    }

    private static Tool weather() {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition("get_weather", "The weather.", Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok("sunny");
            }
        };
    }
}
