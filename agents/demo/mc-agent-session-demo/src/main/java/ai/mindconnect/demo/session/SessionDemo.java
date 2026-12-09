package ai.mindconnect.demo.session;

import java.util.Map;

import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * An agent in a session: {@code SessionRuntimeBuilder} puts the runtime together from a model and the
 * tools, the program opens a session for an agent and asks in it. The session keeps the conversation,
 * so the second question leans on the first.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SessionDemo}
 */
public final class SessionDemo {

    private SessionDemo() {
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
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Knows the warehouse.")
                .instructions("You answer questions about the warehouse in one sentence. Use the tools.")
                .model("gpt-6-luna")
                .tools("in_stock")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .tool(MethodTool.of(new Warehouse()::inStock))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(assistant));

            System.out.println(runtime.turnService().ask(session.id(), "How many chairs and desks are in stock?"));
            System.out.println(runtime.turnService().ask(session.id(), "And how many of both together?"));
        }
    }
}
