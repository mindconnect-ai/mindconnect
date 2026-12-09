package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/**
 * A loop offers a tool handed to it as the agent's binding shapes it, as the tool registry of an
 * installation does: under the binding's name, with fixed parameters out of sight and set on every
 * call, required ones required, in the binding's description and asking when the binding says so.
 * A binding that shapes a tool the loop was not handed fails the build. A loop does not page tool
 * results, so a binding with {@code withMaxResultChars} fails the build too.
 */
class ToolBindingInLoopTest {

    private static final ToolBinding SEARCH_ORDERS = ToolBinding.of("search_orders").forTool("archive_search")
            .withFixedParameter("archive", "orders").withRequiredParameter("query")
            .withDescription("Searches the orders.");

    private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();
    private final List<ToolCall> received = new CopyOnWriteArrayList<>();
    private final Tool archiveSearch = new Tool() {
        @Override
        public ToolDefinition definition() {
            return new ToolDefinition("archive_search", "Searches an archive.", Map.of("type", "object",
                    "properties", Map.of("archive", Map.of("type", "string"), "query", Map.of("type", "string"))));
        }

        @Override
        public ToolOutput execute(ToolCall call) {
            received.add(call);
            return ToolOutput.ok("found in " + call.arguments().get("archive"));
        }
    };

