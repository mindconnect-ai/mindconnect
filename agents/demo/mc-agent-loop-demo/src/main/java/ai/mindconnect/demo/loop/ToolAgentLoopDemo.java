package ai.mindconnect.demo.loop;

import java.util.Map;

import ai.mindconnect.agent.loop.adapter.annotation.MethodTool;
import ai.mindconnect.agent.loop.adapter.annotation.ToolMethod;
import ai.mindconnect.agent.loop.adapter.annotation.ToolParameter;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * An agent loop with one tool, in a plain Java program: the tool is an annotated method, the loop
 * asks the model, runs the tool the model asks for and asks again until there is an answer. Two
 * questions in one conversation, the second leaning on the first.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (a paid call):
 * {@code mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.ToolAgentLoopDemo}
 */
public final class ToolAgentLoopDemo {

    private ToolAgentLoopDemo() {
    }

    /** What the model cannot know: the stock of a small warehouse. */
    static final class Warehouse {

        private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

        @ToolMethod("How many pieces of an item are in stock.")
        int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
            return stock.getOrDefault(item, 0);
        }
    }

    public static void main(String[] args) {
        Warehouse warehouse = new Warehouse();
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .instructions("You answer questions about the warehouse in one sentence. Use the tools.")
                .tool(MethodTool.of(warehouse::inStock))
                .build()) {
            InMemoryTurnJournal conversation = new InMemoryTurnJournal();

            System.out.println(loop.ask(conversation, "How many chairs and desks are in stock?"));
            System.out.println(loop.ask(conversation, "And how many of both together?"));
        }
    }
}
