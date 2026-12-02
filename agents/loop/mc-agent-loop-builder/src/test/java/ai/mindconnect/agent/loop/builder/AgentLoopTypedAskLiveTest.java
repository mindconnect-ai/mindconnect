package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.schema.Schema;

/**
 * The answer as a value against a real model: it uses a tool, then gives its answer through the answer tool,
 * as the scripted tests assume. Talks to the real OpenAI API; runs only with {@code -Dlive.tests=true} on the
 * command line and, from {@code mc.env}, {@code TEST_OPENAI=true} and an {@code OPENAI_API_KEY}.
 */
@EnabledIf("enabled")
class AgentLoopTypedAskLiveTest {

    record Stock(String item, int count, boolean reorder) { }

    static boolean enabled() {
        return Boolean.getBoolean("live.tests") && "true".equalsIgnoreCase(McEnv.get("TEST_OPENAI", "false"))
                && !McEnv.get("OPENAI_API_KEY", "").isBlank();
    }

    @Test
    void a_real_model_uses_the_tool_and_gives_its_answer_as_the_value() {
        Tool inStock = Tool.of("in_stock", "How many pieces of an item are in stock.",
                Schema.object().prop("item", Schema.string().description("the item in the singular")).require("item"),
                arguments -> "desk".equals(arguments.get("item")) ? "3" : "0");
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model(McEnv.get("TEST_OPENAI_MODEL", "gpt-6-luna"))
                        .apiKey(McEnv.get("OPENAI_API_KEY", ""))
                        .build())
                .instructions("You answer questions about the warehouse. Use the tools.")
                .tool(inStock)
                .build()) {
            Stock stock = loop.ask(new InMemoryTurnJournal(),
                    "How many desks are in stock? They are reordered when fewer than five are left.", Stock.class);

            assertThat(stock.item()).containsIgnoringCase("desk");
            assertThat(stock.count()).isEqualTo(3);
            assertThat(stock.reorder()).isTrue();
        }
    }
}