    @Test
    void the_model_sees_the_binding_its_name_its_description_and_its_parameters_and_the_call_reaches_the_tool() {
        String answer = loop(agent(SEARCH_ORDERS), new CallingModel("search_orders",
                Map.of("archive", "invoices", "query", "late"))).ask(new InMemoryTurnJournal(), "Find it.");

        assertThat(prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("archive_search");
        ToolDefinition offered = prompts.getFirst().tools().stream().filter(tool -> tool.name().equals("search_orders"))
                .findFirst().orElseThrow();
        assertThat(offered.description()).isEqualTo("Searches the orders.");
        assertThat(offered.parametersSchema().get("properties")).isEqualTo(Map.of("query", Map.of("type", "string")));
        assertThat(offered.parametersSchema().get("required")).isEqualTo(List.of("query"));
        assertThat(received).singleElement().satisfies(call -> {
            assertThat(call.toolName()).isEqualTo("archive_search");
            assertThat(call.arguments()).containsEntry("archive", "orders").containsEntry("query", "late");
        });
        assertThat(answer).isEqualTo("Done.");
    }

    @Test
    void a_call_without_a_required_parameter_is_refused_before_the_tool_runs() {
        loop(agent(SEARCH_ORDERS), new CallingModel("search_orders", Map.of())).ask(new InMemoryTurnJournal(), "Find it.");

        assertThat(received).isEmpty();
        assertThat(prompts.get(1).history().getLast().text()).contains("requires query");
    }

    @Test
    void a_binding_that_needs_approval_makes_its_call_ask() {
        AgentLoop loop = loop(agent(SEARCH_ORDERS.withNeedsApproval(true)),
                new CallingModel("search_orders", Map.of("query", "late")));

        TurnOutcome outcome = loop.run(TurnContext.of(new InMemoryTurnJournal()), TurnMessage.user("Find it."));

        assertThat(outcome.waitsForAnswer()).isTrue();
        assertThat(received).isEmpty();
    }

    @Test
    void a_binding_that_shapes_a_tool_the_loop_was_not_handed_fails_the_build_naming_the_binding_and_the_tools() {
        AgentLoopBuilder builder = new AgentLoopBuilder().modelGateway(new CallingModel("x", Map.of()))
                .tool(archiveSearch).turnAgent(agent(ToolBinding.of("search_orders").forTool("orders_search")));

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'search_orders'").hasMessageContaining("'orders_search'")
                .hasMessageContaining("[archive_search]");
    }

    @Test
    void a_binding_that_pages_its_results_fails_the_build_since_a_loop_does_not_page() {
        AgentLoopBuilder builder = new AgentLoopBuilder().modelGateway(new CallingModel("x", Map.of()))
                .tool(archiveSearch).turnAgent(agent(ToolBinding.of("archive_search").withMaxResultChars(500)));

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'archive_search'").hasMessageContaining("'clerk'")
                .hasMessageContaining("withMaxResultChars");
    }

    @Test
    void a_sub_agents_binding_is_checked_at_the_build_too() {
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("any")
                .subAgents(List.of("clerk"))
                .build();
        AgentLoopBuilder builder = new AgentLoopBuilder().modelGateway(new CallingModel("x", Map.of()))
                .tool(archiveSearch).agent(agent(ToolBinding.of("archive_search").withDescription("Mine."),
                        ToolBinding.of("notes").withFixedParameter("a", 1)))
                .turnAgent(lead);

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'notes'").hasMessageContaining("'clerk'");
    }

    @Test
    void a_binding_describes_a_tool_the_loop_offers_of_its_own() {
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("any")
                .subAgents(List.of("clerk"))
                .toolBindings(
                        ToolBinding.of("run_agent").withDescription("Hands a search to the clerk."),
                        ToolBinding.of("skill").withDescription("Reads a how-to."))
                .build();
        new AgentLoopBuilder().modelGateway(new CallingModel("x", Map.of())).tool(archiveSearch)
                .skill(SkillDefinition.of("citations", "How to cite.", "Cite like this."))
                .agent(agent(ToolBinding.of("archive_search"))).turnAgent(lead).build()
                .ask(new InMemoryTurnJournal(), "Find it.");

        assertThat(prompts.getFirst().tools()).filteredOn(tool -> List.of("run_agent", "skill").contains(tool.name()))
                .extracting(ToolDefinition::description)
                .containsExactlyInAnyOrder("Hands a search to the clerk.", "Reads a how-to.");
    }

    @Test
    void a_binding_of_a_tool_the_loop_offers_of_its_own_offers_nothing_while_there_is_nothing_to_call() {
        AgentDefinition loner = AgentDefinition.builder()
                .name("loner")
                .description("Alone.")
                .instructions("You work alone.")
                .model("any")
                .toolBindings(
                        ToolBinding.of("run_agent").withDescription("Hands a search on."),
                        ToolBinding.of("skill").withDescription("Reads a how-to."))
                .build();
        new AgentLoopBuilder().modelGateway(new CallingModel("x", Map.of())).tool(archiveSearch)
                .agent(agent(ToolBinding.of("archive_search"))).turnAgent(loner).build()
                .ask(new InMemoryTurnJournal(), "Find it.");

        assertThat(prompts.getFirst().tools()).extracting(ToolDefinition::name)
                .doesNotContain("run_agent", "run_agents", "list_agents", "skill");
    }

    @Test
    void an_alias_of_a_tool_the_loop_offers_of_its_own_replaces_its_name() {
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("any")
                .subAgents(List.of("clerk"))
                .toolBindings(
                        ToolBinding.of("delegate").forTool("run_agent"),
                        ToolBinding.of("read_howto").forTool("skill"))
                .build();
        new AgentLoopBuilder().modelGateway(new CallingModel("x", Map.of())).tool(archiveSearch)
                .skill(SkillDefinition.of("citations", "How to cite.", "Cite like this."))
                .agent(agent(ToolBinding.of("archive_search"))).turnAgent(lead).build()
                .ask(new InMemoryTurnJournal(), "Find it.");

        assertThat(prompts.getFirst().tools()).extracting(ToolDefinition::name)
                .contains("delegate", "read_howto", "run_agents", "list_agents").doesNotContain("run_agent", "skill");
    }

    @Test
    void a_binding_by_name_alone_may_name_a_tool_from_elsewhere_as_before() {
        AgentLoop loop = loop(agent(ToolBinding.of("archive_search"), ToolBinding.of("from_an_mcp_server")),
                new CallingModel("archive_search", Map.of("archive", "a")));

        loop.ask(new InMemoryTurnJournal(), "Find it.");

        assertThat(prompts.getFirst().tools()).extracting(ToolDefinition::name).contains("archive_search");
        assertThat(received).singleElement().satisfies(call -> assertThat(call.arguments()).containsEntry("archive", "a"));
    }

    private static AgentDefinition agent(ToolBinding... binding) {
        return AgentDefinition.builder()
                .name("clerk")
                .description("Searches.")
                .instructions("You search.")
                .model("any")
                .toolBindings(binding)
                .build();
    }

    private AgentLoop loop(AgentDefinition agent, ModelGateway model) {
        return new AgentLoopBuilder().modelGateway(model).tool(archiveSearch).turnAgent(agent).build();
    }

    /** Calls one tool with the arguments given in its first round, then answers. */
    private final class CallingModel implements ModelGateway {
        private final String toolName;
        private final Map<String, Object> arguments;
        private final AtomicInteger round = new AtomicInteger();

        CallingModel(String toolName, Map<String, Object> arguments) {
            this.toolName = toolName;
            this.arguments = arguments;
        }

        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            prompts.add(prompt);
            TurnMessage answer = round.getAndIncrement() == 0
                    ? TurnMessage.toolCalls(List.of(ToolCall.of("c1", toolName, arguments)))
                    : TurnMessage.assistant("Done.");
            return LlmAnswer.of(List.of(answer), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }
}
