package ai.mindconnect.demo.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.loop.adapter.annotation.MethodToolResolver;
import ai.mindconnect.agent.loop.adapter.annotation.ToolMethod;
import ai.mindconnect.agent.loop.adapter.annotation.ToolParameter;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.tools.web.WebSearchToolFactory;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * An agent that hands tasks to others: the assistant has neither web access nor the stock list and
 * names two sub-agents, which gives it {@code run_agent}. One comes from code: {@code subAgent(...)}
 * makes the web researcher known by name, with the shipped web tools. The other comes from a file:
 * {@code agentDirectory(path)} reads {@code stock-keeper.md}, whose front matter gives the description
 * and the tool, an annotated method the runtime was given; the file name is the agent's name. Each runs
 * in a session of its own, under the assistant's. The demo writes the directory into a temporary
 * folder, so the file and its format are in view. How a coding harness finds a project's agents instead:
 * {@code ProjectDirectoryDemo} of {@code mc-agent-local-demo}.
 *
 * <p>Run with {@code OPENAI_API_KEY} and {@code TAVILY_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SubAgentDemo}
 */
public final class SubAgentDemo {

    private SubAgentDemo() {
    }

    /** The stock keeper's tool. */
    static final class Warehouse {

        private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

        @ToolMethod("How many pieces of an item are in stock.")
        int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
            return stock.getOrDefault(item, 0);
        }
    }

    public static void main(String[] args) throws IOException {
        Path agents = Files.createTempDirectory("agents");
        Files.writeString(agents.resolve("stock-keeper.md"), """
                ---
                description: Knows what the warehouse has in stock.
                tools: in_stock
                ---
                You keep the warehouse. Call in_stock for every item you are asked about, then answer with
                one line per item: the item and how many pieces are in stock.
                """);
        AgentDefinition researcher = AgentDefinition.of("web-researcher", "Reads the web and reports what it says.",
                "Use web_search, then web_read on the most promising result if needed. Be brief and name the URL.")
                .withTool("web_search", "web_read");
        AgentDefinition assistant = AgentDefinition.of("assistant", "Delegates what it cannot do itself.",
                "You have no web access and no stock list yourself. Hand the web to the web-researcher and "
                        + "the stock to the stock-keeper, then answer in two sentences.")
                .withSubAgents(List.of("web-researcher", "stock-keeper"));

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                // One in code, one from a file: to the assistant they are the same.
                .subAgent(researcher)
                .agentDirectory(agents)
                .tools(BuiltInTools.in(Files.createTempDirectory("sub-agent-demo")))
                .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
                .toolResolver(MethodToolResolver.of(new Warehouse()))
                .build()) {

            Session session = runtime.openSession(assistant);
            String question = "How many desks do we have in stock, and who invented the standing desk? "
                    + "Look the second up on the web.";
            System.out.println("> " + question);
            Turn turn = runtime.start(session, question, SubAgentDemo::print);
            System.out.printf("%n[%s]%n", turn.status());
        }
    }

    private static void print(SessionEvent event) {
        switch (event.typed()) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName() + " " + call.arguments());
            default -> { }
        }
    }
}
