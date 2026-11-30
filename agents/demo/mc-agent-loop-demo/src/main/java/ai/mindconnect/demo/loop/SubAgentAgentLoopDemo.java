package ai.mindconnect.demo.loop;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.annotation.MethodTool;
import ai.mindconnect.agent.loop.adapter.annotation.ToolMethod;
import ai.mindconnect.agent.loop.adapter.annotation.ToolParameter;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * An agent that hands a task to another: the sub-agents are Markdown files in a directory
 * ({@code src/main/resources/agents}). The main agent names no tool of its own, only the
 * {@code stock-keeper} it may call; the stock keeper runs as a loop of its own, with the instructions
 * and the tool its file names, and its answer comes back as the call's result.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.SubAgentAgentLoopDemo}
 */
public final class SubAgentAgentLoopDemo {

    private SubAgentAgentLoopDemo() {
    }

    /** The stock keeper's tool. */
    static final class Warehouse {

        private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

        @ToolMethod("How many pieces of an item are in stock.")
        int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
            return stock.getOrDefault(item, 0);
        }
    }

    public static void main(String[] args) throws URISyntaxException {
        Path agentDirectory = Path.of(SubAgentAgentLoopDemo.class.getResource("/agents").toURI());
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .agent(AgentDefinition.of("assistant", "Hands tasks on.",
                        "Hand what another agent knows better to that agent, then answer in one sentence.")
                        .withSubAgents(List.of("stock-keeper")))
                .tool(MethodTool.of(new Warehouse()::inStock))
                .agentDirectory(agentDirectory)
                .build()) {

            String task = "How many chairs and lamps are in stock? Ask the stock-keeper.";
            System.out.println("> " + task);
            TurnOutcome outcome = loop.start(TurnContext.of(new InMemoryTurnJournal(), SubAgentAgentLoopDemo::print),
                    TurnMessage.user(task));
            System.out.printf("%n[%s]%n", outcome);
        }
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName() + " " + call.arguments());
            default -> { }
        }
    }
}
