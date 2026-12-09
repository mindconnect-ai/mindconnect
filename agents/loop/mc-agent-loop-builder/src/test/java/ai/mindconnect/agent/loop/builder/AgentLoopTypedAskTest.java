package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.schema.Schema;

/**
 * A question whose answer comes back as a Java value: the model gives it by calling the answer tool,
 * tools still work before it, and an answer that does not fit, or none, is corrected once or thrown.
 */
class AgentLoopTypedAskTest {

    record Stock(String item, int count, boolean reorder) { }

    private final ScriptedModel model = new ScriptedModel();

    private final Tool inStock = Tool.of("in_stock", "How many pieces of an item are in stock.",
            Schema.object().prop("item", Schema.string()).require("item"), arguments -> "3");

    private AgentLoop loop() {
        return new AgentLoopBuilder().modelGateway(model).instructions("You know the warehouse.").tool(inStock).build();
    }

    @Test
    void the_answer_is_the_value_the_model_gives_to_the_answer_tool_after_using_a_tool() {
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("item", "desk");
        given.put("count", 3);
        given.put("reorder", true);
        model.callTool("in_stock", Map.of("item", "desk")).callTool(TurnHistory.ANSWER_TOOL, given);
        InMemoryTurnJournal conversation = new InMemoryTurnJournal();

        Stock stock = loop().ask(conversation, "How many desks are there?", Stock.class);

        assertThat(stock).isEqualTo(new Stock("desk", 3, true));
        ToolDefinition answerTool = model.requests().get(0).tools().stream()
                .filter(tool -> tool.name().equals(TurnHistory.ANSWER_TOOL)).findFirst().orElseThrow();
        assertThat(answerTool.parametersSchema()).containsEntry("required", List.of("item", "count", "reorder"));
        assertThat(model.requests().get(0).toolNames()).contains("in_stock");
        TurnMessage last = conversation.load().getLast();
        assertThat(last.type()).isEqualTo(TurnMessage.Type.ASSISTANT);
        assertThat(last.text()).isEqualTo("{\"item\":\"desk\",\"count\":3,\"reorder\":true}");
    }

    @Test
    void an_answer_that_does_not_fit_the_schema_is_handed_back_and_the_corrected_one_counts() {
        model.callTool(TurnHistory.ANSWER_TOOL, Map.of("item", "desk", "count", "three"))
                .callTool(TurnHistory.ANSWER_TOOL, Map.of("item", "desk", "count", 3, "reorder", false));

        Stock stock = loop().ask(new InMemoryTurnJournal(), "How many desks?", Stock.class);

        assertThat(stock).isEqualTo(new Stock("desk", 3, false));
        TurnMessage refused = model.requests().get(1).messages().getLast();
        assertThat(refused.type()).isEqualTo(TurnMessage.Type.TOOL_RESULT);
        assertThat(refused.failed()).isTrue();
        assertThat(refused.text()).contains("'count' must be an integer").contains("missing required field 'reorder'");
    }

    @Test
    void an_answer_in_plain_text_is_answered_with_one_reminder_and_the_answer_given_then_counts() {
        model.answer("There are three desks.")
                .callTool(TurnHistory.ANSWER_TOOL, Map.of("item", "desk", "count", 3, "reorder", false));

        Stock stock = loop().ask(new InMemoryTurnJournal(), "How many desks?", Stock.class);

        assertThat(stock.count()).isEqualTo(3);
        assertThat(model.requests().get(1).userTexts().getLast()).contains(TurnHistory.ANSWER_TOOL);
    }

    @Test
    void a_turn_that_gives_no_answer_after_the_reminder_is_thrown_as_failed_naming_the_turn() {
        model.answer("Three.").answer("Still three.");
        InMemoryTurnJournal conversation = new InMemoryTurnJournal();

        TurnFailedException failed = catchThrowableOfType(TurnFailedException.class,
                () -> loop().ask(conversation, "How many desks?", Stock.class));

        String turnId = conversation.load().getFirst().turnId().value();
        assertThat(failed.getMessage()).contains(turnId).contains("Stock");
        assertThat(conversation.load().getLast().text()).isEqualTo("Still three.");
    }

    @Test
    void a_turn_that_waits_for_an_approval_is_thrown_as_the_untyped_ask_throws_it() {
        model.callTool("in_stock", Map.of("item", "desk"));
        AgentLoop loop = new AgentLoopBuilder().modelGateway(model).instructions("You know the warehouse.")
                .tool(inStock).permissionRule(PermissionRule.ask("in_stock")).build();

        TurnNotCompletedException waiting = catchThrowableOfType(TurnNotCompletedException.class,
                () -> loop.ask(new InMemoryTurnJournal(), "How many desks?", Stock.class));

        assertThat(waiting.outcome().status()).isEqualTo(TurnOutcome.Status.INTERRUPTED);
    }

    @Test
    void a_turn_at_the_round_cap_is_thrown_as_incomplete() {
        model.callTool(TurnHistory.ANSWER_TOOL, Map.of("item", "desk"))
                .callTool(TurnHistory.ANSWER_TOOL, Map.of("item", "desk"));
        AgentLoop loop = new AgentLoopBuilder().modelGateway(model)
                .turnAgent(AgentDefinition.builder()
                        .name("clerk")
                        .description("Counts.")
                        .instructions("You know the warehouse.")
                        .model("any")
                        .maxRounds(1)
                        .build()).build();

        TurnNotCompletedException capped = catchThrowableOfType(TurnNotCompletedException.class,
                () -> loop.ask(new InMemoryTurnJournal(), "How many desks?", Stock.class));

        assertThat(capped.outcome().incompleteReason()).contains(TurnOutcome.IncompleteReason.MAX_ROUNDS);
    }

    @Test
    void an_untyped_question_is_offered_no_answer_tool() {
        model.answer("Three.");

        loop().ask(new InMemoryTurnJournal(), "How many desks?");

        assertThat(model.requests().get(0).toolNames()).doesNotContain(TurnHistory.ANSWER_TOOL);
    }
}
