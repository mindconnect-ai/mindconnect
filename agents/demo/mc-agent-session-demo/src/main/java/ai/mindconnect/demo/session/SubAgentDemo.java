package ai.mindconnect.demo.session;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import ai.mindconnect.agent.session.api.domain.SessionEvent;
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
 * An agent that hands a task to another: the assistant has no web access and names a researcher as its
 * sub-agent, which gives it {@code run_agent}. {@code agent(...)} makes the researcher known by name;
 * it runs in a session of its own, under the assistant's, with the shipped web tools.
 *
 * <p>Run with {@code OPENAI_API_KEY} and {@code TAVILY_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SubAgentDemo}
 */
public final class SubAgentDemo {

    private SubAgentDemo() {
    }

    public static void main(String[] args) throws IOException {
        AgentDefinition researcher = AgentDefinition.of("web-researcher", "Reads the web and reports what it says.",
                "Use web_search, then web_read on the most promising result if needed. Be brief and name the URL.")
                .withTool("web_search", "web_read");
        AgentDefinition assistant = AgentDefinition.of("assistant", "Delegates what it cannot do itself.",
                "You have no web access yourself. Hand anything on the web to the web-researcher, "
                        + "then answer in one sentence.")
                .withSubAgents(List.of("web-researcher"));

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .subAgent(researcher)
                .tools(BuiltInTools.in(Files.createTempDirectory("sub-agent-demo")))
                .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
                .build()) {

            Session session = runtime.openSession(assistant);
            String question = "Who created the Java programming language? Look it up on the web.";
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
