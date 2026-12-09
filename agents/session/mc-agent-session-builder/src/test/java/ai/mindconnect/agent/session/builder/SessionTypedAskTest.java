package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;

/** A question in a session whose answer comes back as a Java value, the turn stored as any other. */
@Timeout(30)
class SessionTypedAskTest {

    record Stock(String item, int count, List<String> warehouses) { }

    private static final AgentDefinition CLERK = AgentDefinition.builder()
            .name("clerk")
            .description("Knows the stock.")
            .instructions("You answer questions about the warehouse.")
            .model("any")
            .tools("in_stock")
            .build();

    private final ScriptedModel model = new ScriptedModel();

    private final Tool inStock = Tool.of("in_stock", "How many pieces of an item are in stock.",
            Schema.object().prop("item", Schema.string()).require("item"), arguments -> "3 in Bremen");

    private SessionRuntime runtime() {
        return new SessionRuntimeBuilder().modelGateway(model).tool(inStock)
                .without(SessionTitleGeneratorPlugin.class).build();
    }

    @Test
    void the_answer_given_after_a_tool_comes_back_as_the_value_and_is_stored_as_json() {
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("item", "desk");
        given.put("count", 3);
        given.put("warehouses", List.of("Bremen"));
        model.callTool("in_stock", Map.of("item", "desk")).callTool(TurnHistory.ANSWER_TOOL, given)
                .answer("Three desks, all in Bremen.");

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(CLERK));

            Stock stock = runtime.turnService().run(TurnRequest.text(session.id(), "How many desks?").answerAs(Stock.class)).answer(Stock.class);
            String further = runtime.turnService().ask(session.id(), "Say it in words.");

            assertThat(stock).isEqualTo(new Stock("desk", 3, List.of("Bremen")));
            assertThat(further).isEqualTo("Three desks, all in Bremen.");
            List<TurnMessage> messages = runtime.sessionService().getMessages(session.id());
            TurnMessage answer = messages.get(messages.size() - 3);
            assertThat(answer.type()).isEqualTo(TurnMessage.Type.ASSISTANT);
            assertThat(answer.text()).isEqualTo("{\"item\":\"desk\",\"count\":3,\"warehouses\":[\"Bremen\"]}");
        }
        assertThat(model.requests().get(0).toolNames()).contains("in_stock", TurnHistory.ANSWER_TOOL);
        assertThat(model.requests().get(2).toolNames()).doesNotContain(TurnHistory.ANSWER_TOOL);
    }

    @Test
    void a_question_of_several_parts_is_said_as_it_is_and_its_answer_comes_back_as_the_value() {
        model.callTool(TurnHistory.ANSWER_TOOL, Map.of("item", "desk", "count", 3, "warehouses", List.of("Bremen")));

        try (SessionRuntime runtime = runtime()) {
            Stock stock = runtime.turnService().run(new TurnRequest(runtime.sessionService().open(SessionSpec.of(CLERK)).id(),
                    List.of(new ContentPart.Text("How many desks?"), new ContentPart.Text("Only Bremen counts.")),
                    Map.of()).answerAs(Stock.class)).answer(Stock.class);

            assertThat(stock).isEqualTo(new Stock("desk", 3, List.of("Bremen")));
        }
        assertThat(String.join(" ", model.requests().get(0).userTexts()))
                .contains("How many desks?").contains("Only Bremen counts.");
        assertThat(model.requests().get(0).toolNames()).contains(TurnHistory.ANSWER_TOOL);
    }

    @Test
    void an_answer_that_does_not_fit_is_handed_back_and_the_corrected_one_counts() {
        model.callTool(TurnHistory.ANSWER_TOOL, Map.of("item", "desk"))
                .callTool(TurnHistory.ANSWER_TOOL, Map.of("item", "desk", "count", 3, "warehouses", List.of()));

        try (SessionRuntime runtime = runtime()) {
            Stock stock = runtime.turnService().run(TurnRequest.text(runtime.sessionService().open(SessionSpec.of(CLERK)).id(), "How many desks?")
                    .answerAs(Stock.class)).answer(Stock.class);

            assertThat(stock.count()).isEqualTo(3);
        }
        assertThat(model.requests().get(1).messages().getLast().text()).contains("missing required field 'count'");
    }

    @Test
    void a_turn_that_answers_only_in_text_is_reminded_once_and_then_thrown_as_failed_naming_the_turn() {
        model.answer("Three.").answer("Three, really.");

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(CLERK));

            TurnFailedException failed = catchThrowableOfType(TurnFailedException.class,
                    () -> runtime.turnService().run(TurnRequest.text(session.id(), "How many desks?").answerAs(Stock.class)).answer(Stock.class));

            assertThat(failed.failure().kind()).isEqualTo(TurnFailure.Kind.ANSWER_NOT_GIVEN);
            assertThat(failed.getMessage()).contains(runtime.sessionService().getMessages(session.id()).getFirst().turnId().value())
                    .contains("Three, really.");
        }
        assertThat(model.requests().get(1).userTexts().getLast()).contains(TurnHistory.ANSWER_TOOL);
    }

    @Test
    void a_turn_that_waits_for_an_approval_is_thrown_as_the_untyped_ask_throws_it() {
        model.callTool("in_stock", Map.of("item", "desk"));
        AgentDefinition careful = CLERK.toBuilder().toolBindings(ToolBinding.of("in_stock").withNeedsApproval(true)).build();

        try (SessionRuntime runtime = runtime()) {
            TurnNotCompletedException waiting = catchThrowableOfType(TurnNotCompletedException.class,
                    () -> runtime.turnService().run(TurnRequest.text(runtime.sessionService().open(SessionSpec.of(careful)).id(), "How many desks?")
                            .answerAs(Stock.class)).answer(Stock.class));

            assertThat(waiting.outcome().status()).isEqualTo(TurnOutcome.Status.INTERRUPTED);
            assertThat(waiting.outcome().interruptions()).hasSize(1);
        }
    }

    @Test
    void ask_with_a_type_and_an_answerer_answers_the_approval_and_returns_the_value() {
        model.callTool("in_stock", Map.of("item", "desk"))
                .callTool(TurnHistory.ANSWER_TOOL, Map.of("item", "desk", "count", 3, "warehouses", List.of("Bremen")));
        AgentDefinition careful = CLERK.toBuilder().toolBindings(ToolBinding.of("in_stock").withNeedsApproval(true)).build();
        List<String> asked = new ArrayList<>();

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(careful));

            Stock stock = runtime.turnService().ask(session.id(), "How many desks?", Stock.class, interruption -> {
                asked.add(interruption.toolApproval().orElseThrow().toolName());
                return InterruptionAnswer.approve(interruption.id());
            });

            assertThat(stock).isEqualTo(new Stock("desk", 3, List.of("Bremen")));
            assertThat(asked).containsExactly("in_stock");
        }
    }

    @Test
    void a_turn_at_the_round_cap_is_thrown_as_incomplete() {
        model.callTool(TurnHistory.ANSWER_TOOL, Map.of()).callTool(TurnHistory.ANSWER_TOOL, Map.of());

        try (SessionRuntime runtime = runtime()) {
            TurnNotCompletedException capped = catchThrowableOfType(TurnNotCompletedException.class,
                    () -> runtime.turnService().run(TurnRequest.text(runtime.sessionService().open(SessionSpec.of(CLERK.toBuilder().maxRounds(1).build())).id(), "How many?")
                            .answerAs(Stock.class)).answer(Stock.class));

            assertThat(capped.outcome().incompleteReason()).contains(TurnOutcome.IncompleteReason.MAX_ROUNDS);
        }
    }
}
