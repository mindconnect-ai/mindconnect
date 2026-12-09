package ai.mindconnect.demo.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.tools.web.WebSearchToolFactory;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;

/**
 * An agent that hands tasks to others: the assistant has neither web access nor the stock list and
 * names two sub-agents, which gives it {@code run_agent}. One comes from code: {@code agent(...)}
 * makes the web researcher known by name, with the shipped web tools. The other comes from a file:
 * {@code agentDirectory(path)} reads {@code stock-keeper.md}, whose front matter gives the description
 * and the tool, an annotated method the runtime was given; the file name is the agent's name. Each runs
 * in a session of its own, under the assistant's. The demo writes the directory into a temporary
 * folder, so the file and its format are in view. How a coding harness finds a project's agents instead:
 * {@code ProjectDirectoryDemo} of {@code mc-agent-directory-demo}.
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
        AgentDefinition researcher = AgentDefinition.builder()
                .name("web-researcher")
                .description("Reads the web and reports what it says.")
                .instructions("Use web_search, then web_read on the most promising result if needed. Be brief and name the URL.")
                .model("gpt-6-luna")
                .tools("web_search", "web_read")
                .build();
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Delegates what it cannot do itself.")
                .instructions("You have no web access and no stock list yourself. Hand the web to the web-researcher and "
                        + "the stock to the stock-keeper, then answer in two sentences.")
                .model("gpt-6-luna")
                .subAgents("web-researcher", "stock-keeper")
                .build();

        // Whether a whole session tree has come to rest is a host's question: the TurnService of this registry answers it.
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .registry(registry)
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                // One in code, one from a file: to the assistant they are the same.
                .agent(researcher)
                .agentDirectory(agents)
                .builtInTools(BuiltInTools.in(Files.createTempDirectory("sub-agent-demo")))
                .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
                .tool(MethodTool.of(new Warehouse()::inStock))
                .build()) {

            Session session = runtime.sessionService().open(SessionSpec.of(assistant));
            String question = "How many desks do we have in stock, and who invented the standing desk? "
                    + "Look the second up on the web.";
            System.out.println("> " + question);
            CompletableFuture<Turn> over = new CompletableFuture<>();
            // The turn's listener hears the sub-agents the turn waits for too, each in its own session.
            runtime.turnService().submit(TurnRequest.text(session.id(), question), new TurnListener() {
                @Override
                public void event(TurnEvent event) {
                    boolean fromAssistant = event.sessionId().equals(session.id());
                    switch (event.event()) {
                        case TurnStreamEvent.ToolCallStarted call when fromAssistant ->
                                System.out.println("  calls " + call.toolName() + " " + call.arguments());
                        case TurnStreamEvent.ToolCallStarted call -> System.out.println("    [session "
                                + runtime.sessionService().findSession(event.sessionId()).orElseThrow().subAgentSessionName().orElseThrow()
                                + "] calls " + call.toolName() + " " + call.arguments());
                        case SessionStreamEvent.SubAgentDone done ->
                                System.out.println("    [" + done.agentName() + "] answers: " + done.text());
                        default -> { }
                    }
                }

                @Override
                public void delta(TurnDelta delta) {
                    if (delta.kind() == TurnDelta.Kind.TEXT && !delta.ofSubAgent()) {
                        System.out.print(delta.text());
                    }
                }

                @Override
                public void ended(Turn turn) {
                    over.complete(turn);
                }
            });
            System.out.printf("%n[turn %s, session %s]%n", over.join().status(),
                    registry.get(TurnService.class).awaitIdle(session.id(), Duration.ofMinutes(2)));
        }
    }
}
