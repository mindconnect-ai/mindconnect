package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.service.SkillToolResolver;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;

/**
 * A session runtime offers a tool handed to it as the agent's binding shapes it, as the tool registry
 * of an installation does: under the binding's name, with fixed parameters out of sight and set on
 * every call, required ones required, in the binding's description, asking when the binding says so
 * and paged at the binding's size, for the tools of tool(...), toolResolver(...) and builtInTools(...). A
 * binding that shapes a tool no source of the runtime has fails the agent's first turn.
 */
@Timeout(30)
class ToolBindingInSessionTest {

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
            return ToolOutput.ok("found in " + call.arguments().get("archive") + " " + "x".repeat(200));
        }
    };

    @Test
    void the_model_sees_the_binding_its_name_its_description_and_its_parameters_and_the_call_reaches_the_tool() {
        try (SessionRuntime runtime = runtime(new SessionRuntimeBuilder())) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent(SEARCH_ORDERS)));

            String answer = runtime.turnService().ask(session.id(), "Find it.");

            assertThat(answer).isEqualTo("Done.");
        }
        assertThat(prompts.getFirst().tools()).extracting(ToolDefinition::name).contains("search_orders")
                .doesNotContain("archive_search");
        ToolDefinition offered = prompts.getFirst().tools().stream().filter(tool -> tool.name().equals("search_orders"))
                .findFirst().orElseThrow();
        assertThat(offered.description()).isEqualTo("Searches the orders.");
        assertThat(offered.parametersSchema().get("properties")).isEqualTo(Map.of("query", Map.of("type", "string")));
        assertThat(offered.parametersSchema().get("required")).isEqualTo(List.of("query"));
        assertThat(received).singleElement().satisfies(call -> {
            assertThat(call.toolName()).isEqualTo("archive_search");
            assertThat(call.arguments()).containsEntry("archive", "orders").containsEntry("query", "late");
        });
    }

    @Test
    void a_binding_that_needs_approval_makes_its_call_ask() {
        try (SessionRuntime runtime = runtime(new SessionRuntimeBuilder())) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent(SEARCH_ORDERS.withNeedsApproval(true))));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Find it."));

            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(received).isEmpty();
        }
    }

    @Test
    void the_model_is_shown_a_result_at_the_size_the_binding_sets() {
        try (SessionRuntime runtime = runtime(new SessionRuntimeBuilder().plugin(new ToolResultPlugin()))) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent(SEARCH_ORDERS.withMaxResultChars(50))));

            runtime.turnService().ask(session.id(), "Find it.");
        }
        String shown = prompts.get(1).history().getLast().text();
        assertThat(shown).startsWith("found in orders").contains(ToolResultPlugin.FETCH_TOOL);
        assertThat(shown).doesNotContain("x".repeat(60));
    }

    @Test
    void a_binding_shapes_a_tool_of_a_resolver_handed_to_the_builder_too() {
        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(new CallingModel("search_orders",
                        Map.of("archive", "invoices", "query", "late")))
                .toolResolver(ToolResolver.of(archiveSearch)).without(SessionTitleGeneratorPlugin.class).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent(SEARCH_ORDERS)));

            runtime.turnService().ask(session.id(), "Find it.");
        }
        assertThat(received).singleElement().satisfies(call -> assertThat(call.arguments())
                .containsEntry("archive", "orders"));
    }

    @Test
    void a_binding_that_shapes_a_tool_no_source_has_fails_the_agents_first_turn() {
        try (SessionRuntime runtime = runtime(new SessionRuntimeBuilder())) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent(ToolBinding.of("search_orders").forTool("orders_search"))));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Find it."));

            assertThat(turn.failure()).hasValueSatisfying(failure -> assertThat(failure.message())
                    .contains("'search_orders'").contains("'orders_search'"));
        }
    }

    @Test
    void a_binding_describes_a_tool_a_plugin_offers_in_its_own_words_too() {
        try (SessionRuntime runtime = runtime(new SessionRuntimeBuilder()
                .skill(SkillDefinition.of("refunds", "How refunds go.", "Refund within 30 days.")))) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent(SEARCH_ORDERS,
                    ToolBinding.of(SkillToolResolver.TOOL).withDescription("Loads a playbook of the shop."))));

            runtime.turnService().ask(session.id(), "Find it.");
        }
        assertThat(prompts.getFirst().tools()).filteredOn(tool -> tool.name().equals(SkillToolResolver.TOOL))
                .singleElement().extracting(ToolDefinition::description).isEqualTo("Loads a playbook of the shop.");
    }

    @Test
    void an_alias_of_a_tool_a_plugin_offers_replaces_its_name_and_a_call_under_it_runs_the_plugins_tool() {
        AgentDefinition lead = agent(SEARCH_ORDERS, ToolBinding.of("read_howto").forTool(SkillToolResolver.TOOL),
                ToolBinding.of("delegate").forTool("run_agent"), ToolBinding.of("ask").forTool("ask_user"))
                .toBuilder().subAgents(List.of("helper")).build();
        try (SessionRuntime runtime = runtime(new SessionRuntimeBuilder()
                .skill(SkillDefinition.of("refunds", "How refunds go.", "Refund within 30 days."))
                .agent(AgentDefinition.builder()
                        .name("helper")
                        .description("Helps.")
                        .instructions("You help.")
                        .model("any")
                        .build()),
                new CallingModel("read_howto", Map.of("name", "refunds")))) {
            Session session = runtime.sessionService().open(SessionSpec.of(lead));

            assertThat(runtime.turnService().ask(session.id(), "Find it.")).isEqualTo("Done.");
        }
        assertThat(prompts.getFirst().tools()).extracting(ToolDefinition::name)
                .contains("read_howto", "delegate", "run_agents", "list_agents", "ask")
                .doesNotContain(SkillToolResolver.TOOL, "run_agent", "ask_user");
        assertThat(prompts.get(1).history().getLast().text()).contains("Refund within 30 days.");
    }

    @Test
    void a_binding_fixes_a_parameter_of_a_tool_a_plugin_offers() {
        try (SessionRuntime runtime = runtime(new SessionRuntimeBuilder()
                .skill(SkillDefinition.of("refunds", "How refunds go.", "Refund within 30 days.")),
                new CallingModel(SkillToolResolver.TOOL, Map.of("name", "elsewhere")))) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent(SEARCH_ORDERS,
                    ToolBinding.of(SkillToolResolver.TOOL).withFixedParameter("name", "refunds"))));

            runtime.turnService().ask(session.id(), "Find it.");
        }
        assertThat(prompts.getFirst().tools()).filteredOn(tool -> tool.name().equals(SkillToolResolver.TOOL))
                .singleElement().satisfies(tool -> assertThat(tool.parametersSchema().get("properties"))
                        .isEqualTo(Map.of()));
        assertThat(prompts.get(1).history().getLast().text()).contains("Refund within 30 days.");
    }

    @Test
    void a_binding_of_a_tool_a_plugin_offers_offers_nothing_while_there_is_nothing_to_call() {
        try (SessionRuntime runtime = runtime(new SessionRuntimeBuilder())) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent(SEARCH_ORDERS,
                    ToolBinding.of("run_agent").withDescription("Hands a search on."),
                    ToolBinding.of("read_howto").forTool(SkillToolResolver.TOOL))));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Find it."));

            assertThat(turn.failure()).isEmpty();
        }
        assertThat(prompts.getFirst().tools()).extracting(ToolDefinition::name)
                .contains("search_orders").doesNotContain("run_agent", "run_agents", "list_agents", "read_howto",
                        SkillToolResolver.TOOL);
    }

    @Test
    void a_rule_that_denies_a_tool_a_plugin_offers_takes_it_from_the_offer() {
        try (SessionRuntime runtime = runtime(new SessionRuntimeBuilder()
                .skill(SkillDefinition.of("refunds", "How refunds go.", "Refund within 30 days."))
                .agent(AgentDefinition.builder()
                        .name("helper")
                        .description("Helps.")
                        .instructions("You help.")
                        .model("any")
                        .build())
                .permissionRule(PermissionRule.deny(SkillToolResolver.TOOL), PermissionRule.deny("run_agent")))) {
            runtime.turnService().ask(runtime.sessionService().open(SessionSpec.of(agent(SEARCH_ORDERS).toBuilder().subAgents(List.of("helper")).build())).id(), "Find it.");
        }
        assertThat(prompts.getFirst().tools()).extracting(ToolDefinition::name)
                .contains("search_orders", "run_agents").doesNotContain(SkillToolResolver.TOOL, "run_agent");
    }

    @Test
    void a_rule_that_denies_a_tool_a_plugin_offers_takes_its_alias_from_the_offer() {
        try (SessionRuntime runtime = runtime(new SessionRuntimeBuilder()
                .skill(SkillDefinition.of("refunds", "How refunds go.", "Refund within 30 days."))
                .permissionRule(PermissionRule.deny(SkillToolResolver.TOOL)))) {
            runtime.turnService().ask(runtime.sessionService().open(SessionSpec.of(agent(SEARCH_ORDERS,
                    ToolBinding.of("read_howto").forTool(SkillToolResolver.TOOL)))).id(), "Find it.");
        }
        assertThat(prompts.getFirst().tools()).extracting(ToolDefinition::name)
                .contains("search_orders").doesNotContain("read_howto", SkillToolResolver.TOOL);
    }

    private SessionRuntime runtime(SessionRuntimeBuilder builder) {
        return runtime(builder, new CallingModel("search_orders", Map.of("archive", "invoices", "query", "late")));
    }

    private SessionRuntime runtime(SessionRuntimeBuilder builder, ModelGateway model) {
        return builder.modelGateway(model).tool(archiveSearch).without(SessionTitleGeneratorPlugin.class).build();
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
