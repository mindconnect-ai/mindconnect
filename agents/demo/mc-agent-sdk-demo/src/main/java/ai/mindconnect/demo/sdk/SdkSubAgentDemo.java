package ai.mindconnect.demo.sdk;

import java.io.IOException;
import ai.mindconnect.agent.session.api.domain.AgentMetadata;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;

/**
 * The sub-agent demo through the session builder: the assistant has no web access of its own
 * and names a researcher as its sub-agent. The builder installs the sub-agent
 * capability; {@code agent(...)} makes the researcher known by name, and the
 * researcher's web tools come from our plugins through {@code toolResolver(...)}.
 *
 * <p>Makes paid calls to OpenAI and Tavily ({@code OPENAI_API_KEY}, {@code TAVILY_API_KEY}).
 */
public final class SdkSubAgentDemo {

    private static final String DEFAULT_QUESTION = "What is the latest stable OpenJDK release and when was it "
            + "published? Search the web for current information.";

    private SdkSubAgentDemo() {
    }

    public static void main(String[] args) throws IOException {
        AgentDefinition researcher = new AgentDefinition("web-researcher", "Reads the web and reports what it says.",
                "You are a web researcher. Use web_search, then web_read on the most promising result. "
                        + "Be brief and cite the URLs you used.",
                ModelSettings.ofModel("openai-mini"), ToolBinding.allOf("web_search", "web_read"), 10, Map.of());
        AgentDefinition assistant = AgentMetadata.withSubAgents(new AgentDefinition("assistant",
                "Delegates what it cannot do itself.",
                "You have no web access yourself. For anything on the web, call run_agent with name "
                        + "\"web-researcher\" and a precise, self-contained task, then answer from its findings.",
                ModelSettings.ofModel("openai-mini"), List.of(), 10, Map.of()), List.of("web-researcher"));

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                     .model(OpenAi.config())
                     .agent(assistant)
                     .agent(researcher)
                     .toolPlugin(Files.createTempDirectory("sdk-subagent-demo"),
                             Map.of("tavilyApiKey", McEnv.get("TAVILY_API_KEY", "")),
                             List.of("web_search", "web_read")::contains)
                     .build()) {

            Session session = runtime.sessionService().open(SessionSpec.of(assistant));
            String question = args.length > 0 ? String.join(" ", args) : DEFAULT_QUESTION;
            System.out.println("> " + question);
            Turn turn = runtime.start(session, question, Console::print);
            System.out.printf("%n[%s]%n", turn.status());
        }
    }
}
