package ai.mindconnect.demo.session;

import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * One agent, two levels: the same {@code AgentDefinition}, model and tools run once on a bare loop,
 * where the program keeps the conversation, and once in a session, where the runtime keeps it. The two
 * builders take the same calls; what changes is who holds the conversation.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.LoopAndSessionDemo}
 */
public final class LoopAndSessionDemo {

    private LoopAndSessionDemo() {
    }

    /** What the model cannot know: the stock of a small warehouse. */
    static final class Warehouse {

        private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

        @ToolMethod(name = "in_stock", description = "How many pieces of an item are in stock.")
        int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
            return stock.getOrDefault(item, 0);
        }
    }

    public static void main(String[] args) {
        LlmConfig model = LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-6-luna")
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .build();
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Knows the warehouse.")
                .instructions("You answer questions about the warehouse in one sentence. Use the tools.")
                .model("gpt-6-luna")
                .tools("in_stock")
                .build();
        MethodTool inStock = MethodTool.of(new Warehouse()::inStock);
        String question = "How many desks are in stock?";

        try (AgentLoop loop = new AgentLoopBuilder().model(model).turnAgent(assistant).tool(inStock).build()) {
            System.out.println("loop:    " + loop.ask(new InMemoryTurnJournal(), question));
        }

        try (SessionRuntime runtime = new SessionRuntimeBuilder().model(model).tool(inStock).build()) {
            SessionId session = runtime.sessionService().open(SessionSpec.of(assistant)).id();
            System.out.println("session: " + runtime.turnService().ask(session, question));
        }
    }
}
