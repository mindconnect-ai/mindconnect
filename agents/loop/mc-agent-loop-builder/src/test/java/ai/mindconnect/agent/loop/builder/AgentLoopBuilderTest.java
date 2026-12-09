package ai.mindconnect.agent.loop.builder;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/** What the builder adds to a loop: its checks, its rendering, and closing what it holds. */
class AgentLoopBuilderTest {

    /** Answers with its instructions and the names of the tools it was offered. */
    private final ModelGateway echo = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(TurnMessage.assistant(prompt.instructions() + " "
                    + prompt.tools().stream().map(ToolDefinition::name).toList())), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @Test
    void a_loop_without_a_model_is_not_built() {
        assertThatThrownBy(() -> new AgentLoopBuilder().instructions("Hi").build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("A loop needs a model");
    }

    @Test
    void a_loop_with_neither_an_agent_nor_instructions_is_not_built() {
        assertThatThrownBy(() -> new AgentLoopBuilder().modelGateway(echo).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("turnAgent(...)")
                .hasMessageContaining("instructions(...)");
    }

    @Test
    void instructions_are_rendered_on_every_call_with_the_prompt_variables() {
        AgentLoop loop = new AgentLoopBuilder().modelGateway(echo).instructions("Hello {name}.")
                .promptRenderer((template, variables) -> template.replace("{name}", (String) variables.get("name")))
                .promptVariable("name", () -> "Ada")
                .build();

        assertThat(loop.ask(new InMemoryTurnJournal(), "Hi")).isEqualTo("Hello Ada. []");
    }

    @Test
    void a_tool_a_rule_denies_is_not_offered() {
        AgentLoop loop = new AgentLoopBuilder().modelGateway(echo).instructions("Go.")
                .tool(tool("bash"), tool("clock"))
                .permissionRule(PermissionRule.deny("bash"))
                .build();

        assertThat(loop.ask(new InMemoryTurnJournal(), "Hi")).isEqualTo("Go. [clock]");
    }

    @Test
    void a_tool_of_the_loops_own_a_rule_denies_is_not_offered_either() {
        AgentLoop loop = new AgentLoopBuilder().modelGateway(echo).instructions("Go.")
                .tool(tool("clock"))
                .skill(SkillDefinition.of("citations", "How to cite.", "Cite like this."))
                .agent(AgentDefinition.builder()
                        .name("helper")
                        .description("Helps.")
                        .instructions("You help.")
                        .model("any")
                        .build())
                .permissionRule(PermissionRule.deny("skill"), PermissionRule.deny("run_agent"))
                .build();

        assertThat(loop.ask(new InMemoryTurnJournal(), "Hi")).isEqualTo("Go. [clock, run_agents, list_agents]");
    }

    @Test
    void what_holds_for_unruled_tools_holds_for_every_tool_no_rule_covers() {
        AgentLoop loop = new AgentLoopBuilder().modelGateway(echo).instructions("Go.")
                .tool(tool("bash"), tool("clock"))
                .permissionRule(PermissionRule.allow("clock"))
                .permissionMode(PermissionMode.DENY)
                .build();

        assertThat(loop.ask(new InMemoryTurnJournal(), "Hi")).isEqualTo("Go. [clock]");
    }

    @Test
    void closing_the_loop_closes_the_tool_resolvers_it_was_handed() {
        AtomicBoolean closed = new AtomicBoolean();
        AgentLoop loop = new AgentLoopBuilder().modelGateway(echo).instructions("Go.")
                .toolResolver(new ClosableResolver(closed))
                .build();

        loop.close();

        assertThat(closed).isTrue();
    }

    @Test
    void a_tool_given_by_hand_is_not_asked_of_a_resolver() {
        List<String> asked = new java.util.ArrayList<>();
        ToolResolver registry = new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinitions() {
                return List.of(tool("bash").definition());
            }

            @Override
            public Optional<Tool> resolve(String name) {
                asked.add(name);
                return name.equals("bash") ? Optional.of(tool("bash")) : Optional.empty();
            }
        };
        AgentLoop loop = new AgentLoopBuilder().modelGateway(echo)
                .turnAgent(ai.mindconnect.agent.loop.domain.AgentDefinition.builder()
                        .name("a")
                        .description("A.")
                        .instructions("Go.")
                        .model("any")
                        .tools(List.of("ask_user", "bash"))
                        .build())
                .toolResolver(registry)
                .tool(tool("ask_user"))
                .build();

        assertThat(loop.ask(new InMemoryTurnJournal(), "Hi")).isEqualTo("Go. [ask_user, bash]");
        assertThat(asked).doesNotContain("ask_user");
    }

    @Test
    void a_model_from_a_config_needs_its_modules_and_says_which() {
        assertThatThrownBy(() -> new AgentLoopBuilder().model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-test")
                .apiKey("key")
                .build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("model(LlmConfig...)")
                .hasMessageContaining("ai.mindconnect:mc-llm-model-standard");
    }

    private static Tool tool(String name) {
        return Tool.of(new ToolDefinition(name, "Does " + name + ".", Map.of("type", "object")), arguments -> name);
    }

    /** No tools, and says when it is closed. */
    private record ClosableResolver(AtomicBoolean closed) implements ToolResolver, AutoCloseable {

        @Override
        public List<ToolDefinition> toolDefinitions() {
            return List.of();
        }

        @Override
        public Optional<Tool> resolve(String name) {
            return Optional.empty();
        }

        @Override
        public void close() {
            closed.set(true);
        }
    }
}
